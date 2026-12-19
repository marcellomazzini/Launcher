package com.mazzini.carlauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/**
 * Velocimetro estilo painel digital: arco de 270 graus com marcas, progresso ciano ate a velocidade
 * atual (0 a 200 km/h) e o numero em digitos de 7 segmentos no centro.
 */
class SpeedView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private val d = resources.displayMetrics.density
    private var speed: Int? = null
    private val maxKmh = 200f
    private val startDeg = 135f   // canto inferior esquerdo
    private val sweepDeg = 225f   // termina perto das 3 horas, como no modelo

    private val cyan = Color.parseColor("#00FFFF")
    private val lineGrey = Color.parseColor("#d0d0d0")

    // Contorno fino claro, como o arco do modelo
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3 * d
        strokeCap = Paint.Cap.ROUND
        color = lineGrey
    }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3 * d
        strokeCap = Paint.Cap.ROUND
        color = lineGrey
    }
    private val digit = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = cyan
    }
    private val unit = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = lineGrey
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        letterSpacing = 0.15f
        textSize = 20 * d
    }

    /** null = sem sinal de GPS: mostra "--" e nenhum progresso. */
    fun setSpeed(kmh: Int?) {
        speed = kmh
        invalidate()
        contentDescription = if (kmh == null) "Velocidade: sem sinal de GPS" else "Velocidade: $kmh quilômetros por hora"
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val r = minOf(w / 2f, h / 2f) - 22 * d
        val box = RectF(cx - r, cy - r, cx + r, cy + r)

        // Contorno do arco
        c.drawArc(box, startDeg, sweepDeg, false, track)

        // Marcas por dentro do arco (11 marcas, 0 a 200 km/h)
        for (i in 0..10) {
            val deg = startDeg + sweepDeg * i / 10f
            val rad = Math.toRadians(deg.toDouble())
            val r1 = r - 14 * d
            val r2 = r - 26 * d
            c.drawLine(
                cx + (r1 * cos(rad)).toFloat(), cy + (r1 * sin(rad)).toFloat(),
                cx + (r2 * cos(rad)).toFloat(), cy + (r2 * sin(rad)).toFloat(), tick
            )
        }

        // Numero em 7 segmentos no centro
        val text = speed?.toString() ?: "--"
        val digitH = r * 1.0f
        drawSevenSeg(c, text, cx, cy - digitH * 0.5f, digitH)
        c.drawText("km/h", cx, cy + digitH * 0.72f, unit)
    }

    /** Desenha o texto com digitos de 7 segmentos centrado em (cx, top), altura H. */
    private fun drawSevenSeg(c: Canvas, text: String, cx: Float, top: Float, hgt: Float) {
        val dw = hgt * 0.56f          // largura de cada digito
        val gap = hgt * 0.16f         // espaco entre digitos
        val total = text.length * dw + (text.length - 1) * gap
        var x = cx - total / 2f
        for (ch in text) {
            if (ch in '0'..'9') {
                drawDigit(c, ch - '0', x, top, dw, hgt)
            } else {
                // Traco para "--" sem sinal de GPS
                val t = hgt * 0.14f
                c.drawRect(x, top + hgt / 2f - t / 2f, x + dw, top + hgt / 2f + t / 2f, digit)
            }
            x += dw + gap
        }
    }

    // Segmentos: a=topo, b=sup.dir, c=inf.dir, d=base, e=inf.esq, f=sup.esq, g=meio
    private val segmentsOf = mapOf(
        0 to "abcdef", 1 to "bc", 2 to "abged", 3 to "abgcd", 4 to "fgbc",
        5 to "afgcd", 6 to "afgedc", 7 to "abc", 8 to "abcdefg", 9 to "abcdfg"
    )

    private fun drawDigit(c: Canvas, n: Int, x0: Float, y0: Float, w: Float, h: Float) {
        val t = h * 0.13f          // espessura do segmento
        val hf = t / 2f
        val slant = h * 0.12f      // inclinacao (itálico)
        val midY = h / 2f
        val xl = t * 0.5f
        val xr = w - t * 0.5f

        // Desloca o ponto pela inclinacao: topo vai mais para a direita
        fun sx(x: Float, y: Float) = x0 + x + slant * (h - y) / h
        fun sy(y: Float) = y0 + y

        fun hor(yc: Float): Path = Path().apply {
            moveTo(sx(xl, yc), sy(yc))
            lineTo(sx(xl + hf, yc - hf), sy(yc - hf))
            lineTo(sx(xr - hf, yc - hf), sy(yc - hf))
            lineTo(sx(xr, yc), sy(yc))
            lineTo(sx(xr - hf, yc + hf), sy(yc + hf))
            lineTo(sx(xl + hf, yc + hf), sy(yc + hf))
            close()
        }
        fun ver(xc: Float, yt: Float, yb: Float): Path = Path().apply {
            moveTo(sx(xc, yt), sy(yt))
            lineTo(sx(xc + hf, yt + hf), sy(yt + hf))
            lineTo(sx(xc + hf, yb - hf), sy(yb - hf))
            lineTo(sx(xc, yb), sy(yb))
            lineTo(sx(xc - hf, yb - hf), sy(yb - hf))
            lineTo(sx(xc - hf, yt + hf), sy(yt + hf))
            close()
        }

        val on = segmentsOf[n] ?: return
        for (seg in on) {
            val p = when (seg) {
                'a' -> hor(hf)
                'g' -> hor(midY)
                'd' -> hor(h - hf)
                'f' -> ver(xl, t * 0.5f, midY - hf)
                'b' -> ver(xr, t * 0.5f, midY - hf)
                'e' -> ver(xl, midY + hf, h - t * 0.5f)
                'c' -> ver(xr, midY + hf, h - t * 0.5f)
                else -> continue
            }
            c.drawPath(p, digit)
        }
    }
}
