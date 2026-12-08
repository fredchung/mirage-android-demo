package com.example.miragedemo.ui.util

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.example.miragedemo.model.NormalizedBox
import com.example.miragedemo.model.NormalizedPoint
import kotlin.math.max
import kotlin.math.min

enum class ViewportScaleMode {
    /** Matches CameraX PreviewView.ScaleType.FILL_CENTER (center-crop). */
    FILL_CENTER,

    /** Matches Compose ContentScale.Fit (letterboxed static/frozen image). */
    FIT_CENTER
}

/**
 * Projects Mirage's [0..1000] normalized image coordinates onto a screen viewport,
 * accounting for aspect-ratio scaling (`FILL_CENTER` or `FIT_CENTER`) and front-camera
 * horizontal mirroring.
 */
object CoordinateMapper {

    private const val MIRAGE_SCALE = 1000f

    data class ViewportTransform(
        val scaledImageWidth: Float,
        val scaledImageHeight: Float,
        val offsetX: Float,
        val offsetY: Float,
        val mirrorHorizontally: Boolean
    )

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
