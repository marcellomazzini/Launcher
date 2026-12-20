package com.mazzini.carlauncher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Parcel
import android.util.Log

/**
 * Cliente do serviço de mídia do head unit (com.jancar.services.media.IMedia).
 * next() dispara a troca de favorita quando o rádio é a fonte de mídia ativa:
 * MediaService -> JancarMediaSession -> RadioService -> App_Radio.nextRadio().
 * Transações: prev = 18, next = 19.
 */
class MediaClient(private val ctx: Context) {

    private var binder: IBinder? = null
    private var bound = false

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            binder = service
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            binder = null
        }
    }

    fun start() {
        if (bound) return
        val intent = Intent(ACTION).setPackage(PACKAGE)
        bound = try {
            ctx.bindService(intent, conn, Context.BIND_AUTO_CREATE)
        } catch (e: Exception) {
            Log.w(TAG, "bind falhou", e)
            false
        }
    }

    fun stop() {
        if (bound) {
            try {
                ctx.unbindService(conn)
            } catch (_: Exception) {
            }
        }
        bound = false
        binder = null
    }

    fun next(): Boolean = send(TX_NEXT)

    fun prev(): Boolean = send(TX_PREV)

    private fun send(code: Int): Boolean {
        val b = binder ?: run {
            // tenta reconectar na próxima ação
            start()
            return false
        }
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(DESCRIPTOR)
            b.transact(code, data, reply, 0)
            reply.readException()
            true
        } catch (e: Exception) {
            Log.w(TAG, "transact $code falhou", e)
            false
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    companion object {
        private const val TAG = "MediaClient"
        private const val PACKAGE = "com.jancar.services"
        private const val ACTION = "com.jancar.services.action.media"
        private const val DESCRIPTOR = "com.jancar.services.media.IMedia"
        private const val TX_PREV = 18
        private const val TX_NEXT = 19
    }
}
