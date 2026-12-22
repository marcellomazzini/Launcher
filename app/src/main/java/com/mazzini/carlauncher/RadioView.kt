package com.mazzini.carlauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Movie
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.sin

/**
 * Widget de radio no estilo do modelo: nome da emissora, frequencia grande em ciano,
 * setas para trocar a frequencia e barras de equalizador animadas embaixo.
 * Toque na metade esquerda/direita troca a frequencia em 0,1 MHz; toque no meio abre o app de radio.
 */
class RadioView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private val d = resources.displayMetrics.density
    private val cyan = Color.parseColor("#00FFFF")
    private val muted = Color.parseColor("#b3b3b3")

    var stationName: String = "Jovem Pan"
        set(value) { field = value; invalidate() }

    var frequency: Float = 100.9f
        private set

    /** Chamado quando a frequencia muda pelas setas (para salvar). */
    var onFrequencyChanged: ((Float) -> Unit)? = null
    /** Chamado quando o usuario toca no meio do widget (abre o app de radio). */
    var onOpen: (() -> Unit)? = null
    /** Seta esquerda: volta na lista de favoritas do app de radio. Retorna false se nao conseguiu (cai no passo de frequencia). */
    var onPrev: (() -> Boolean)? = null
    /** Seta direita: avanca na lista de favoritas do app de radio. Retorna false se nao conseguiu (cai no passo de frequencia). */
    var onNext: (() -> Boolean)? = null

    /** Estado do radio (tocando ou pausado): muda o icone de play/pause no canto. */
    var playing: Boolean = false
        set(value) { field = value; invalidate() }
    /** Toque no icone de play/pause: liga ou desliga o radio sem abrir o app. Oculto por padrao (codigo guardado). */
    var onTogglePower: (() -> Unit)? = null
    /** Mostra o icone de play/pause no canto. Desligado: o canto nao aparece e o toque cai na seta da direita. */
    var showPowerButton: Boolean = false
        set(value) { field = value; invalidate() }
    /** Segurar o widget por alguns segundos (escolher o app que abre). */
    var onLongPress: (() -> Unit)? = null
    /** Niveis do equalizador (0..1 por barra), vindos do audio. Null = animacao padrao. */
    var levels: FloatArray? = null
        set(value) { field = value; invalidate() }


    private var phase = 0f
    private val handler = Handler(Looper.getMainLooper())
    private val animate = object : Runnable {
        override fun run() {
            phase += 0.35f
            // Com niveis do audio, cada leitura do audio ja redesenha o widget
            if (levels == null) invalidate()
            handler.postDelayed(this, 80)
        }
    }

    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#000000")
    }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1 * d
        color = Color.parseColor("#262626")
    }
    // Titulo "RADIO FM" em cima e nome da emissora embaixo, igual ao player do Spotify
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = muted
        textAlign = Paint.Align.LEFT
        typeface = AppFont.bold()
        textSize = 12 * d
    }
    private val name = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = AppFont.bold()
        textSize = 18 * d
    }
    private val freq = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = cyan
        textAlign = Paint.Align.LEFT
        typeface = AppFont.bold()
        textSize = 56 * d
    }
    private val fmLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.LEFT
        typeface = AppFont.regular()
        textSize = 20 * d
    }
    private val chevron = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5 * d
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.WHITE
    }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = cyan
    }
    private val powerIcon = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }
    // Botao apertado agora: 1 = voltar, 2 = avancar, 3 = play/pause (0 = nenhum)
    private var pressZone = 0

    init {
        contentDescription = "Rádio FM"
    }

    fun setFrequency(f: Float) {
        frequency = (Math.round(f * 10) / 10f).coerceIn(87.5f, 107.9f)
        invalidate()
    }

    private fun step(delta: Float) {
        setFrequency(frequency + delta)
        onFrequencyChanged?.invoke(frequency)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        handler.post(animate)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(animate)
        super.onDetachedFromWindow()
    }

    private var downX = 0f
    private var downY = 0f
    private var longFired = false
    private val longPress = Runnable {
        longFired = true
        pressZone = 0
        invalidate()
        onLongPress?.invoke()
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.action) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x
                downY = e.y
                longFired = false
                pressZone = when {
                    showPowerButton && e.x > width - 48 * d && e.y < 48 * d -> 3
                    e.x < width / 3f -> 1
                    e.x > width - width / 3f -> 2
                    else -> 0
                }
                if (onLongPress != null) handler.postDelayed(longPress, LONG_PRESS_MS)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                // Arrastou: nao e segurada
                if (abs(e.x - downX) > 20 * d || abs(e.y - downY) > 20 * d) handler.removeCallbacks(longPress)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPress)
                pressZone = 0; invalidate(); return true
            }
            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(longPress)
                pressZone = 0
                invalidate()
                if (longFired) return true
                if (abs(e.x - downX) > 20 * d) return true
                val third = width / 3f
                when {
                    showPowerButton && e.x > width - 48 * d && e.y < 48 * d -> onTogglePower?.invoke()
                    e.x < third -> { if (onPrev?.invoke() != true) step(-0.1f) }
                    e.x > width - third -> { if (onNext?.invoke() != true) step(0.1f) }
                    else -> { performClick() }
                }
                return true
            }
        }
        return super.onTouchEvent(e)
    }

    override fun performClick(): Boolean {
        super.performClick()
        onOpen?.invoke()
        return true
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val w = width.toFloat()
        val h = height.toFloat()
        val r = 16 * d
        c.drawRoundRect(RectF(0f, 0f, w, h), r, r, bg)
        c.drawRoundRect(RectF(0.5f * d, 0.5f * d, w - 0.5f * d, h - 0.5f * d), r, r, stroke)

        // Mesmas linhas do player do Spotify: a caixa de texto comeca com 12dp de padding
        // e o titulo fica logo abaixo do rotulo, usando as metricas de fonte do TextView
        val pad = 12 * d
        val labelFm = label.fontMetrics
        val nameFm = name.fontMetrics
        val labelBase = pad - labelFm.top
        val labelLineH = labelFm.bottom - labelFm.top
        val nameBase = pad + labelLineH - nameFm.top
        c.drawText("RÁDIO FM", 18 * d, labelBase, label)
        c.drawText(stationName, width / 2f, nameBase, name)

        // Frequencia grande + FM lado a lado, centralizados no widget
        val text = String.format("%.1f", frequency).replace('.', ',')
        val baseline = h * 0.6f
        val textW = freq.measureText(text)
        val fmW = fmLabel.measureText("FM")
        val groupW = textW + 8 * d + fmW
        val groupX = w / 2f - groupW / 2f
        c.drawText(text, groupX, baseline, freq)
        c.drawText("FM", groupX + textW + 8 * d, baseline, fmLabel)

        // Setas
        // Zoom pequeno no botao apertado, para mostrar que o toque foi registrado
        val zoom = 1.15f
        val leftCx = 26 * d
        val rightCx = w - 26 * d
        val cy = h * 0.5f
        c.save()
        if (pressZone == 1) c.scale(zoom, zoom, leftCx, cy)
        // Branco normal; azul agua so enquanto o botao esta apertado
        chevron.color = if (pressZone == 1) cyan else Color.WHITE
        drawChevron(c, leftCx, cy, -1)
        c.restore()
        c.save()
        if (pressZone == 2) c.scale(zoom, zoom, rightCx, cy)
        chevron.color = if (pressZone == 2) cyan else Color.WHITE
        drawChevron(c, rightCx, cy, 1)
        c.restore()

        if (showPowerButton) {
            c.save()
            if (pressZone == 3) c.scale(zoom, zoom, w - 24 * d, 24 * d)
            powerIcon.color = if (pressZone == 3) cyan else Color.WHITE
            drawPower(c, w)
            c.restore()
        }

        // Equalizador: barras seguem o audio quando ha niveis; senao animacao padrao
        val bars = 18
        val areaTop = h - 58 * d
        val areaBottom = h - 18 * d
        val barW = 6 * d
        val gapW = 8 * d
        val eqW = bars * barW + (bars - 1) * gapW
        val eqX = w / 2f - eqW / 2f
        for (i in 0 until bars) {
            val x = eqX + i * (barW + gapW)
            val amp = levels?.getOrNull(i)?.coerceIn(0f, 1f) ?: ((sin(phase + i * 0.6f) + 1f) / 2f)
            val hBar = (areaBottom - areaTop) * (0.25f + 0.75f * amp)
            val rect = RectF(x, areaBottom - hBar, x + barW, areaBottom)
            c.drawRoundRect(rect, barW / 2, barW / 2, bar)
        }
    }

    /** Icone de play (triangulo) quando parado, pause (duas barras) quando tocando, no canto superior direito. */
    private fun drawPower(c: Canvas, w: Float) {
        val cx = w - 24 * d
        val cy = 24 * d
        if (playing) {
            c.drawRect(cx - 6 * d, cy - 7 * d, cx - 2 * d, cy + 7 * d, powerIcon)
            c.drawRect(cx + 2 * d, cy - 7 * d, cx + 6 * d, cy + 7 * d, powerIcon)
        } else {
            val p = Path().apply {
                moveTo(cx - 5 * d, cy - 7 * d)
                lineTo(cx + 7 * d, cy)
                lineTo(cx - 5 * d, cy + 7 * d)
                close()
            }
            c.drawPath(p, powerIcon)
        }
    }

    private fun drawChevron(c: Canvas, cx: Float, cy: Float, dir: Int) {
        val s = 14 * d
        val p = Path().apply {
            moveTo(cx - dir * s / 2, cy - s)
            lineTo(cx + dir * s / 2, cy)
            lineTo(cx - dir * s / 2, cy + s)
        }
        c.drawPath(p, chevron)
    }

    companion object {
        private const val LONG_PRESS_MS = 2000L
    }
}
