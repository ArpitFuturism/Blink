package com.blink.randomcall.face

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Periodically samples the local camera preview and reports whether a face is visible.
 */
class FacePresenceMonitor(
    private val onFaceVisibilityChanged: (visible: Boolean) -> Unit
) {
    private val detector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
            .setMinFaceSize(0.15f)
            .build()
    )

    private val handler = Handler(Looper.getMainLooper())
    private val running = AtomicBoolean(false)
    private var surfaceView: SurfaceView? = null
    private var lastVisible: Boolean? = null
    private var missCount = 0

    fun start(view: SurfaceView) {
        surfaceView = view
        if (running.getAndSet(true)) return
        handler.post(tick)
    }

    fun stop() {
        running.set(false)
        handler.removeCallbacks(tick)
        surfaceView = null
        lastVisible = null
        missCount = 0
    }

    fun release() {
        stop()
        detector.close()
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running.get()) return
            val view = surfaceView
            if (view == null || view.width <= 0 || view.height <= 0 || !view.holder.surface.isValid) {
                handler.postDelayed(this, INTERVAL_MS)
                return
            }
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            try {
                PixelCopy.request(view, bitmap, { result ->
                    if (result == PixelCopy.SUCCESS) {
                        analyze(bitmap)
                    } else {
                        bitmap.recycle()
                    }
                    if (running.get()) {
                        handler.postDelayed(this, INTERVAL_MS)
                    }
                }, handler)
            } catch (_: Exception) {
                bitmap.recycle()
                if (running.get()) {
                    handler.postDelayed(this, INTERVAL_MS)
                }
            }
        }
    }

    private fun analyze(bitmap: Bitmap) {
        val image = InputImage.fromBitmap(bitmap, 0)
        detector.process(image)
            .addOnSuccessListener { faces ->
                bitmap.recycle()
                val visible = faces.isNotEmpty()
                if (visible) {
                    missCount = 0
                    publish(true)
                } else {
                    missCount += 1
                    if (missCount >= MISS_THRESHOLD) {
                        publish(false)
                    }
                }
            }
            .addOnFailureListener {
                bitmap.recycle()
            }
    }

    private fun publish(visible: Boolean) {
        if (lastVisible == visible) return
        lastVisible = visible
        onFaceVisibilityChanged(visible)
    }

    companion object {
        private const val INTERVAL_MS = 2_000L
        private const val MISS_THRESHOLD = 2
    }
}
