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
 * Cliente do servico de audio da central (com.jancar.services/.audio.AudioService).
 *
 * Usa as transacoes da interface com.jancar.services.audio.IAudio:
 *   audioControlCMD(id, ...) = 1   (id 1 = sobe 1 passo, id 2 = desce 1 passo; mostra a barra do carro)
 *   registerCallback(cb)     = 2
 *   getParam(id)             = 8
 *   getParamMaxValue(id)     = 6
 *   getActiveVolumeId()      = 43
 * e recebe, pelo IAudioCallback, a barra de volume do carro:
 *   onVolumeBar(id, value, maxValue) = 3   (value e o numero que o carro mostra)
 *   onVolumeChanged(id, value)       = 1
 *
 * Assim os botoes + e - do launcher fazem o mesmo que os botoes fisicos do aparelho.
 */
class AudioClient(
    private val ctx: Context,
    private val onVolume: (value: Int, max: Int) -> Unit
) {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var remote: IBinder? = null
    private var bound = false
    private var lastMax = 40

    private val callback = object : Binder() {
        init { attachInterface(null, DESC_CB) }

        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == INTERFACE_TRANSACTION) {
                reply?.writeString(DESC_CB)
                return true
            }
            return when (code) {
                CB_VOLUME_CHANGED -> {
                    data.enforceInterface(DESC_CB)
                    data.readInt() // id
                    val value = data.readInt()
                    reply?.writeNoException()
                    deliver(value, lastMax)
                    true
                }
                CB_VOLUME_BAR -> {
                    data.enforceInterface(DESC_CB)
                    data.readInt() // id
                    val value = data.readInt()
                    val max = data.readInt()
                    lastMax = max
                    reply?.writeNoException()
                    deliver(value, max)
                    true
                }
                2, 4, 5 -> { // onMuteChanged, onSecondaryMuteChanged, onMasterAudioChannelChange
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
                    registerCallback()
                    val id = getActiveVolumeId()
                    val max = getParamMaxValue(id)
                    val value = getParam(id)
                    if (max > 0) lastMax = max
                    deliver(value, lastMax)
                } catch (e: Exception) {
                    Log.w(TAG, "Falha ao ler o volume: ${e.message}")
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            remote = null
        }
    }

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

    /** Sobe (up = true) ou desce 1 passo o volume, igual ao botao fisico. */
    fun control(up: Boolean) {
        val id = if (up) CMD_UP else CMD_DOWN
        worker.execute {
            val r = remote ?: return@execute
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(DESC_IAUDIO)
                data.writeInt(id)
                data.writeIntArray(null)
                data.writeFloatArray(null)
                data.writeStringArray(null)
                r.transact(TX_AUDIO_CMD, data, reply, 0)
                reply.readException()
            } catch (e: Exception) {
                Log.w(TAG, "Falha no comando de volume: ${e.message}")
            } finally {
                data.recycle()
                reply.recycle()
            }
        }
    }

    private fun registerCallback() {
        val r = remote ?: return
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(DESC_IAUDIO)
            data.writeStrongBinder(callback)
            r.transact(TX_REGISTER_CALLBACK, data, reply, 0)
            reply.readException()
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun getActiveVolumeId(): Int = readInt(TX_GET_ACTIVE_VOLUME_ID, null)

    private fun getParamMaxValue(id: Int): Int = readInt(TX_GET_PARAM_MAX, id)

    private fun getParam(id: Int): Int = readInt(TX_GET_PARAM, id)

    private fun readInt(code: Int, arg: Int?): Int {
        val r = remote ?: return 0
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(DESC_IAUDIO)
            if (arg != null) data.writeInt(arg)
            r.transact(code, data, reply, 0)
            reply.readException()
            return reply.readInt()
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun deliver(value: Int, max: Int) {
        main.post { onVolume(value, max) }
    }

    companion object {
        private const val TAG = "AudioClient"
        private const val ACTION = "com.jancar.services.action.audio"
        private const val SERVICE_PKG = "com.jancar.services"
        private const val DESC_IAUDIO = "com.jancar.services.audio.IAudio"
        private const val DESC_CB = "com.jancar.services.audio.IAudioCallback"
        private const val TX_AUDIO_CMD = 1
        private const val TX_REGISTER_CALLBACK = 2
        private const val TX_GET_PARAM = 8
        private const val TX_GET_PARAM_MAX = 6
        private const val TX_GET_ACTIVE_VOLUME_ID = 43
        private const val CMD_UP = 1
        private const val CMD_DOWN = 2
        private const val CB_VOLUME_CHANGED = 1
        private const val CB_VOLUME_BAR = 3
        private const val INTERFACE_TRANSACTION = 1598968902
    }
}
