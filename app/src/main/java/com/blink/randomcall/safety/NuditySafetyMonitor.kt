package com.blink.randomcall.safety

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * AI-assisted on-device content screen using skin-exposure heuristics on sampled frames.
 * High-confidence hits escalate for human moderation. Swap in a dedicated NSFW model for production.
 */
class NuditySafetyMonitor(
    private val onRiskDetected: (confidence: Float) -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private val running = AtomicBoolean(false)
    private var surfaceView: SurfaceView? = null
    private var hitStreak = 0

    fun start(view: SurfaceView) {
        surfaceView = view
        if (running.getAndSet(true)) return
        handler.post(tick)
    }

    fun stop() {
        running.set(false)
        handler.removeCallbacks(tick)
        surfaceView = null
        hitStreak = 0
    }

    fun release() = stop()

    private val tick = object : Runnable {
        override fun run() {
            if (!running.get()) return
            val view = surfaceView
            if (view == null || view.width < 32 || view.height < 32 || !view.holder.surface.isValid) {
                handler.postDelayed(this, INTERVAL_MS)
                return
            }
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            try {
                PixelCopy.request(view, bitmap, { result ->
                    if (result == PixelCopy.SUCCESS) {
                        val score = scoreExposure(bitmap)
                        bitmap.recycle()
                        if (score >= THRESHOLD) {
                            hitStreak += 1
                            if (hitStreak >= HIT_STREAK) {
                                onRiskDetected(score)
                                hitStreak = 0
                            }
                        } else {
                            hitStreak = 0
                        }
                    } else {
                        bitmap.recycle()
                    }
                    if (running.get()) handler.postDelayed(this, INTERVAL_MS)
                }, handler)
            } catch (_: Exception) {
                bitmap.recycle()
                if (running.get()) handler.postDelayed(this, INTERVAL_MS)
            }
        }
    }

    private fun scoreExposure(source: Bitmap): Float {
        val sample = Bitmap.createScaledBitmap(source, 64, 64, true)
        var skin = 0
        var total = 0
        for (y in 0 until sample.height) {
            for (x in 0 until sample.width) {
                val c = sample.getPixel(x, y)
                val r = Color.red(c)
                val g = Color.green(c)
                val b = Color.blue(c)
                total += 1
                if (isSkinTone(r, g, b)) skin += 1
            }
        }
        if (sample !== source) sample.recycle()
        if (total == 0) return 0f
        return skin.toFloat() / total.toFloat()
    }

    private fun isSkinTone(r: Int, g: Int, b: Int): Boolean {
        // Common YCrCb-ish skin gate used by lightweight NSFW heuristics.
        val y = 0.299 * r + 0.587 * g + 0.114 * b
        val cr = 0.713 * (r - y) + 128
        val cb = 0.564 * (b - y) + 128
        return r > 60 && g > 30 && b > 15 &&
            abs(r - g) > 10 && r > g && r > b &&
            cr in 133.0..173.0 && cb in 77.0..127.0
    }

    companion object {
        private const val INTERVAL_MS = 2_500L
        private const val THRESHOLD = 0.42f
        private const val HIT_STREAK = 2
    }
}
