package com.mazzini.carlauncher

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.GridView
import android.widget.AdapterView

/** Ver todos os apps: grade com todos os apps que têm ícone. */
class AllAppsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val apps = loadLaunchableApps(this)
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
        }
        setContentView(grid)
    }
}
