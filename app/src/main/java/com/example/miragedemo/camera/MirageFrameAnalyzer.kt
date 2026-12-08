package com.example.miragedemo.camera

import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Thread-safe gate enforcing:
 * 1. Immediate rejection when paused or when the app is invisible / screen is off.
 * 2. Single in-flight inference backpressure (never queues up frames).
 * 3. User-configurable sampling interval (`samplingIntervalMs`) measured from the completion
 *    of the previous inference pass, avoiding unnecessary `Bitmap` allocations and CPU/NPU burn.
 */
class SamplingRateGate(
    private val clockMsProvider: () -> Long = SystemClock::elapsedRealtime
) {
    private val inFlight = AtomicBoolean(false)

    @Volatile
    private var lastCompletedAtMs: Long = 0L

    @Volatile
    private var hasCompletedOnce: Boolean = false

    fun tryAcquire(isPaused: Boolean, samplingIntervalMs: Long): Boolean {
        if (isPaused) return false

        val interval = samplingIntervalMs.coerceAtLeast(0L)
        if (interval > 0L && hasCompletedOnce) {
            val elapsed = clockMsProvider() - lastCompletedAtMs
            if (elapsed in 0 until interval) {
                return false
            }
        }

        return inFlight.compareAndSet(false, true)
    }

    fun release(recordSampleTimestamp: Boolean) {
        if (recordSampleTimestamp) {
            lastCompletedAtMs = clockMsProvider()
            hasCompletedOnce = true
        }
        inFlight.set(false)
    }

    fun resetThrottle() {
        hasCompletedOnce = false
        lastCompletedAtMs = 0L
    }
}

/**
 * Non-blocking CameraX [ImageAnalysis.Analyzer] that throttles frame sampling according to
 * [samplingIntervalMsProvider], stops immediately when [isPausedProvider] is true (e.g., frozen,
 * backgrounded, or screen off), converts the accepted frame into an upright scaled [Bitmap]
 * (`ARGB_8888`), releases the [ImageProxy] buffer back to CameraX before running inference,
 * and hands the frame to [onUprightFrameReady].
 */
class MirageFrameAnalyzer(
    private val isPausedProvider: () -> Boolean,
    private val samplingIntervalMsProvider: () -> Long,
    private val maxLongSideProvider: () -> Int,
    private val onUprightFrameReady: (uprightBitmap: Bitmap, finishCallback: () -> Unit) -> Unit,
    private val gate: SamplingRateGate = SamplingRateGate()
) : ImageAnalysis.Analyzer {

    fun resetThrottle() {
        gate.resetThrottle()
    }

    override fun analyze(image: ImageProxy) {
        if (!gate.tryAcquire(
                isPaused = isPausedProvider(),
                samplingIntervalMs = samplingIntervalMsProvider()
            )
        ) {
            // Drop immediately without allocating a Bitmap
            image.close()
            return
        }

        val uprightBitmap: Bitmap? = try {
            if (isPausedProvider()) {
                null
            } else {
                val rawBitmap = image.toBitmap()
                val rotationDegrees = image.imageInfo.rotationDegrees
                val targetMaxSide = maxLongSideProvider().coerceIn(320, 1280)
                transformToUprightScaledBitmap(rawBitmap, rotationDegrees, targetMaxSide)
            }
        } catch (_: Throwable) {
            null
        } finally {
            // Release CameraX hardware buffer BEFORE running Mirage inference
            image.close()
        }

        if (uprightBitmap == null) {
            gate.release(recordSampleTimestamp = false)
            return
        }

        onUprightFrameReady(uprightBitmap) {
            gate.release(recordSampleTimestamp = true)
        }
    }

    private fun transformToUprightScaledBitmap(
        source: Bitmap,
        rotationDegrees: Int,
        maxLongSide: Int
    ): Bitmap {
        val rotatedWidth = if (rotationDegrees % 180 != 0) source.height else source.width
        val rotatedHeight = if (rotationDegrees % 180 != 0) source.width else source.height
        val currentLongSide = max(rotatedWidth, rotatedHeight).coerceAtLeast(1)
        val scale = if (currentLongSide > maxLongSide) {
            maxLongSide.toFloat() / currentLongSide.toFloat()
        } else {
            1f
        }

        if (rotationDegrees == 0 && scale == 1f && source.config == Bitmap.Config.ARGB_8888) {
            return source
        }

        val matrix = Matrix().apply {
            if (rotationDegrees != 0) {
                postRotate(rotationDegrees.toFloat())
            }
            if (scale < 1f) {
                postScale(scale, scale)
            }
        }

        val transformed = Bitmap.createBitmap(
            source,
            0,
            0,
            source.width,
            source.height,
            matrix,
            true
        )
        if (transformed !== source) {
            source.recycle()
        }
        if (transformed.config == Bitmap.Config.ARGB_8888) {
            return transformed
        }
        val argb = transformed.copy(Bitmap.Config.ARGB_8888, false)
        transformed.recycle()
        return argb
    }

    companion object {
        /**
         * Scales static gallery/sample bitmaps to a sensible resolution for Mirage while
         * preserving aspect ratio (e.g., 1024px max side so small OCR text remains sharp).
         */
        fun downscaleIfNeeded(source: Bitmap, maxLongSide: Int = 1024): Bitmap {
            val longSide = max(source.width, source.height).coerceAtLeast(1)
            if (longSide <= maxLongSide && source.config == Bitmap.Config.ARGB_8888) {
                return source
            }
            val ratio = (maxLongSide.toFloat() / longSide.toFloat()).coerceAtMost(1f)
            val targetW = (source.width * ratio).roundToInt().coerceAtLeast(1)
            val targetH = (source.height * ratio).roundToInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(source, targetW, targetH, true)
            return if (scaled.config == Bitmap.Config.ARGB_8888) {
                scaled
            } else {
                scaled.copy(Bitmap.Config.ARGB_8888, false).also { scaled.recycle() }
            }
        }
    }
}
