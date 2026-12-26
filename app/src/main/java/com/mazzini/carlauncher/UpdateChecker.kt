package com.mazzini.carlauncher

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Verifica, baixa e instala a nova versao do CarLauncher a partir da ultima release no GitHub. */
object UpdateChecker {
    private const val LATEST_API = "https://api.github.com/repos/marcellomazzini/Launcher/releases/latest"
    private const val APK_NAME = "carlauncher.apk"

    class Info(val current: Int, val latest: Int, val available: Boolean, val tag: String, val url: String, val notes: String)

    /** Versao instalada = numero do build (versionCode igual ao numero da release). */
    fun installedCode(ctx: Context): Int = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionCode
    } catch (e: Exception) { 0 }

    /** Consulta a ultima release. Deve rodar fora da thread principal. */
    fun check(ctx: Context): Info {
        val current = installedCode(ctx)
        val conn = URL(LATEST_API).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15000
            conn.readTimeout = 15000
            conn.setRequestProperty("User-Agent", "CarLauncher")
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val tag = json.optString("tag_name")
            val latest = tag.removePrefix("v").toIntOrNull() ?: 0
            var url = ""
            val assets = json.optJSONArray("assets")
            if (assets != null) for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name") == APK_NAME) url = a.optString("browser_download_url")
            }
            return Info(current, latest, latest > current && url.isNotEmpty(), tag, url, json.optString("body").take(600))
        } finally {
            conn.disconnect()
        }
    }

    /** Baixa o APK para a pasta de cache do app. Devolve o arquivo, ou null se falhar. */
    fun download(ctx: Context, url: String): File? {
        val out = File(ctx.cacheDir, "update/$APK_NAME")
        out.parentFile?.mkdirs()
        val conn = URL(url).openConnection() as HttpURLConnection
        return try {
            conn.connectTimeout = 15000
            conn.readTimeout = 60000
            conn.setRequestProperty("User-Agent", "CarLauncher")
            conn.inputStream.use { inp -> out.outputStream().use { inp.copyTo(it) } }
            out
        } catch (e: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    /** Instala pela API PackageInstaller: o Android mostra a confirmacao na tela do carro. */
    fun install(ctx: Context, apk: File) {
        val pi = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        val id = pi.createSession(params)
        pi.openSession(id).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            // Intent explicito para o receiver (sem intent-filter no manifesto, a acao sozinha nao chega)
            val intent = Intent(ctx, UpdateReceiver::class.java).setAction(UpdateReceiver.ACTION)
            // O instalador preenche o status nesse intent: no Android 12+ precisa ser mutavel
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pending = PendingIntent.getBroadcast(ctx, id, intent, flags)
            session.commit(pending.intentSender)
        }
    }
    private fun toastMain(ctx: Context, msg: String) {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    /** Botao "Atualizar" da central: verifica, baixa e abre a confirmacao de instalacao. */
    fun checkAndInstall(ctx: Context) {
        Thread {
            try {
                val i = check(ctx)
                if (!i.available) {
                    toastMain(ctx, "Você já está na versão mais nova (${i.current})")
                    return@Thread
                }
                toastMain(ctx, "Baixando a versão ${i.latest}...")
                val apk = download(ctx, i.url)
                if (apk == null) {
                    toastMain(ctx, "Falha ao baixar a atualização")
                    return@Thread
                }
                install(ctx, apk)
            } catch (e: Exception) {
                toastMain(ctx, "Não consegui verificar: ${e.message}")
            }
        }.start()
    }

    /** Ao ligar a central: avisa se houver versao nova. Sem internet, fica quieto. */
    fun notifyIfAvailable(ctx: Context) {
        Thread {
            try {
                val i = check(ctx)
                if (i.available) toastMain(ctx, "Atualização ${i.latest} disponível: toque em Atualizar em Sistema")
            } catch (e: Exception) {
                // sem internet ao ligar: ignora
            }
        }.start()
    }

}

/** Recebe o resultado da instalacao: pede a confirmacao na tela ou avisa o resultado. */
class UpdateReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION = "com.mazzini.carlauncher.INSTALL_RESULT"
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (confirm != null) ctx.startActivity(confirm)
            }
            PackageInstaller.STATUS_SUCCESS -> Toast.makeText(ctx, "CarLauncher atualizado", Toast.LENGTH_LONG).show()
            else -> {
                val why = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "erro desconhecido"
                Toast.makeText(ctx, "Atualização não instalada: $why", Toast.LENGTH_LONG).show()
            }
        }
    }

}
