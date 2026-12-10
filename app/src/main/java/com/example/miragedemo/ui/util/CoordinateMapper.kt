package com.example.miragedemo.ui.util

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.example.miragedemo.model.FrameCoordinateMetadata
import com.example.miragedemo.model.NormalizedBox
import com.example.miragedemo.model.NormalizedPoint
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class ViewportScaleMode {
    /** Matches CameraX PreviewView.ScaleType.FILL_CENTER (center-crop). */
    FILL_CENTER,

    /** Matches Compose ContentScale.Fit (letterboxed static/frozen image). */
    FIT_CENTER
}

/**
 * Projects Mirage's `[0..1000]` normalized image coordinates onto a screen viewport,
 * accounting for:
 * 1. Exact CameraX `sensorToBufferTransform` + `PreviewView.sensorToViewTransform` affine
 *    projection (handles all sensor orientations, 0°/90°/180°/270° rotations, `cropRect`,
 *    and front-camera mirroring without Android `Matrix` dependencies in unit tests).
 * 2. Fallback aspect-ratio scaling (`FILL_CENTER` or `FIT_CENTER`) for static/frozen images
 *    and x86_64 fallback simulation.
 */
object CoordinateMapper {

    private const val MIRAGE_SCALE = 1000f
    private const val SINGULAR_EPSILON = 1e-8f

    data class ViewportTransform(
        val scaledImageWidth: Float,
        val scaledImageHeight: Float,
        val offsetX: Float,
        val offsetY: Float,
        val mirrorHorizontally: Boolean
    )

    sealed interface OverlayProjection {
        data class Affine(val matrix: FloatArray) : OverlayProjection {
            override fun equals(other: Any?): Boolean {
                if (this === other) return true
                if (javaClass != other?.javaClass) return false
                other as Affine
                return matrix.contentEquals(other.matrix)
            }

            override fun hashCode(): Int = matrix.contentHashCode()
        }

        data class ViewportFallback(val transform: ViewportTransform) : OverlayProjection
    }

    fun computeTransform(
        sourceWidth: Int,
        sourceHeight: Int,
        viewportWidth: Float,
        viewportHeight: Float,
        scaleMode: ViewportScaleMode,
        mirrorHorizontally: Boolean = false
    ): ViewportTransform {
        if (sourceWidth <= 0 || sourceHeight <= 0 || viewportWidth <= 0f || viewportHeight <= 0f) {
            return ViewportTransform(
                scaledImageWidth = viewportWidth.coerceAtLeast(1f),
                scaledImageHeight = viewportHeight.coerceAtLeast(1f),
                offsetX = 0f,
                offsetY = 0f,
                mirrorHorizontally = mirrorHorizontally
            )
        }

        val scaleX = viewportWidth / sourceWidth.toFloat()
        val scaleY = viewportHeight / sourceHeight.toFloat()
        val scale = when (scaleMode) {
            ViewportScaleMode.FILL_CENTER -> max(scaleX, scaleY)
            ViewportScaleMode.FIT_CENTER -> min(scaleX, scaleY)
        }

        val scaledW = sourceWidth * scale
        val scaledH = sourceHeight * scale
        val offsetX = (viewportWidth - scaledW) / 2f
        val offsetY = (viewportHeight - scaledH) / 2f

        return ViewportTransform(
            scaledImageWidth = scaledW,
            scaledImageHeight = scaledH,
            offsetX = offsetX,
            offsetY = offsetY,
            mirrorHorizontally = mirrorHorizontally
        )
    }

    /**
     * Builds a 3x3 row-major matrix mapping Mirage's `[0..1000] x [0..1000]` upright cropped
     * image coordinates back into raw `ImageProxy` buffer pixel coordinates before `rotationDegrees`
     * clockwise rotation and `(cropLeft, cropTop, cropWidth, cropHeight)` cropping.
     */
    fun buildUprightNormalizedToBufferMatrix(
        cropLeft: Int,
        cropTop: Int,
        cropWidth: Int,
        cropHeight: Int,
        rotationDegrees: Int
    ): FloatArray {
        val cL = cropLeft.toFloat()
        val cT = cropTop.toFloat()
        val sx = cropWidth.coerceAtLeast(1).toFloat() / MIRAGE_SCALE
        val sy = cropHeight.coerceAtLeast(1).toFloat() / MIRAGE_SCALE
        val cW = cropWidth.coerceAtLeast(1).toFloat()
        val cH = cropHeight.coerceAtLeast(1).toFloat()

        return when (((rotationDegrees % 360) + 360) % 360) {
            90 -> floatArrayOf(
                0f, sx, cL,
                -sy, 0f, cT + cH,
                0f, 0f, 1f
            )
            180 -> floatArrayOf(
                -sx, 0f, cL + cW,
                0f, -sy, cT + cH,
                0f, 0f, 1f
            )
            270 -> floatArrayOf(
                0f, -sx, cL + cW,
                sy, 0f, cT,
                0f, 0f, 1f
            )
            else -> floatArrayOf(
                sx, 0f, cL,
                0f, sy, cT,
                0f, 0f, 1f
            )
        }
    }

