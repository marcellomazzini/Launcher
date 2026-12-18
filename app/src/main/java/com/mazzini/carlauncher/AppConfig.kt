package com.mazzini.carlauncher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.Toast

object AppConfig {
    /**
     * Abre o app salvo. Aceita "pacote/atividade" ou so o "pacote"
     * (usa a tela inicial do app). Retorna false se nao houver app ou se nao abrir.
     */
    fun launch(ctx: Context, target: String?): Boolean {
        if (target.isNullOrEmpty()) return false
        val intent = if (target.contains("/")) {
            val cn = ComponentName.unflattenFromString(target) ?: return false
            Intent(Intent.ACTION_MAIN).setComponent(cn)
        } else {
            ctx.packageManager.getLaunchIntentForPackage(target)
        }
        if (intent == null) {
            Toast.makeText(ctx, "App não encontrado", Toast.LENGTH_SHORT).show()
            return false
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            ctx.startActivity(intent)
            true
        } catch (e: Exception) {
            Toast.makeText(ctx, "Não foi possível abrir o app", Toast.LENGTH_SHORT).show()
            false
        }
    }
}
