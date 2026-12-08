package com.example.miragedemo.inference

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MirageJsonParserTest {

    @Test
    fun `parses full Mirage 4_2_2 structured perception record and merges form decision pass`() {
        val describeJson = """
            {
              "scene": {"background": "blue", "style": "minimalist"},
              "objects": [
                {
                  "id": 1,
                  "name": "stop sign",
                  "bbox": [232, 183, 770, 740],
                  "score": 0.644,
                  "mask": [[238, 195, 762, 195, 768, 728, 238, 728]],
                  "position": "center",
                  "description": {"color": "red", "shape": "octagonal"}
                },
                {
                  "id": 2,
                  "name": "pole",
                  "bbox": [462, 752, 538, 977],
                  "score": 0.558,
                  "position": "bottom center",
                  "description": {"color": "black", "material": "metal"}
                }
              ],
              "text": [
                {"string": "ARRÉT", "bbox": [364, 296, 660, 379], "score": 0.857}
              ],
              "relations": [
                {"subject": 2, "predicate": "attached_to", "object": 1}
              ],
              "reasoning": "lang: en | red octagonal stop sign on metal pole"
            }
        """.trimIndent()

        val formJson = """
            {
              "form": {
                "sign_type": {
                  "value": "stop",
                  "probabilities": {"stop": 0.94, "yield": 0.04, "speed_limit": 0.02}
                }
              }
            }
        """.trimIndent()

        val parsed = MirageJsonParser.parse(
            describeJson = describeJson,
            formJson = formJson,
            frameWidth = 640,
            frameHeight = 480,
            latencyMs = 88L
        )

        assertEquals(2, parsed.objects.size)
        assertEquals("stop sign", parsed.objects[0].name)
        assertEquals(1, parsed.objects[0].entityId)
        assertEquals("red · octagonal", parsed.objects[0].attributeSummary)
        assertEquals(1, parsed.objects[0].polygonRings.size)
        assertEquals(4, parsed.objects[0].polygonRings[0].size)

        assertEquals(1, parsed.textLines.size)
        assertEquals("ARRÉT", parsed.textLines[0].text)
        assertEquals(0.857f, parsed.textLines[0].score ?: 0f, 0.001f)

        assertEquals(1, parsed.relations.size)
        assertEquals("attached_to", parsed.relations[0].predicate)

        assertEquals(1, parsed.formResults.size)
        assertEquals("sign_type", parsed.formResults[0].fieldName)
        assertEquals("stop", parsed.formResults[0].selectedValue)
        assertEquals(0.94f, parsed.formResults[0].probabilities["stop"] ?: 0f, 0.001f)
    }

    @Test
    fun `sanitizes bare -nan detection scores without corrupting words like banana`() {
        val rawWithNan = """
            {
              "objects": [
                {"id": 1, "name": "banana", "bbox": [100, 120, 400, 360], "score": -nan},
                {"id": 2, "name": "nanbread", "bbox": [420, 200, 700, 500], "score": 0.72}
              ]
            }
        """.trimIndent()

        val parsed = MirageJsonParser.parse(rawWithNan)
        assertEquals(2, parsed.objects.size)
        assertEquals("banana", parsed.objects[0].name)
        assertNull(parsed.objects[0].score)
        assertEquals("nanbread", parsed.objects[1].name)
        assertEquals(0.72f, parsed.objects[1].score ?: 0f, 0.001f)
    }

    @Test
    fun `handles single-ring largest polygon mask, RLE bitmap mask, and form abstention`() {
        val json = """
            {
              "objects": [
                {"id": 1, "name": "mug", "bbox": [10, 20, 300, 400], "mask": [20, 30, 280, 30, 280, 390]},
                {"id": 2, "name": "plate", "bbox": [50, 410, 500, 600], "mask": {"counts": "abc", "size": [100, 100]}}
              ],
              "form": {
                "animal": {"value": null, "probabilities": {"dog": 0.05, "cat": 0.04, "-": 0.91}}
              }
            }
        """.trimIndent()

        val parsed = MirageJsonParser.parse(json)
        assertEquals(1, parsed.objects[0].polygonRings.size)
        assertEquals(3, parsed.objects[0].polygonRings[0].size)
        assertFalse(parsed.objects[0].hasRleBitmapMask)

        assertTrue(parsed.objects[1].polygonRings.isEmpty())
        assertTrue(parsed.objects[1].hasRleBitmapMask)

        assertEquals(1, parsed.formResults.size)
        assertNull(parsed.formResults[0].selectedValue)
    }
}
