package com.example.miragedemo.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.miragedemo.model.MirageInferenceResult
import com.example.miragedemo.model.MirageObject
import com.example.miragedemo.ui.theme.ObjectColorPalette
import com.example.miragedemo.ui.theme.ObjectColorStyle
import com.example.miragedemo.ui.util.CoordinateMapper
import com.example.miragedemo.ui.util.ViewportScaleMode
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Multi-color Jetpack Compose overlay canvas rendering:
 * 1. Distinctly colored object bounding boxes, corner brackets, and readable label pills
 *    (object name + optional semantic attributes + detection confidence %).
 * 2. Translucent polygon segmentation masks when `mask` is enabled in Mirage `fields`.
 * 3. Dashed yellow OCR text region boxes & decoded text labels when `text` section is active.
 * 4. Tap-to-select hit testing on object bounding boxes for scene-graph entity inspection.
 */
@Composable
fun DetectionOverlayCanvas(
    result: MirageInferenceResult?,
    isLiveCamera: Boolean,
    sensorToViewMatrix: FloatArray?,
    scaleMode: ViewportScaleMode,
    mirrorHorizontally: Boolean,
    showMasks: Boolean,
    showOcrBoxes: Boolean,
    selectedObjectInstance: Int?,
    onSelectObject: (MirageObject?) -> Unit,
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()

    val colorMap = remember(result?.objects) {
        ObjectColorPalette.assignColors(result?.objects.orEmpty())
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .pointerInput(result, isLiveCamera, sensorToViewMatrix, scaleMode, mirrorHorizontally) {
                detectTapGestures { tapOffset ->
                    val current = result ?: return@detectTapGestures
                    val projection = buildProjection(
                        result = current,
                        isLiveCamera = isLiveCamera,
                        sensorToViewMatrix = sensorToViewMatrix,
                        viewportWidth = size.width.toFloat(),
                        viewportHeight = size.height.toFloat(),
                        scaleMode = scaleMode,
                        mirrorHorizontally = mirrorHorizontally
                    )
                    // Prefer smallest bounding box containing the tap point (handles nested objects cleanly)
                    val hit = current.objects
                        .mapNotNull { obj ->
                            val box = obj.bbox ?: return@mapNotNull null
                            val rect = CoordinateMapper.mapBox(box, projection)
                            if (rect.inflate(12f).contains(tapOffset)) {
                                obj to (rect.width * rect.height)
                            } else {
                                null
                            }
                        }
                        .minByOrNull { it.second }
                        ?.first

                    if (hit != null && hit.instanceIndex == selectedObjectInstance) {
                        onSelectObject(null)
                    } else {
                        onSelectObject(hit)
                    }
                }
            }
    ) {
        val current = result ?: return@Canvas
        if (size.width <= 1f || size.height <= 1f) return@Canvas

        val projection = buildProjection(
            result = current,
            isLiveCamera = isLiveCamera,
            sensorToViewMatrix = sensorToViewMatrix,
            viewportWidth = size.width,
            viewportHeight = size.height,
            scaleMode = scaleMode,
            mirrorHorizontally = mirrorHorizontally
        )

        // 1. Draw polygon segmentation masks beneath bounding boxes
        if (showMasks) {
            for (obj in current.objects) {
                if (obj.polygonRings.isEmpty()) continue
                val style = colorMap[obj.instanceIndex] ?: ObjectColorPalette.palette.first()
                for (ring in obj.polygonRings) {
                    if (ring.size < 3) continue
                    val path = Path().apply {
                        val firstPt = CoordinateMapper.mapPoint(ring[0], projection)
                        moveTo(firstPt.x, firstPt.y)
                        for (i in 1 until ring.size) {
                            val pt = CoordinateMapper.mapPoint(ring[i], projection)
                            lineTo(pt.x, pt.y)
                        }
                        close()
                    }
                    drawPath(path = path, color = style.maskFillColor, style = Fill)
                    drawPath(
                        path = path,
                        color = style.strokeColor.copy(alpha = 0.75f),
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }
            }
        }

        // 2. Draw multi-color object bounding boxes & pill labels
        for (obj in current.objects) {
            val style = colorMap[obj.instanceIndex] ?: ObjectColorPalette.palette.first()
            val isSelected = obj.instanceIndex == selectedObjectInstance

            obj.bbox?.let { normBox ->
                val rect = CoordinateMapper.mapBox(normBox, projection)
                drawObjectBoundingBox(
                    rect = rect,
                    style = style,
                    isSelected = isSelected
                )
                drawObjectLabelPill(
                    obj = obj,
                    rect = rect,
                    style = style,
                    isSelected = isSelected,
                    textMeasurer = textMeasurer
                )
            }

            // Optional center point marker when `point` field is active
            obj.point?.let { normPt ->
                val pt = CoordinateMapper.mapPoint(normPt, projection)
                drawCircle(
                    color = Color.Black.copy(alpha = 0.6f),
                    radius = 6.dp.toPx(),
                    center = pt
                )
                drawCircle(
                    color = style.strokeColor,
                    radius = 4.dp.toPx(),
                    center = pt
                )
            }
        }

        // 3. Draw OCR text detection boxes & recognized strings
        if (showOcrBoxes) {
            val dashEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
            for (line in current.textLines) {
                val box = line.bbox ?: continue
                val rect = CoordinateMapper.mapBox(box, projection)

                drawRoundRect(
                    color = ObjectColorPalette.ocrTextHighlightColor,
                    topLeft = rect.topLeft,
                    size = rect.size,
                    cornerRadius = CornerRadius(6.dp.toPx()),
                    style = Stroke(width = 2.dp.toPx(), pathEffect = dashEffect)
                )

                val scoreSuffix = line.score?.let { " ${(it * 100f).roundToInt()}%" }.orEmpty()
                val ocrText = "“${line.text}”$scoreSuffix"
                drawPillTag(
                    label = ocrText,
                    anchorX = rect.left,
                    preferredTopY = rect.bottom + 4.dp.toPx(),
                    fallbackInsideY = rect.top + 4.dp.toPx(),
                    backgroundColor = ObjectColorPalette.ocrTextBackgroundColor,
                    borderColor = ObjectColorPalette.ocrTextHighlightColor,
                    textColor = ObjectColorPalette.ocrTextHighlightColor,
                    textMeasurer = textMeasurer
                )
            }
        }
    }
}

private fun buildProjection(
    result: MirageInferenceResult,
    isLiveCamera: Boolean,
    sensorToViewMatrix: FloatArray?,
    viewportWidth: Float,
    viewportHeight: Float,
    scaleMode: ViewportScaleMode,
    mirrorHorizontally: Boolean
): CoordinateMapper.OverlayProjection {
    return if (isLiveCamera) {
        CoordinateMapper.computeLiveCameraProjection(
            frameMetadata = result.frameCoordinates,
            sensorToViewValues = sensorToViewMatrix,
            sourceWidth = result.frameWidth,
            sourceHeight = result.frameHeight,
            viewportWidth = viewportWidth,
            viewportHeight = viewportHeight,
            mirrorHorizontally = mirrorHorizontally
        )
    } else {
        CoordinateMapper.OverlayProjection.ViewportFallback(
            CoordinateMapper.computeTransform(
                sourceWidth = result.frameWidth,
                sourceHeight = result.frameHeight,
                viewportWidth = viewportWidth,
                viewportHeight = viewportHeight,
                scaleMode = scaleMode,
                mirrorHorizontally = false
            )
        )
    }
}

private fun DrawScope.drawObjectBoundingBox(
    rect: Rect,
    style: ObjectColorStyle,
    isSelected: Boolean
) {
    val cornerRadiusPx = 10.dp.toPx()
    val strokePx = if (isSelected) 3.5.dp.toPx() else 2.2.dp.toPx()

    // Subtle dark outer halo for crisp legibility on bright camera backgrounds
    drawRoundRect(
        color = Color.Black.copy(alpha = 0.45f),
        topLeft = rect.topLeft,
        size = rect.size,
        cornerRadius = CornerRadius(cornerRadiusPx),
        style = Stroke(width = strokePx + 2.dp.toPx())
    )

    if (isSelected) {
        drawRoundRect(
            color = style.boxFillColor,
            topLeft = rect.topLeft,
            size = rect.size,
            cornerRadius = CornerRadius(cornerRadiusPx),
            style = Fill
        )
    }

    drawRoundRect(
        color = style.strokeColor,
        topLeft = rect.topLeft,
        size = rect.size,
        cornerRadius = CornerRadius(cornerRadiusPx),
        style = Stroke(width = strokePx)
    )

    // Corner accent ticks
    val bracketLen = min(min(rect.width, rect.height) * 0.22f, 18.dp.toPx())
    if (bracketLen >= 6.dp.toPx()) {
        val accentWidth = strokePx + 1.4.dp.toPx()
        // Top-left
        drawLine(style.strokeColor, Offset(rect.left, rect.top + bracketLen), rect.topLeft, accentWidth, StrokeCap.Round)
        drawLine(style.strokeColor, rect.topLeft, Offset(rect.left + bracketLen, rect.top), accentWidth, StrokeCap.Round)
        // Top-right
        drawLine(style.strokeColor, Offset(rect.right - bracketLen, rect.top), rect.topRight, accentWidth, StrokeCap.Round)
        drawLine(style.strokeColor, rect.topRight, Offset(rect.right, rect.top + bracketLen), accentWidth, StrokeCap.Round)
        // Bottom-left
        drawLine(style.strokeColor, Offset(rect.left, rect.bottom - bracketLen), rect.bottomLeft, accentWidth, StrokeCap.Round)
        drawLine(style.strokeColor, rect.bottomLeft, Offset(rect.left + bracketLen, rect.bottom), accentWidth, StrokeCap.Round)
        // Bottom-right
        drawLine(style.strokeColor, Offset(rect.right - bracketLen, rect.bottom), rect.bottomRight, accentWidth, StrokeCap.Round)
        drawLine(style.strokeColor, rect.bottomRight, Offset(rect.right, rect.bottom - bracketLen), accentWidth, StrokeCap.Round)
    }
}

private fun DrawScope.drawObjectLabelPill(
    obj: MirageObject,
    rect: Rect,
    style: ObjectColorStyle,
    isSelected: Boolean,
    textMeasurer: TextMeasurer
) {
    val attrPart = obj.attributeSummary.takeIf { it.isNotEmpty() }?.let { " · $it" }.orEmpty()
    val scorePart = obj.score?.let {
        String.format(Locale.US, " %d%%", (it * 100f).roundToInt())
    }.orEmpty()
    val fullLabel = "${obj.name}$attrPart$scorePart"

    val pillHeightApprox = 26.dp.toPx()
    drawPillTag(
        label = fullLabel,
        anchorX = rect.left,
        preferredTopY = rect.top - pillHeightApprox - 4.dp.toPx(),
        fallbackInsideY = rect.top + 4.dp.toPx(),
        backgroundColor = style.pillBackgroundColor,
        borderColor = if (isSelected) Color.White else Color.Black.copy(alpha = 0.25f),
        textColor = style.labelTextColor,
        textMeasurer = textMeasurer
    )
}

private fun DrawScope.drawPillTag(
    label: String,
    anchorX: Float,
    preferredTopY: Float,
    fallbackInsideY: Float,
    backgroundColor: Color,
    borderColor: Color,
    textColor: Color,
    textMeasurer: TextMeasurer
) {
    val marginPx = 6.dp.toPx()
    val padH = 8.dp.toPx()
    val padV = 4.dp.toPx()
    val maxTextWidth = (size.width - marginPx * 2 - padH * 2).roundToInt().coerceAtLeast(48)

    val layoutResult = textMeasurer.measure(
        text = label,
        style = TextStyle(
            color = textColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        ),
        maxLines = 1,
        softWrap = false,
        constraints = Constraints(maxWidth = maxTextWidth)
    )

    val pillW = layoutResult.size.width + padH * 2
    val pillH = layoutResult.size.height + padV * 2

    val clampedX = anchorX.coerceIn(marginPx, max(marginPx, size.width - pillW - marginPx))
    val chosenY = if (preferredTopY >= marginPx && preferredTopY + pillH <= size.height - marginPx) {
        preferredTopY
    } else {
        fallbackInsideY.coerceIn(marginPx, max(marginPx, size.height - pillH - marginPx))
    }

    val topLeft = Offset(clampedX, chosenY)
    val pillSize = Size(pillW, pillH)

    drawRoundRect(
        color = backgroundColor,
        topLeft = topLeft,
        size = pillSize,
        cornerRadius = CornerRadius(8.dp.toPx()),
        style = Fill
    )
    drawRoundRect(
        color = borderColor,
        topLeft = topLeft,
        size = pillSize,
        cornerRadius = CornerRadius(8.dp.toPx()),
        style = Stroke(width = 1.dp.toPx())
    )
    drawText(
        textLayoutResult = layoutResult,
        topLeft = Offset(clampedX + padH, chosenY + padV)
    )
}
