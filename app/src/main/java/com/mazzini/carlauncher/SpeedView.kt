package com.mazzini.carlauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.animation.ValueAnimator
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/**
 * Velocimetro estilo painel digital: arco fino de 180 graus com marcas por dentro, digitos de 7
 * segmentos grandes com a velocidade e KM/H embaixo. Sem sinal de GPS mostra "--".
 */
class SpeedView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private val d = resources.displayMetrics.density
    private var speed: Int? = null
    private val startDeg = 135f   // canto inferior esquerdo
    private val sweepDeg = 180f   // sobe pela esquerda e termina no canto superior direito, como no modelo

    private val cyan = Color.parseColor("#00FFFF")
    private val lineGrey = Color.parseColor("#d0d0d0")

    // A barra acompanha a velocidade: vai de 0 ate MAX_KMH e anima suavemente a cada leitura do GPS
    private val maxKmh = 220f
    private var shown = 0f              // valor exibido na barra (anima em direcao a velocidade)
    private var anim: ValueAnimator? = null
    private val progress = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4 * d
        strokeCap = Paint.Cap.ROUND
        color = cyan
    }

    // Contorno fino claro, como o arco do modelo
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2 * d
        strokeCap = Paint.Cap.ROUND
        color = lineGrey
    }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4 * d
        strokeCap = Paint.Cap.ROUND
        color = lineGrey
    }
    private val digit = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = cyan
    }
    private val unit = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = lineGrey
        textAlign = Paint.Align.RIGHT
        typeface = AppFont.light()
        letterSpacing = 0.1f
        textSize = 16 * d
    }

    /** null = sem sinal de GPS: mostra "--" e nenhum progresso. */
    fun setSpeed(kmh: Int?) {
        speed = kmh
        val target = (kmh ?: 0).toFloat().coerceIn(0f, maxKmh)
        anim?.cancel()
        anim = ValueAnimator.ofFloat(shown, target).apply {
            duration = 600L
            addUpdateListener {
                shown = it.animatedValue as Float
                invalidate()
            }
            start()
        }
        contentDescription = if (kmh == null) "Velocidade: sem sinal de GPS" else "Velocidade: $kmh quilômetros por hora"
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val w = width.toFloat()
        val h = height.toFloat()
        // O arco ocupa a altura toda (alinhado com a foto do carro) e o conjunto fica centralizado na largura (como o radio)
        val r = h / 2f - 2 * d
        // Conjunto = arco (2r) + digitos ate a borda direita do KM/H (~1,08r a partir do centro do arco)
        val contentW = 2.08f * r
        val cx = (w - contentW) / 2f + r
        // O arco e a metade de cima do circulo, e os digitos/KM/H ficam embaixo dele.
        // Desloca o centro para que o conjunto inteiro (arco + digitos + KM/H) fique no meio da altura.
        val cy = h / 2f + 0.305f * r - 8 * d
        val box = RectF(cx - r, cy - r, cx + r, cy + r)

        // Arco fino de contorno
        c.drawArc(box, startDeg, sweepDeg, false, track)

        // Barra de progresso: cresce junto com a velocidade
        val frac = (shown / maxKmh).coerceIn(0f, 1f)
        if (frac > 0f) c.drawArc(box, startDeg, sweepDeg * frac, false, progress)

        // 11 marcas por dentro do arco; as que a velocidade ja alcancou acendem
        for (i in 0..10) {
            val rad = Math.toRadians((startDeg + sweepDeg * i / 10f).toDouble())
            val r1 = r - 8 * d
            val r2 = r - 18 * d
            tick.color = if (i / 10f <= frac + 0.001f) cyan else lineGrey
            c.drawLine(
                cx + (r1 * cos(rad)).toFloat(), cy + (r1 * sin(rad)).toFloat(),
                cx + (r2 * cos(rad)).toFloat(), cy + (r2 * sin(rad)).toFloat(), tick
            )
        }

        // Digitos grandes, um pouco deslocados para a direita (o arco fica a esquerda)
        val text = (speed ?: 0).toString()
        // Igual ao modelo: digitos grandes um pouco a direita do centro do arco,
        // e KM/H embaixo, alinhado com a borda direita dos digitos
        val digitH = r * 0.88f
        val digitsCx = cx + r * 0.2f
        val top = cy - digitH / 2f - r * 0.05f
        drawSevenSeg(c, text, digitsCx, top, digitH)
        val digitsRight = digitsCx + digitH        // 3 digitos + 2 espacos = 2 x altura
        c.drawText("KM/H", digitsRight, top + digitH + 16 * d, unit)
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
