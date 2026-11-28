package com.blink.randomcall.safety

import android.media.audiofx.Visualizer
import android.util.Log
import kotlin.math.sqrt

/**
 * Anti-harassment signal monitor using microphone energy bursts as a proxy for shouting/abuse.
 * Combined with user reports on the server for repeat-offender enforcement.
 */
class HarassmentMonitor(
    private val onHarassmentSignal: (intensity: Float) -> Unit
) {
    private var visualizer: Visualizer? = null
    private var burstCount = 0
    private var lastBurstAt = 0L

    fun start(audioSessionId: Int = 0) {
        stop()
        try {
            visualizer = Visualizer(audioSessionId).apply {
                captureSize = Visualizer.getCaptureSizeRange()[1]
                setDataCaptureListener(
                    object : Visualizer.OnDataCaptureListener {
                        override fun onWaveFormDataCapture(
                            visualizer: Visualizer?,
                            waveform: ByteArray?,
                            samplingRate: Int
                        ) {
                            waveform ?: return
                            val rms = rms(waveform)
                            if (rms > BURST_THRESHOLD) {
                                val now = System.currentTimeMillis()
                                if (now - lastBurstAt < WINDOW_MS) {
                                    burstCount += 1
                                } else {
                                    burstCount = 1
                                }
                                lastBurstAt = now
                                if (burstCount >= BURST_COUNT) {
                                    burstCount = 0
                                    onHarassmentSignal(rms)
                                }
                            }
                        }

                        override fun onFftDataCapture(
                            visualizer: Visualizer?,
                            fft: ByteArray?,
                            samplingRate: Int
                        ) = Unit
                    },
                    Visualizer.getMaxCaptureRate() / 2,
                    true,
                    false
                )
                enabled = true
            }
        } catch (e: Exception) {
            Log.w(TAG, "Harassment monitor unavailable: ${e.message}")
        }
    }

    fun stop() {
        try {
            visualizer?.enabled = false
            visualizer?.release()
        } catch (_: Exception) {
        }
        visualizer = null
        burstCount = 0
    }

    private fun rms(waveform: ByteArray): Float {
        var sum = 0.0
        for (b in waveform) {
            val v = (b.toInt() and 0xFF) - 128
            sum += v * v
        }
        return sqrt(sum / waveform.size).toFloat()
    }

    companion object {
        private const val TAG = "HarassmentMonitor"
        private const val BURST_THRESHOLD = 48f
        private const val BURST_COUNT = 4
        private const val WINDOW_MS = 4_000L
    }
}
