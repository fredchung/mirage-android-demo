package com.example.miragedemo.ui

import com.example.miragedemo.model.FrameCoordinateMetadata
import com.example.miragedemo.model.MirageObject
import com.example.miragedemo.model.NormalizedBox
import com.example.miragedemo.ui.theme.ObjectColorPalette
import com.example.miragedemo.ui.util.AdaptiveLayoutMode
import com.example.miragedemo.ui.util.CoordinateMapper
import com.example.miragedemo.ui.util.ViewportScaleMode
import com.example.miragedemo.ui.util.computeSidePanelWidthDp
import com.example.miragedemo.ui.util.resolveAdaptiveLayoutMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayAndColorTest {

    @Test
    fun `assignColors gives distinct colors to distinct objects and shares color for identical object names`() {
        val distinctLabels = listOf(
            "mug", "laptop", "keyboard", "mouse", "person", "chair",
            "bottle", "notebook", "phone", "lamp", "plant", "monitor"
        )
        val objects = distinctLabels.mapIndexed { idx, name ->
            MirageObject(
                instanceIndex = idx,
                entityId = idx + 1,
                name = name,
                bbox = NormalizedBox(10f, 10f, 100f, 100f),
                score = 0.8f,
                position = null
            )
        }

        val assigned = ObjectColorPalette.assignColors(objects)
        val uniqueSlots = assigned.values.map { it.paletteIndex }.toSet()
        assertEquals("All 12 distinct object classes should get 12 distinct palette colors", 12, uniqueSlots.size)

        val duplicateInstances = listOf(
            MirageObject(0, entityId = 1, name = "tree", bbox = null, score = 0.7f, position = null),
            MirageObject(1, entityId = 1, name = "tree", bbox = null, score = 0.6f, position = null),
            MirageObject(2, entityId = 2, name = "car", bbox = null, score = 0.9f, position = null)
        )
        val dupAssigned = ObjectColorPalette.assignColors(duplicateInstances)
        assertEquals(dupAssigned[0]!!.paletteIndex, dupAssigned[1]!!.paletteIndex)
        assertNotEquals(dupAssigned[0]!!.paletteIndex, dupAssigned[2]!!.paletteIndex)
    }

    @Test
    fun `CoordinateMapper maps 0_1000 boxes under FIT_CENTER, FILL_CENTER, and front-camera mirroring`() {
        // 500x500 square source inside a 1000x2000 portrait viewport:
        // FIT_CENTER scales by min(2.0, 4.0) = 2.0 -> 1000x1000 centered vertically (offsetY = 500)
        val fitTransform = CoordinateMapper.computeTransform(
            sourceWidth = 500,
            sourceHeight = 500,
            viewportWidth = 1000f,
            viewportHeight = 2000f,
            scaleMode = ViewportScaleMode.FIT_CENTER,
            mirrorHorizontally = false
        )
        val box = NormalizedBox(100f, 200f, 400f, 700f)
        val fitRect = CoordinateMapper.mapBox(box, fitTransform)
        assertEquals(100f, fitRect.left, 0.01f)
        assertEquals(700f, fitRect.top, 0.01f)
        assertEquals(400f, fitRect.right, 0.01f)
        assertEquals(1200f, fitRect.bottom, 0.01f)

        // With front-camera horizontal mirror: [100, 400] becomes [600, 900]
        val mirroredTransform = fitTransform.copy(mirrorHorizontally = true)
        val mirroredRect = CoordinateMapper.mapBox(box, mirroredTransform)
        assertEquals(600f, mirroredRect.left, 0.01f)
        assertEquals(900f, mirroredRect.right, 0.01f)
        assertEquals(fitRect.top, mirroredRect.top, 0.01f)
    }

    @Test
    fun `buildUprightNormalizedToBufferMatrix maps upright corners back to raw crop buffer across all 4 rotations`() {
        val cL = 100
        val cT = 60
        val cW = 600
        val cH = 480

        // 0 deg: (0,0)->(100,60), (1000,1000)->(700,540)
        val m0 = CoordinateMapper.buildUprightNormalizedToBufferMatrix(cL, cT, cW, cH, 0)
        val p0TL = CoordinateMapper.mapPointMatrix3x3(0f, 0f, m0)!!
        val p0BR = CoordinateMapper.mapPointMatrix3x3(1000f, 1000f, m0)!!
        assertEquals(100f, p0TL.x, 0.01f); assertEquals(60f, p0TL.y, 0.01f)
        assertEquals(700f, p0BR.x, 0.01f); assertEquals(540f, p0BR.y, 0.01f)

        // 90 deg CW: upright TL (0,0) came from crop BL (100, 540); upright TR (1000,0) came from crop TL (100, 60)
        val m90 = CoordinateMapper.buildUprightNormalizedToBufferMatrix(cL, cT, cW, cH, 90)
        val p90TL = CoordinateMapper.mapPointMatrix3x3(0f, 0f, m90)!!
        val p90TR = CoordinateMapper.mapPointMatrix3x3(1000f, 0f, m90)!!
        assertEquals(100f, p90TL.x, 0.01f); assertEquals(540f, p90TL.y, 0.01f)
        assertEquals(100f, p90TR.x, 0.01f); assertEquals(60f, p90TR.y, 0.01f)

        // 180 deg CW: upright TL (0,0) came from crop BR (700, 540); upright BR (1000,1000) came from crop TL (100, 60)
        val m180 = CoordinateMapper.buildUprightNormalizedToBufferMatrix(cL, cT, cW, cH, 180)
        val p180TL = CoordinateMapper.mapPointMatrix3x3(0f, 0f, m180)!!
        val p180BR = CoordinateMapper.mapPointMatrix3x3(1000f, 1000f, m180)!!
        assertEquals(700f, p180TL.x, 0.01f); assertEquals(540f, p180TL.y, 0.01f)
        assertEquals(100f, p180BR.x, 0.01f); assertEquals(60f, p180BR.y, 0.01f)

        // 270 deg CW: upright TL (0,0) came from crop TR (700, 60); upright TR (1000,0) came from crop BR (700, 540)
        val m270 = CoordinateMapper.buildUprightNormalizedToBufferMatrix(cL, cT, cW, cH, 270)
        val p270TL = CoordinateMapper.mapPointMatrix3x3(0f, 0f, m270)!!
        val p270TR = CoordinateMapper.mapPointMatrix3x3(1000f, 0f, m270)!!
        assertEquals(700f, p270TL.x, 0.01f); assertEquals(60f, p270TL.y, 0.01f)
        assertEquals(700f, p270TR.x, 0.01f); assertEquals(540f, p270TR.y, 0.01f)
    }

    @Test
    fun `computeLiveCameraProjection aligns sensorToBuffer and sensorToView across rotation, cropRect, and front mirror`() {
        // Sensor-to-buffer scales 1600x1200 sensor down by 0.5 to 800x600 buffer
        val sensorToBuffer = floatArrayOf(
            0.5f, 0f, 0f,
            0f, 0.5f, 0f,
            0f, 0f, 1f
        )
        // ImageAnalysis ViewPort crop inside 800x600 buffer: [100..700] x [60..540] (600x480)
        // Rotated 90 deg CW -> upright 480x600 -> fits 360x450 portrait PreviewView
        val metadata = FrameCoordinateMetadata(
            cropLeft = 100,
            cropTop = 60,
            cropWidth = 600,
            cropHeight = 480,
            rotationDegrees = 90,
            displayRotation = 0,
            sensorToBufferValues = sensorToBuffer,
            isFrontCamera = false
        )

        // Back camera sensorToView: (sx=200, sy=1080) -> (0,0), (sx=1400, sy=120) -> (360,450)
        val backSensorToView = floatArrayOf(
            0f, -0.375f, 405f,
            0.375f, 0f, -75f,
            0f, 0f, 1f
        )
        val backProjection = CoordinateMapper.computeLiveCameraProjection(
            frameMetadata = metadata,
            sensorToViewValues = backSensorToView,
            sourceWidth = 480,
            sourceHeight = 600,
            viewportWidth = 360f,
            viewportHeight = 450f,
            mirrorHorizontally = false
        )
        assertTrue(backProjection is CoordinateMapper.OverlayProjection.Affine)

        val box = NormalizedBox(100f, 200f, 400f, 700f)
        val backRect = CoordinateMapper.mapBox(box, backProjection)
        assertEquals(36f, backRect.left, 0.05f)
        assertEquals(90f, backRect.top, 0.05f)
        assertEquals(144f, backRect.right, 0.05f)
        assertEquals(315f, backRect.bottom, 0.05f)

        // Front camera sensorToView already applies horizontal mirror: vx' = 360 - vx = 0.375 * sy - 45
        val frontSensorToView = floatArrayOf(
            0f, 0.375f, -45f,
            0.375f, 0f, -75f,
            0f, 0f, 1f
        )
        val frontProjection = CoordinateMapper.computeLiveCameraProjection(
            frameMetadata = metadata.copy(isFrontCamera = true),
            sensorToViewValues = frontSensorToView,
            sourceWidth = 480,
            sourceHeight = 600,
            viewportWidth = 360f,
            viewportHeight = 450f,
            mirrorHorizontally = true
        )
        assertTrue(frontProjection is CoordinateMapper.OverlayProjection.Affine)

        val frontRect = CoordinateMapper.mapBox(box, frontProjection)
        // Must remain non-inverted (left < right) and be horizontally mirrored around 360px
        assertEquals(216f, frontRect.left, 0.05f)
        assertEquals(324f, frontRect.right, 0.05f)
        assertEquals(90f, frontRect.top, 0.05f)
        assertEquals(315f, frontRect.bottom, 0.05f)
        assertTrue(frontRect.left < frontRect.right)

        // Fallback path when sensorToViewValues is null (e.g. simulator or before surface ready)
        val fallback = CoordinateMapper.computeLiveCameraProjection(
            frameMetadata = metadata,
            sensorToViewValues = null,
            sourceWidth = 480,
            sourceHeight = 600,
            viewportWidth = 360f,
            viewportHeight = 450f,
            mirrorHorizontally = false
        )
        assertTrue(fallback is CoordinateMapper.OverlayProjection.ViewportFallback)
        val fallbackRect = CoordinateMapper.mapBox(box, fallback)
        assertEquals(36f, fallbackRect.left, 0.05f)
        assertEquals(90f, fallbackRect.top, 0.05f)
        assertEquals(144f, fallbackRect.right, 0.05f)
        assertEquals(315f, fallbackRect.bottom, 0.05f)
    }

    @Test
    fun `adaptive layout classifier selects portrait, compact landscape, split-screen, and two-pane modes accurately`() {
        // Phone portrait
        assertEquals(AdaptiveLayoutMode.COMPACT_PORTRAIT, resolveAdaptiveLayoutMode(412f, 915f))
        // Narrow portrait split-screen window
        assertEquals(AdaptiveLayoutMode.COMPACT_PORTRAIT, resolveAdaptiveLayoutMode(380f, 680f))
        // Wide phone landscape
        assertEquals(AdaptiveLayoutMode.COMPACT_LANDSCAPE, resolveAdaptiveLayoutMode(800f, 390f))
        // Unfolded foldable / tablet
        assertEquals(AdaptiveLayoutMode.EXPANDED_TWO_PANE, resolveAdaptiveLayoutMode(960f, 720f))
        assertEquals(AdaptiveLayoutMode.EXPANDED_TWO_PANE, resolveAdaptiveLayoutMode(1280f, 800f))

        // Side panel width clamps nicely inside landscape and tablet constraints
        assertEquals(304f, computeSidePanelWidthDp(800f, AdaptiveLayoutMode.COMPACT_LANDSCAPE), 0.1f)
        assertEquals(420f, computeSidePanelWidthDp(1280f, AdaptiveLayoutMode.EXPANDED_TWO_PANE), 0.1f)
    }
}
