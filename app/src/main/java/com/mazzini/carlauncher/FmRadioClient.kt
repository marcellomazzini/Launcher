package com.mazzini.carlauncher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.util.Log
import java.util.concurrent.Executors

/**
 * Cliente do servico de radio da central (com.jancar.services/.radio.RadioService).
 *
 * Usa as transacoes da interface com.jancar.services.radio.IRadio:
 *   open(callback, pacote) = 1, setFreq(freq) = 3, getFreq() = 4
 * e recebe mudancas pelo callback IRadioCallback: onFreqChanged = 4, onSetFreq = 1.
 * A frequencia no servico vem em 10 kHz (10630 = 106,30 MHz).
 *
 * Sem o servico, o widget continua funcionando so na tela (a frequencia salva no celular).
 */
class FmRadioClient(
    private val ctx: Context,
    private val onFreq: (Float) -> Unit,
    private val onStation: (String) -> Unit
) {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var remote: IBinder? = null
    private var bound = false
    private var lastPs = ""
    private var lastFreq = -1
    @Volatile private var active = false
    @Volatile private var pendingFreq = -1

    // Le a frequencia do radio a cada segundo: o numero acompanha a troca de favorita mesmo sem callback
    private val poll = object : Runnable {
        override fun run() {
            worker.execute {
                try {
                    val f = getFreq()
                    if (f > 0) {
                        deliver(f)
                        // Nome da emissora pela propria frequencia (nao depende do callback RDS)
                        val ps = getPSText(f)
                        if (ps.isNotBlank()) main.post { onStation(ps.trim()) }
                    }
                } catch (e: Exception) {
                    // servico fora do ar: tenta de novo no proximo ciclo
                }
            }
            main.postDelayed(this, 1000L)
        }
    }

    // Recebe as mudancas de frequencia enviadas pelo servico de radio
    private val callback = object : Binder() {
        init { attachInterface(null, DESC_CB) }

        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == INTERFACE_TRANSACTION) {
                reply?.writeString(DESC_CB)
                return true
            }
            return when (code) {
                CB_ON_SET_FREQ, CB_ON_FREQ_CHANGED -> {
                    data.enforceInterface(DESC_CB)
                    val freq = data.readInt()
                    reply?.writeNoException()
                    deliver(freq)
                    true
                }
                CB_RDS_PS -> {
                    // Nome da emissora (PS do RDS): pi, freq e o nome
                    data.enforceInterface(DESC_CB)
                    data.readInt() // pi
                    data.readInt() // freq
                    val ps = data.readString()
                    reply?.writeNoException()
                    if (!ps.isNullOrBlank()) main.post { onStation(ps.trim()) }
                    true
                }
                in 1..30 -> {
                    // Demais callbacks (energia, varredura, RT, mascara RDS...): so confirma
                    data.enforceInterface(DESC_CB)
                    reply?.writeNoException()
                    true
                }
                else -> super.onTransact(code, data, reply, flags)
            }
        }
    }

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            remote = service
            worker.execute {
                try {
                    open()
                    // Troca de frequencia feita antes de conectar: aplica agora
                    val wanted = pendingFreq
                    if (wanted > 0) {
                        pendingFreq = -1
                        transactSetFreq(wanted)
                    }
                    val freq = getFreq()
                    if (freq > 0) deliver(freq)
                } catch (e: Exception) {
                    Log.w(TAG, "Falha ao abrir o rádio: ${e.message}")
                }
            }
            main.removeCallbacks(poll)
            main.post(poll)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            remote = null
            bound = false
            // Servico caiu: tenta conectar de novo em instantes, se o launcher ainda estiver ativo
            main.postDelayed({ if (active) start() }, 2000L)
        }
    }

    /**
     * Liga o chip FM pelo servico do app de radio (o app nao precisa estar aberto).
     * Mandar o extra "fmradio.freq.valid" faz o FmService ligar o radio na frequencia salva,
     * se ele ja nao estiver ligado.
     */
    private fun wakeRadio() {
        try {
            val i = Intent().setClassName(RADIO_PKG, RADIO_SERVICE)
            // O extra leva a frequencia atual em 10 kHz (como o servico usa). Sem frequencia conhecida, nao manda extra.
            if (inBand(lastFreq)) i.putExtra(FM_FREQ_VALID, lastFreq)
            ctx.startService(i)
        } catch (e: Exception) {
            Log.w(TAG, "Falha ao ligar o rádio: ${e.message}")
        }
    }

    /** Conecta ao servico do radio. Sem o servico, nao faz nada. */
    fun start() {
        active = true
        if (bound) return
        val intent = Intent(ACTION).setPackage(SERVICE_PKG)
        bound = try {
            ctx.bindService(intent, conn, Context.BIND_AUTO_CREATE)
        } catch (e: Exception) {
            false
        }
    }

    /** Liga o radio pelo servico do app de radio, sem abrir a tela dele. */
    fun powerOn() = wakeRadio()

    /** Desliga o radio pelo servico do app de radio (acao fmradio.turnoff). */
    fun powerOff() {
        try {
            val i = Intent("fmradio.turnoff").setClassName(RADIO_PKG, RADIO_SERVICE)
            ctx.startService(i)
        } catch (e: Exception) {
            Log.w(TAG, "Falha ao desligar o rádio: ${e.message}")
        }
    }

    /** Apos uma troca de favorita: le frequencia e nome em alguns instantes, sem esperar o ciclo de 1 s. */
    fun refreshSoon() {
        for (delay in longArrayOf(300L, 800L, 1600L, 3000L)) {
            main.postDelayed({
                worker.execute {
                    try {
                        val f = getFreq()
                        if (f > 0) {
                            deliver(f)
                            val ps = getPSText(f)
                            if (ps.isNotBlank()) main.post { onStation(ps.trim()) }
                        }
                    } catch (e: Exception) {
                        // servico ocupado: o ciclo normal tenta de novo
                    }
                }
            }, delay)
        }
    }

    /** Frequencia atual em 10 kHz (-1 se ainda nao conhecida). */
    fun currentFreq(): Int = if (lastFreq > 0) lastFreq else -1

    fun stop() {
        active = false
        if (!bound) return
        main.removeCallbacks(poll)
        try { ctx.unbindService(conn) } catch (e: Exception) { }
        bound = false
        remote = null
    }

    /** Pede ao radio para sintonizar a frequencia (em MHz). */
    fun setFreq(mhz: Float) {
        val freq = Math.round(mhz * 100f)
        if (!inBand(freq)) return
        if (remote == null) {
            // Ainda nao conectado: guarda a troca e aplica quando o servico conectar
            pendingFreq = freq
            start()
            return
        }
        worker.execute { transactSetFreq(freq) }
    }

    private fun transactSetFreq(freq: Int) {
        val r = remote ?: return
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(DESC_IRADIO)
            data.writeInt(freq)
            r.transact(TX_SET_FREQ, data, reply, 0)
            reply.readException()
        } catch (e: Exception) {
            Log.w(TAG, "Falha ao trocar a frequência: ${e.message}")
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun open() {
        val r = remote ?: return
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(DESC_IRADIO)
            data.writeStrongBinder(callback)
            data.writeString(ctx.packageName)
            r.transact(TX_OPEN, data, reply, 0)
            reply.readException()
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun getFreq(): Int {
        val r = remote ?: return 0
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(DESC_IRADIO)
            r.transact(TX_GET_FREQ, data, reply, 0)
            reply.readException()
            return reply.readInt()
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    /** Nome da emissora (PS do RDS) na frequencia dada, em 10 kHz. Transacao 22 de IRadio. */
    private fun getPSText(freq10k: Int): String {
        val r = remote ?: return ""
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(DESC_IRADIO)
            data.writeInt(freq10k)
            r.transact(TX_GET_PS, data, reply, 0)
            reply.readException()
            val ps = reply.readString() ?: ""
            if (ps != lastPs) {
                lastPs = ps
                Log.i(TAG, "PS ${freq10k / 100f} MHz = '$ps'")
            }
            return ps
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun deliver(raw: Int) {
        // O servico devolve a frequencia em kHz (ex.: 100900 = 100,9 MHz). Valores ja em
        // 10 kHz ficam abaixo de 10800 e nao sao alterados; os de kHz sao convertidos.
        val freq10k = if (raw > KHZ_LIMIT) raw / 10 else raw
        // Valor fora da faixa FM e lixo do servico (ex.: 78,2 MHz durante uma busca): nao guarda nem mostra
        if (!inBand(freq10k)) {
            Log.w(TAG, "Frequência fora da faixa FM ignorada: $raw")
            return
        }
        if (freq10k != lastFreq) {
            lastFreq = freq10k
            Log.i(TAG, "Frequência do rádio = ${freq10k / 100f} MHz")
        }
        val mhz = freq10k / 100f
        main.post { onFreq(mhz) }
    }

    companion object {
        /** Faixa FM do Brasil em 10 kHz: 87,50 a 107,90 MHz. 108,00 e o limite da busca do carro, nao uma estacao. */
        private const val BAND_MIN = 8750
        private const val BAND_MAX = 10790
        /** Acima disso o valor ja vem em kHz. */
        private const val KHZ_LIMIT = 10800
        fun inBand(freq10k: Int): Boolean = freq10k in BAND_MIN..BAND_MAX
        private const val TAG = "FmRadioClient"
        private const val ACTION = "com.jancar.services.action.radio"
        private const val SERVICE_PKG = "com.jancar.services"
        private const val DESC_IRADIO = "com.jancar.services.radio.IRadio"
        private const val DESC_CB = "com.jancar.services.radio.IRadioCallback"
        private const val TX_OPEN = 1
        private const val TX_SET_FREQ = 3
        private const val TX_GET_FREQ = 4
        private const val TX_GET_PS = 22
        private const val RADIO_PKG = "com.jancar.radio"
        private const val RADIO_SERVICE = "com.jancar.radio.FmService"
        private const val FM_FREQ_VALID = "fmradio.freq.valid"
        private const val CB_ON_SET_FREQ = 1
        private const val CB_ON_FREQ_CHANGED = 4
        private const val CB_RDS_PS = 21
        private const val INTERFACE_TRANSACTION = 1598968902
    }
}
