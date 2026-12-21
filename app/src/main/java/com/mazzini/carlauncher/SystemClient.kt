package com.mazzini.carlauncher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Parcel
import android.util.Log

/**
 * Cliente do servico de sistema do head unit (com.jancar.services.system.ISystem).
 * closeBackLight(1) apaga so a luz da tela (BKL_OFF), o mesmo atalho "Tela apagada" da barra oculta.
 * reboot() reinicia o Android da central, mas so funciona depois de TX_REBOOT ser confirmado.
 */
class SystemClient(private val ctx: Context) {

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

    /**
     * Reinicia o Android da central (so a multimidia, a energia continua ligada).
     * TX_REBOOT ainda nao foi confirmado: enquanto for -1, nao envia nada.
     */
    fun reboot(): Boolean {
        if (TX_REBOOT < 0) {
            Log.w(TAG, "reboot: código da transação ainda não configurado")
            return false
        }
        val b = binder ?: run {
            start()
            return false
        }
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(DESCRIPTOR)
            b.transact(TX_REBOOT, data, reply, 0)
            reply.readException()
            true
        } catch (e: Exception) {
            Log.w(TAG, "reboot falhou", e)
            false
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    /** Apaga a luz da tela. Retorna false se o servico nao respondeu. */
    fun closeBackLight(): Boolean {
        val b = binder ?: run {
            start()
            return false
        }
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(DESCRIPTOR)
            data.writeInt(1) // powerKeyAction (o servico ignora e usa BKL_OFF)
            b.transact(TX_CLOSE_BACKLIGHT, data, reply, 0)
            reply.readException()
            true
        } catch (e: Exception) {
            Log.w(TAG, "closeBackLight falhou", e)
            false
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    companion object {
        private const val TAG = "SystemClient"
        // Codigo da transacao reboot() no ISystem. -1 = ainda nao confirmado, o botao nao envia nada.
        private const val TX_REBOOT = -1
        private const val PACKAGE = "com.jancar.services"
        private const val ACTION = "com.jancar.services.action.system"
        private const val DESCRIPTOR = "com.jancar.services.system.ISystem"
        private const val TX_CLOSE_BACKLIGHT = 10
    }
}
