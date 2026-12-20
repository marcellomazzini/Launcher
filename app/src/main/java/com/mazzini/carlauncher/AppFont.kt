package com.mazzini.carlauncher

import android.content.Context
import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/** Fonte do launcher: Stage Grotesk (Light e Regular), carregada dos assets. */
object AppFont {
    private var light: Typeface? = null
    private var regular: Typeface? = null

    fun init(ctx: Context) {
        if (regular != null) return
        val am = ctx.applicationContext.assets
        light = try { Typeface.createFromAsset(am, "fonts/stagegrotesk-light.ttf") } catch (e: Exception) { null }
        regular = try { Typeface.createFromAsset(am, "fonts/stagegrotesk-regular.ttf") } catch (e: Exception) { null }
    }

    fun light(): Typeface = light ?: Typeface.create("sans-serif-light", Typeface.NORMAL)
    fun regular(): Typeface = regular ?: Typeface.DEFAULT
    fun bold(): Typeface = regular?.let { Typeface.create(it, Typeface.BOLD) } ?: Typeface.DEFAULT_BOLD

    /** Aplica a fonte em todos os textos da tela (mantem negrito quando ja era negrito). */
    fun apply(v: View) {
        if (v is TextView) {
            val isBold = ((v.typeface?.style ?: 0) and Typeface.BOLD) != 0
            v.typeface = if (isBold) bold() else regular()
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) apply(v.getChildAt(i))
    }
}
