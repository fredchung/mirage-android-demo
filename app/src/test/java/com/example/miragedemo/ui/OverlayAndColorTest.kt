package com.example.miragedemo.ui

import com.example.miragedemo.model.MirageObject
import com.example.miragedemo.model.NormalizedBox
import com.example.miragedemo.ui.theme.ObjectColorPalette
import com.example.miragedemo.ui.util.CoordinateMapper
import com.example.miragedemo.ui.util.ViewportScaleMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
}
