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
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView

/** Ver todos os apps: grade com todos os apps que têm ícone. */
class AllAppsActivity : Activity() {
    /** Data em que o app foi instalado pela primeira vez (0 se nao conseguir ler). */
    private fun installTime(pkg: String): Long = try {
        packageManager.getPackageInfo(pkg, 0).firstInstallTime
    } catch (e: Exception) {
        0L
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Apps instalados por ultimo ficam no comeco; os de fabrica (instalados ha mais tempo) vao para o fim
        val apps = loadLaunchableApps(this, includeSelf = true)
            .sortedByDescending { installTime(it.activityInfo.packageName) }
        val grid = GridView(this).apply {
            numColumns = 6
            // Fundo transparente: o wallpaper aparece atras da grade
            setBackgroundColor(Color.TRANSPARENT)
            cacheColorHint = Color.TRANSPARENT
            selector = ColorDrawable(Color.TRANSPARENT)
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
        // Wallpaper escuro atras, com uma sombra por cima para os nomes ficarem legiveis
        val wallpaper = ImageView(this).apply {
            setImageResource(R.drawable.wallpaper_apps)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        val shade = View(this).apply { setBackgroundColor(0x99000000.toInt()) }
        val root = FrameLayout(this)
        root.addView(wallpaper, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        root.addView(shade, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        root.addView(grid, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        setContentView(root)
    }
}
