package com.mazzini.carlauncher

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Registro de diagnostico na propria central: foco de audio, teclas do volante, tela inicial e radio.
 * Guarda as ultimas linhas em um arquivo, e a tela "Diagnostico" mostra. Sem terminal.
 */
object Diag {
    private const val FILE = "diag.log"
    private const val MAX_LINES = 300
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    @Synchronized
    fun log(ctx: Context, msg: String) {
        try {
            val f = File(ctx.filesDir, FILE)
            val lines = (if (f.exists()) f.readLines() else emptyList()) + "${fmt.format(Date())} $msg"
            f.writeText(lines.takeLast(MAX_LINES).joinToString("\n") + "\n")
        } catch (e: Exception) {
            // Diagnostico nunca derruba o launcher
        }
    }

    fun read(ctx: Context): String =
        try { File(ctx.filesDir, FILE).takeIf { it.exists() }?.readText() ?: "" } catch (e: Exception) { "" }

    fun clear(ctx: Context) {
        try { File(ctx.filesDir, FILE).delete() } catch (e: Exception) { }
    }
}
