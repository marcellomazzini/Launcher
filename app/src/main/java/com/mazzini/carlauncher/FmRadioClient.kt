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
                    val freq = getFreq()
                    if (freq > 0) deliver(freq)
                } catch (e: Exception) {
                    Log.w(TAG, "Falha ao abrir o rádio: ${e.message}")
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            remote = null
        }
    }

    /** Conecta ao servico do radio. Sem o servico, nao faz nada. */
    fun start() {
        if (bound) return
        val intent = Intent(ACTION).setPackage(SERVICE_PKG)
        bound = try {
            ctx.bindService(intent, conn, Context.BIND_AUTO_CREATE)
        } catch (e: Exception) {
            false
        }
    }

    fun stop() {
        if (!bound) return
        try { ctx.unbindService(conn) } catch (e: Exception) { }
        bound = false
        remote = null
    }

    /** Pede ao radio para sintonizar a frequencia (em MHz). */
    fun setFreq(mhz: Float) {
        val r = remote ?: return
        val freq = Math.round(mhz * 100f)
        worker.execute {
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

    private fun deliver(freq10k: Int) {
        val mhz = freq10k / 100f
        main.post { onFreq(mhz) }
    }

    companion object {
        private const val TAG = "FmRadioClient"
        private const val ACTION = "com.jancar.services.action.radio"
        private const val SERVICE_PKG = "com.jancar.services"
        private const val DESC_IRADIO = "com.jancar.services.radio.IRadio"
        private const val DESC_CB = "com.jancar.services.radio.IRadioCallback"
        private const val TX_OPEN = 1
        private const val TX_SET_FREQ = 3
        private const val TX_GET_FREQ = 4
        private const val CB_ON_SET_FREQ = 1
        private const val CB_ON_FREQ_CHANGED = 4
        private const val CB_RDS_PS = 21
        private const val INTERFACE_TRANSACTION = 1598968902
    }
}
