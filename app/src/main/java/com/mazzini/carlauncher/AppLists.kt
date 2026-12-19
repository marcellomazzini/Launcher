package com.mazzini.carlauncher

import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Apps com icone de abrir. O proprio launcher so aparece quando includeSelf for true (lista Ver todos os apps). */
fun loadLaunchableApps(ctx: Context, includeSelf: Boolean = false): List<ResolveInfo> {
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return ctx.packageManager.queryIntentActivities(intent, 0)
        .filter { includeSelf || it.activityInfo.packageName != ctx.packageName }
        .sortedBy { it.loadLabel(ctx.packageManager).toString().lowercase() }
}

/** Adapter simples: ícone + nome, para grade ou lista. */
class AppAdapter(private val ctx: Context, private val apps: List<ResolveInfo>, private val compact: Boolean) : BaseAdapter() {
    override fun getCount() = apps.size
    override fun getItem(p: Int) = apps[p]
    override fun getItemId(p: Int) = p.toLong()

    override fun getView(pos: Int, convert: View?, parent: ViewGroup?): View {
        val info = apps[pos]
        val pm = ctx.packageManager
        val row = LinearLayout(ctx).apply {
            orientation = if (compact) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(12, 12, 12, 12)
        }
        val icon = ImageView(ctx).apply {
            setImageDrawable(info.loadIcon(pm))
            layoutParams = LinearLayout.LayoutParams(48 * ctx.resources.displayMetrics.density.toInt(),
                48 * ctx.resources.displayMetrics.density.toInt())
        }
        val label = TextView(ctx).apply {
            text = info.loadLabel(pm)
            setTextColor(Color.WHITE)
            textSize = if (compact) 16f else 13f
            gravity = Gravity.CENTER
            setPadding(12, 0, 0, 0)
        }
        row.addView(icon)
        row.addView(label)
        return row
    }
}