    /**
     * Computes the exact live camera projection from Mirage's `[0..1000]` upright coordinate space
     * to `PreviewView` viewport coordinates using CameraX's `sensorToBufferTransform` and
     * `PreviewView.sensorToViewTransform`:
     *
     * `normToView = sensorToView * inv(sensorToBuffer) * uprightNormalizedToBuffer`
     *
     * Falls back cleanly to [OverlayProjection.ViewportFallback] if any matrix is unavailable,
     * singular, or maps outside plausible bounds. Note that `PreviewView.sensorToViewTransform`
     * already includes front-camera mirroring, so no double-mirroring is applied in [Affine].
     */
    fun computeLiveCameraProjection(
        frameMetadata: FrameCoordinateMetadata?,
        sensorToViewValues: FloatArray?,
        sourceWidth: Int,
        sourceHeight: Int,
        viewportWidth: Float,
        viewportHeight: Float,
        mirrorHorizontally: Boolean
    ): OverlayProjection {
        val sensorToBuffer = frameMetadata?.sensorToBufferValues
        if (frameMetadata != null &&
            sensorToBuffer != null &&
            sensorToBuffer.size == 9 &&
            sensorToViewValues != null &&
            sensorToViewValues.size == 9 &&
            viewportWidth > 0f &&
            viewportHeight > 0f
        ) {
            val bufferToSensor = invertMatrix3x3(sensorToBuffer)
            val viewToSensor = invertMatrix3x3(sensorToViewValues)
            if (bufferToSensor != null && viewToSensor != null) {
                val uprightToBuffer = buildUprightNormalizedToBufferMatrix(
                    cropLeft = frameMetadata.cropLeft,
                    cropTop = frameMetadata.cropTop,
                    cropWidth = frameMetadata.cropWidth,
                    cropHeight = frameMetadata.cropHeight,
                    rotationDegrees = frameMetadata.rotationDegrees
                )
                val bufferToView = multiplyMatrix3x3(sensorToViewValues, bufferToSensor)
                val normToView = multiplyMatrix3x3(bufferToView, uprightToBuffer)

                if (isPlausibleProjection(normToView, viewportWidth, viewportHeight)) {
                    return OverlayProjection.Affine(normToView)
                }
            }
        }

        return OverlayProjection.ViewportFallback(
            computeTransform(
                sourceWidth = sourceWidth,
                sourceHeight = sourceHeight,
                viewportWidth = viewportWidth,
                viewportHeight = viewportHeight,
                scaleMode = ViewportScaleMode.FILL_CENTER,
                mirrorHorizontally = mirrorHorizontally
            )
        )
    }

    private fun isPlausibleProjection(
        matrix: FloatArray,
        viewportWidth: Float,
        viewportHeight: Float
    ): Boolean {
        val c0 = mapPointMatrix3x3(0f, 0f, matrix) ?: return false
        val c1 = mapPointMatrix3x3(MIRAGE_SCALE, 0f, matrix) ?: return false
        val c2 = mapPointMatrix3x3(MIRAGE_SCALE, MIRAGE_SCALE, matrix) ?: return false
        val c3 = mapPointMatrix3x3(0f, MIRAGE_SCALE, matrix) ?: return false

        val minX = min(min(c0.x, c1.x), min(c2.x, c3.x))
        val maxX = max(max(c0.x, c1.x), max(c2.x, c3.x))
        val minY = min(min(c0.y, c1.y), min(c2.y, c3.y))
        val maxY = max(max(c0.y, c1.y), max(c2.y, c3.y))

        val projectedW = maxX - minX
        val projectedH = maxY - minY

        return projectedW in (viewportWidth * 0.1f)..(viewportWidth * 4f) &&
            projectedH in (viewportHeight * 0.1f)..(viewportHeight * 4f)
    }

    fun invertMatrix3x3(m: FloatArray): FloatArray? {
        if (m.size != 9) return null
        for (v in m) {
            if (!v.isFinite()) return null
        }

        val a = m[0]; val b = m[1]; val c = m[2]
        val d = m[3]; val e = m[4]; val f = m[5]
        val g = m[6]; val h = m[7]; val i = m[8]

        val c00 = e * i - f * h
        val c01 = -(d * i - f * g)
        val c02 = d * h - e * g
        val c10 = -(b * i - c * h)
        val c11 = a * i - c * g
        val c12 = -(a * h - b * g)
        val c20 = b * f - c * e
        val c21 = -(a * f - c * d)
        val c22 = a * e - b * d

        val det = a * c00 + b * c01 + c * c02
        if (!det.isFinite() || abs(det) < SINGULAR_EPSILON) return null

        val invDet = 1f / det
        val inv = floatArrayOf(
            c00 * invDet, c10 * invDet, c20 * invDet,
            c01 * invDet, c11 * invDet, c21 * invDet,
            c02 * invDet, c12 * invDet, c22 * invDet
        )
        for (v in inv) {
            if (!v.isFinite()) return null
        }
        return inv
    }

