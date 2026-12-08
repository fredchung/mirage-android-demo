package com.example.miragedemo.camera

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Non-blocking CameraX [ImageAnalysis.Analyzer] that converts the latest camera frame
 * into an upright, adaptively scaled [Bitmap] (`ARGB_8888`), immediately releases the
 * [ImageProxy] buffer back to CameraX, and hands the frame to the inference callback.
 *
 * Intermediate frames arriving while an inference pass is active are dropped without
 * blocking the camera pipeline.
 */
class MirageFrameAnalyzer(
    private val isPausedProvider: () -> Boolean,
    private val maxLongSideProvider: () -> Int,
    private val onUprightFrameReady: (uprightBitmap: Bitmap, finishCallback: () -> Unit) -> Unit
) : ImageAnalysis.Analyzer {

    private val isInferenceInFlight = AtomicBoolean(false)

    override fun analyze(image: ImageProxy) {
        if (isPausedProvider() || !isInferenceInFlight.compareAndSet(false, true)) {
            image.close()
            return
        }

        val uprightBitmap: Bitmap? = try {
            val rawBitmap = image.toBitmap()
            val rotationDegrees = image.imageInfo.rotationDegrees
            val targetMaxSide = maxLongSideProvider().coerceIn(320, 1280)
            transformToUprightScaledBitmap(rawBitmap, rotationDegrees, targetMaxSide)
        } catch (_: Throwable) {
            null
        } finally {
            // Release CameraX hardware buffer BEFORE running Mirage inference
            image.close()
        }

        if (uprightBitmap == null) {
            isInferenceInFlight.set(false)
            return
        }

        onUprightFrameReady(uprightBitmap) {
            isInferenceInFlight.set(false)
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
