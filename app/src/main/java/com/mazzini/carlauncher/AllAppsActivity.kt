package com.mazzini.carlauncher

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.widget.GridView
import android.widget.AdapterView
import android.widget.Toast

/** Ver todos os apps: grade com todos os apps que têm ícone. */
class AllAppsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val apps = loadLaunchableApps(this, includeSelf = true)
        val grid = GridView(this).apply {
            numColumns = 5
            setBackgroundColor(Color.BLACK)
            adapter = AppAdapter(this@AllAppsActivity, apps, compact = false)
            setPadding(24, 24, 24, 24)
            onItemClickListener = AdapterView.OnItemClickListener { _, _, pos, _ ->
                val a = apps[pos].activityInfo
                val intent = Intent(Intent.ACTION_MAIN)
                    .setComponent(ComponentName(a.packageName, a.name))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(intent)
            }
            // Segurar um app: opcao de desinstalar (o proprio launcher nao pode ser removido aqui)
            onItemLongClickListener = AdapterView.OnItemLongClickListener { _, _, pos, _ ->
                val info = apps[pos]
                val pkg = info.activityInfo.packageName
                if (pkg == packageName) {
                    Toast.makeText(this@AllAppsActivity, "Este é o launcher", Toast.LENGTH_SHORT).show()
                    return@OnItemLongClickListener true
                }
                AlertDialog.Builder(this@AllAppsActivity)
                    .setTitle("Desinstalar ${info.loadLabel(packageManager)}?")
                    .setPositiveButton("Desinstalar") { _, _ ->
                        startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                    .setNegativeButton("Cancelar", null)
                    .show()
                true
            }
        }
        setContentView(grid)
    }
}