    fun multiplyMatrix3x3(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(9)
        for (row in 0 until 3) {
            val r = row * 3
            val a0 = a[r]
            val a1 = a[r + 1]
            val a2 = a[r + 2]
            for (col in 0 until 3) {
                out[r + col] = a0 * b[col] + a1 * b[3 + col] + a2 * b[6 + col]
            }
        }
        return out
    }

    fun mapPointMatrix3x3(x: Float, y: Float, m: FloatArray): Offset? {
        if (m.size != 9) return null
        val w = m[6] * x + m[7] * y + m[8]
        if (!w.isFinite() || abs(w) < SINGULAR_EPSILON) return null
        val px = (m[0] * x + m[1] * y + m[2]) / w
        val py = (m[3] * x + m[4] * y + m[5]) / w
        if (!px.isFinite() || !py.isFinite()) return null
        return Offset(px, py)
    }

    fun mapBox(box: NormalizedBox, projection: OverlayProjection): Rect {
        return when (projection) {
            is OverlayProjection.ViewportFallback -> mapBox(box, projection.transform)
            is OverlayProjection.Affine -> {
                val x1 = box.x1.coerceIn(0f, MIRAGE_SCALE)
                val y1 = box.y1.coerceIn(0f, MIRAGE_SCALE)
                val x2 = box.x2.coerceIn(0f, MIRAGE_SCALE)
                val y2 = box.y2.coerceIn(0f, MIRAGE_SCALE)

                val p1 = mapPointMatrix3x3(x1, y1, projection.matrix) ?: Offset.Zero
                val p2 = mapPointMatrix3x3(x2, y1, projection.matrix) ?: p1
                val p3 = mapPointMatrix3x3(x2, y2, projection.matrix) ?: p1
                val p4 = mapPointMatrix3x3(x1, y2, projection.matrix) ?: p1

                Rect(
                    left = min(min(p1.x, p2.x), min(p3.x, p4.x)),
                    top = min(min(p1.y, p2.y), min(p3.y, p4.y)),
                    right = max(max(p1.x, p2.x), max(p3.x, p4.x)),
                    bottom = max(max(p1.y, p2.y), max(p3.y, p4.y))
                )
            }
        }
    }

    fun mapPoint(point: NormalizedPoint, projection: OverlayProjection): Offset {
        return when (projection) {
            is OverlayProjection.ViewportFallback -> mapPoint(point, projection.transform)
            is OverlayProjection.Affine -> {
                val nx = point.x.coerceIn(0f, MIRAGE_SCALE)
                val ny = point.y.coerceIn(0f, MIRAGE_SCALE)
                mapPointMatrix3x3(nx, ny, projection.matrix) ?: Offset.Zero
            }
        }
    }

    fun mapBox(box: NormalizedBox, transform: ViewportTransform): Rect {
        val normLeft = if (transform.mirrorHorizontally) {
            (MIRAGE_SCALE - box.x2).coerceIn(0f, MIRAGE_SCALE)
        } else {
            box.x1.coerceIn(0f, MIRAGE_SCALE)
        }
        val normRight = if (transform.mirrorHorizontally) {
            (MIRAGE_SCALE - box.x1).coerceIn(0f, MIRAGE_SCALE)
        } else {
            box.x2.coerceIn(0f, MIRAGE_SCALE)
        }
        val normTop = box.y1.coerceIn(0f, MIRAGE_SCALE)
        val normBottom = box.y2.coerceIn(0f, MIRAGE_SCALE)

        val left = transform.offsetX + (normLeft / MIRAGE_SCALE) * transform.scaledImageWidth
        val top = transform.offsetY + (normTop / MIRAGE_SCALE) * transform.scaledImageHeight
        val right = transform.offsetX + (normRight / MIRAGE_SCALE) * transform.scaledImageWidth
        val bottom = transform.offsetY + (normBottom / MIRAGE_SCALE) * transform.scaledImageHeight

        return Rect(
            left = min(left, right),
            top = min(top, bottom),
            right = max(left, right),
            bottom = max(top, bottom)
        )
    }

    fun mapPoint(point: NormalizedPoint, transform: ViewportTransform): Offset {
        val normX = if (transform.mirrorHorizontally) {
            (MIRAGE_SCALE - point.x).coerceIn(0f, MIRAGE_SCALE)
        } else {
            point.x.coerceIn(0f, MIRAGE_SCALE)
        }
        val normY = point.y.coerceIn(0f, MIRAGE_SCALE)

        return Offset(
            x = transform.offsetX + (normX / MIRAGE_SCALE) * transform.scaledImageWidth,
            y = transform.offsetY + (normY / MIRAGE_SCALE) * transform.scaledImageHeight
        )
    }
}
