package com.mazzini.carlauncher

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.AdapterView
import android.widget.ListView
import android.widget.Toast

/** Segurar um atalho abre esta lista. A escolha e salva na configuracao do item. */
class AppPickerActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val slot = intent.getStringExtra("slot") ?: run { finish(); return }
        val apps = loadLaunchableApps(this)
        val list = ListView(this).apply {
            setBackgroundColor(Color.BLACK)
            adapter = AppAdapter(this@AppPickerActivity, apps, compact = true)
            onItemClickListener = AdapterView.OnItemClickListener { _, _, pos, _ ->
                val a = apps[pos].activityInfo
                val comp = ComponentName(a.packageName, a.name).flattenToString()
                if (slot == "map") {
                    // Card do mapa: guarda o app de mapas escolhido (fica fora da lista de itens)
                    getSharedPreferences("launcher_ui", MODE_PRIVATE).edit().putString("map_target", comp).apply()
                } else {
                    val cfg = LauncherStore.load(this@AppPickerActivity)
                    cfg.all().find { it.id == slot }?.let {
                        it.target = comp
                        it.type = "app"
                    }
                    LauncherStore.save(this@AppPickerActivity, cfg)
                }
                Toast.makeText(this@AppPickerActivity, "Atalho salvo", Toast.LENGTH_SHORT).show()
                setResult(RESULT_OK, Intent().putExtra("target", comp))
                finish()
            }
        }
        setContentView(list)
    }
}
