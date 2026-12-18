package com.mazzini.carlauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View

/** Velocímetro: arco azul em semicírculo e número grande no centro. */
class SpeedView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private val d = resources.displayMetrics.density
    private var speed: Int? = null

    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 14 * d
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#1d7fa3")
    }
    private val num = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        textSize = 120 * d
    }
    private val unit = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#bdbdbd")
        textAlign = Paint.Align.CENTER
        textSize = 28 * d
    }

    /** null = sem sinal de GPS: mostra "--". */
    fun setSpeed(kmh: Int?) {
        speed = kmh
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val w = width.toFloat()
        val h = height.toFloat()
        val r = minOf(w / 2f - 20 * d, h - 20 * d)
        val cx = w / 2f
        val cy = h - 10 * d
        c.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), 180f, 180f, false, arc)
        c.drawText(speed?.toString() ?: "--", cx, cy - r * 0.25f, num)
        c.drawText("km/h", cx, cy - r * 0.25f + 44 * d, unit)
    }
}
