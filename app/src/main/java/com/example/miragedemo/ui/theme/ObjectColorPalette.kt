package com.example.miragedemo.ui.theme

import androidx.compose.ui.graphics.Color
import com.example.miragedemo.model.MirageObject
import java.util.Locale
import kotlin.math.abs

/**
 * Visual color tokens for rendering an object's bounding box, segmentation mask, and label pill.
 */
data class ObjectColorStyle(
    val paletteIndex: Int,
    val strokeColor: Color,
    val labelTextColor: Color
) {
    val maskFillColor: Color get() = strokeColor.copy(alpha = 0.22f)
    val boxFillColor: Color get() = strokeColor.copy(alpha = 0.08f)
    val pillBackgroundColor: Color get() = strokeColor.copy(alpha = 0.92f)
}

/**
 * Assigns distinct, high-contrast colors to recognized objects so:
 * 1. Different objects on screen always receive distinct colors (collision-free up to 12 classes).
 * 2. The same object label keeps a stable preferred color across consecutive live camera frames.
 */
object ObjectColorPalette {

    val palette: List<ObjectColorStyle> = listOf(
        ObjectColorStyle(0, Color(0xFF22D3EE), Color(0xFF042229)),  // Electric Cyan
        ObjectColorStyle(1, Color(0xFFFF6B6B), Color(0xFF2B0707)),  // Coral Red
        ObjectColorStyle(2, Color(0xFF34D399), Color(0xFF032619)),  // Emerald Green
        ObjectColorStyle(3, Color(0xFFFBBF24), Color(0xFF291A00)),  // Amber Gold
        ObjectColorStyle(4, Color(0xFFA78BFA), Color(0xFF1B1038)),  // Violet Purple
        ObjectColorStyle(5, Color(0xFFF472B6), Color(0xFF2E081C)),  // Hot Pink
        ObjectColorStyle(6, Color(0xFFA3E635), Color(0xFF1A2903)),  // Lime Green
        ObjectColorStyle(7, Color(0xFFFB923C), Color(0xFF2B1202)),  // Tangerine Orange
        ObjectColorStyle(8, Color(0xFF38BDF8), Color(0xFF042030)),  // Sky Blue
        ObjectColorStyle(9, Color(0xFF2DD4BF), Color(0xFF032622)),  // Turquoise Teal
        ObjectColorStyle(10, Color(0xFFE879F9), Color(0xFF2B0730)), // Fuchsia
        ObjectColorStyle(11, Color(0xFF818CF8), Color(0xFF0F1338))  // Soft Indigo
    )

    val ocrTextHighlightColor = Color(0xFFFDE047)
    val ocrTextBackgroundColor = Color(0xE61E1B07)

    /**
     * Maps each [MirageObject.instanceIndex] to an [ObjectColorStyle].
     * Distinct object names in the same frame are guaranteed distinct colors (up to [palette.size]),
     * while instances sharing the same semantic name/entityId share their color.
     */
    fun assignColors(objects: List<MirageObject>): Map<Int, ObjectColorStyle> {
        if (objects.isEmpty()) return emptyMap()

        val assignedByKey = HashMap<String, ObjectColorStyle>()
        val usedIndices = HashSet<Int>()
        val result = HashMap<Int, ObjectColorStyle>(objects.size)

        for (obj in objects) {
            val semanticKey = buildSemanticKey(obj)
            val existing = assignedByKey[semanticKey]
            if (existing != null) {
                result[obj.instanceIndex] = existing
                continue
            }

            val preferredSlot = preferredPaletteIndex(semanticKey)
            var chosenSlot = preferredSlot
            var attempts = 0
            while (chosenSlot in usedIndices && attempts < palette.size) {
                chosenSlot = (chosenSlot + 1) % palette.size
                attempts++
            }

            usedIndices.add(chosenSlot)
            val style = palette[chosenSlot]
            assignedByKey[semanticKey] = style
            result[obj.instanceIndex] = style
        }

        return result
    }

    fun preferredPaletteIndex(label: String): Int {
        val clean = label.trim().lowercase(Locale.ROOT)
        // FNV-1a 32-bit hash for well-distributed deterministic color slots across short object names
        var hash = -0x7ee3623b
        for (ch in clean) {
            hash = hash xor ch.code
            hash *= 0x01000193
        }
        return abs(hash) % palette.size
    }

    private fun buildSemanticKey(obj: MirageObject): String {
        val cleanName = obj.name.trim().lowercase(Locale.ROOT)
        return if (cleanName.isNotEmpty()) {
            cleanName
        } else {
            "entity_${obj.entityId ?: obj.instanceIndex}"
        }
    }
}
