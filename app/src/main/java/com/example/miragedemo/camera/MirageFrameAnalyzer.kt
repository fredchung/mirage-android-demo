package com.example.miragedemo.camera

import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.example.miragedemo.model.FrameCoordinateMetadata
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
 * Non-blocking CameraX [ImageAnalysis.Analyzer] that:
 * 1. Throttles frame sampling according to [samplingIntervalMsProvider] and stops immediately when
 *    [isPausedProvider] is true (e.g., frozen, backgrounded, or screen off).
 * 2. Respects CameraX `ViewPort` `image.cropRect` and `imageInfo.rotationDegrees` to extract
 *    an upright WYSIWYG cropped [Bitmap] (`ARGB_8888`) matching what the user sees in `PreviewView`.
 * 3. Captures `sensorToBufferTransformMatrix`, `cropRect`, `rotationDegrees`, and generation ID
 *    into [FrameCoordinateMetadata] so overlay boxes map accurately through `PreviewView.sensorToViewTransform`.
 * 4. Releases the [ImageProxy] buffer back to CameraX in `finally` before running inference.
 */
class MirageFrameAnalyzer(
    private val isPausedProvider: () -> Boolean,
    private val samplingIntervalMsProvider: () -> Long,
    private val maxLongSideProvider: () -> Int,
    private val displayRotationProvider: () -> Int,
    private val isFrontCameraProvider: () -> Boolean,
    private val captureGenerationProvider: () -> Long,
    private val onUprightFrameReady: (
        uprightBitmap: Bitmap,
        metadata: FrameCoordinateMetadata,
        captureGeneration: Long,
        finishCallback: () -> Unit
    ) -> Unit,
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

        var uprightBitmap: Bitmap? = null
        var metadata: FrameCoordinateMetadata? = null
        val generation = captureGenerationProvider()

        try {
            if (!isPausedProvider() && generation == captureGenerationProvider()) {
                val imgW = image.width.coerceAtLeast(1)
                val imgH = image.height.coerceAtLeast(1)
                val rawCrop = image.cropRect
                val cropL = rawCrop.left.coerceIn(0, imgW - 1)
                val cropT = rawCrop.top.coerceIn(0, imgH - 1)
                val cropR = rawCrop.right.coerceIn(cropL + 1, imgW)
                val cropB = rawCrop.bottom.coerceIn(cropT + 1, imgH)
                val cropW = (cropR - cropL).coerceAtLeast(1)
                val cropH = (cropB - cropT).coerceAtLeast(1)

                val rotationDegrees = ((image.imageInfo.rotationDegrees % 360) + 360) % 360
                val displayRotation = displayRotationProvider()
                val isFront = isFrontCameraProvider()
                val sensorToBufferValues = FloatArray(9).also {
                    image.imageInfo.sensorToBufferTransformMatrix.getValues(it)
                }

                val rawBitmap = image.toBitmap()
                val targetMaxSide = maxLongSideProvider().coerceIn(320, 1280)
                uprightBitmap = transformToUprightCroppedBitmap(
                    source = rawBitmap,
                    cropLeft = cropL,
                    cropTop = cropT,
                    cropWidth = cropW,
                    cropHeight = cropH,
                    rotationDegrees = rotationDegrees,
                    maxLongSide = targetMaxSide
                )
                metadata = FrameCoordinateMetadata(
                    cropLeft = cropL,
                    cropTop = cropT,
                    cropWidth = cropW,
                    cropHeight = cropH,
                    rotationDegrees = rotationDegrees,
                    displayRotation = displayRotation,
                    sensorToBufferValues = sensorToBufferValues,
                    isFrontCamera = isFront
                )
            }
        } catch (_: Throwable) {
            uprightBitmap?.takeIf { !it.isRecycled }?.recycle()
            uprightBitmap = null
            metadata = null
        } finally {
            // Release CameraX hardware buffer BEFORE running Mirage inference
            image.close()
        }

        val readyBitmap = uprightBitmap
        val readyMetadata = metadata
        if (readyBitmap == null || readyMetadata == null || generation != captureGenerationProvider()) {
            readyBitmap?.takeIf { !it.isRecycled }?.recycle()
            gate.release(recordSampleTimestamp = false)
            return
        }

        onUprightFrameReady(readyBitmap, readyMetadata, generation) {
            gate.release(recordSampleTimestamp = true)
        }
    }

    private fun transformToUprightCroppedBitmap(
        source: Bitmap,
        cropLeft: Int,
        cropTop: Int,
        cropWidth: Int,
        cropHeight: Int,
        rotationDegrees: Int,
        maxLongSide: Int
    ): Bitmap {
        val safeL = cropLeft.coerceIn(0, (source.width - 1).coerceAtLeast(0))
        val safeT = cropTop.coerceIn(0, (source.height - 1).coerceAtLeast(0))
        val safeW = cropWidth.coerceIn(1, (source.width - safeL).coerceAtLeast(1))
        val safeH = cropHeight.coerceIn(1, (source.height - safeT).coerceAtLeast(1))

        val rotatedWidth = if (rotationDegrees % 180 != 0) safeH else safeW
        val rotatedHeight = if (rotationDegrees % 180 != 0) safeW else safeH
        val currentLongSide = max(rotatedWidth, rotatedHeight).coerceAtLeast(1)
        val scale = if (currentLongSide > maxLongSide) {
            maxLongSide.toFloat() / currentLongSide.toFloat()
        } else {
            1f
        }

        val isFullUnrotated = safeL == 0 &&
            safeT == 0 &&
            safeW == source.width &&
            safeH == source.height &&
            rotationDegrees == 0 &&
            scale == 1f

        if (isFullUnrotated && source.config == Bitmap.Config.ARGB_8888) {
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
            safeL,
            safeT,
            safeW,
            safeH,
            matrix,
            true
        )
        if (transformed !== source && !source.isRecycled) {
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
