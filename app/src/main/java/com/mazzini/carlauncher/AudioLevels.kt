package com.mazzini.carlauncher

import android.media.audiofx.Visualizer
import android.util.Log

/**
 * Le o audio que sai pelo sistema (mix global, sessao 0) e converte em niveis por barra
 * para o equalizador do widget de radio. Se o aparelho nao permitir, nao faz nada
 * e o widget volta para a animacao padrao.
 */
class AudioLevels(private val onLevels: (FloatArray) -> Unit) {
    private var viz: Visualizer? = null
    private val bands = 18
    private val smooth = FloatArray(bands)

    fun start() {
        if (viz != null) return
        try {
            val v = Visualizer(0)
            v.captureSize = Visualizer.getCaptureSizeRange()[1]
            v.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(vis: Visualizer?, waveform: ByteArray?, samplingRate: Int) {}

                override fun onFftDataCapture(vis: Visualizer?, fft: ByteArray?, samplingRate: Int) {
                    if (fft == null) return
                    onLevels(bandsOf(fft))
                }
            }, Visualizer.getMaxCaptureRate() / 2, false, true)
            v.enabled = true
            viz = v
            Log.i(TAG, "Equalizador ativo (sessão 0)")
        } catch (e: Exception) {
            Log.w(TAG, "Equalizador indisponível: ${e.message}")
            viz = null
        }
    }

    fun stop() {
        try {
            viz?.enabled = false
            viz?.release()
        } catch (e: Exception) {
        }
        viz = null
    }

    /** Converte a FFT (pares real/imaginario por frequencia) em 18 barras, com queda suave. */
    private fun bandsOf(fft: ByteArray): FloatArray {
        val bins = fft.size / 2
        val usable = bins - 1          // ignora o componente DC (bin 0)
        val perBand = usable / bands
        if (perBand < 1) return smooth
        for (b in 0 until bands) {
            var sum = 0f
            for (k in 0 until perBand) {
                val bin = 1 + b * perBand + k
                val re = fft[bin * 2].toFloat()
                val im = fft[bin * 2 + 1].toFloat()
                sum += Math.sqrt((re * re + im * im).toDouble()).toFloat()
            }
            // Magnitude em 0..1 com escala logaritmica para o equalizador nao ficar sempre baixo
            val v = Math.min(1f, Math.log10(1.0 + (sum / perBand) / 8.0).toFloat() * 1.6f)
            smooth[b] = if (v > smooth[b]) v else smooth[b] * 0.8f
        }
        return smooth.copyOf()
    }

    companion object {
        private const val TAG = "AudioLevels"
    }
}
