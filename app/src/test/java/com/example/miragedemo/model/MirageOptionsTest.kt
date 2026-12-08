package com.example.miragedemo.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MirageOptionsTest {

    @Test
    fun `fast live objects preset omits mask_format and form for low latency`() {
        val cfg = MirageInputConfig.fromPreset(MirageTaskPreset.FAST_LIVE_OBJECTS)
        val json = Json.parseToJsonElement(cfg.toDescribeOptionsJson()).jsonObject

        val sections = json["sections"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertTrue("objects" in sections)
        assertFalse(json.containsKey("mask_format"))
        assertTrue(json["nms"]!!.jsonPrimitive.booleanOrNull == true)
        assertNull(cfg.toFormOptionsJson())
    }

    @Test
    fun `masks preset serializes mask_format and custom keywords normalize cleanly`() {
        val cfg = MirageInputConfig.fromPreset(MirageTaskPreset.OBJECTS_AND_MASKS).copy(
            maskFormat = MirageMaskFormat.LARGEST,
            keywordsInput = " espresso mug, keyboard ; ARRÊT\nkeyboard "
        )
        val json = Json.parseToJsonElement(cfg.toDescribeOptionsJson()).jsonObject

        assertEquals("largest", json["mask_format"]!!.jsonPrimitive.content)
        assertEquals("espresso mug\nkeyboard\nARRÊT", cfg.normalizedKeywords())
    }

    @Test
    fun `custom enum decision form generates valid ordered form JSON`() {
        val cfg = MirageInputConfig(
            decisionPreset = MirageDecisionPreset.CUSTOM_ENUM,
            customDecisionField = "Desk Object!",
            customDecisionChoices = "mug, laptop, phone"
        )
        val formPayload = cfg.toFormOptionsJson()
        assertNotNull(formPayload)

        val root: JsonObject = Json.parseToJsonElement(formPayload!!).jsonObject
        val enumValues = root["form"]!!
            .jsonObject["desk_object"]!!
            .jsonObject["enum"]!!
            .jsonArray
            .map { it.jsonPrimitive.content }

        assertEquals(listOf("mug", "laptop", "phone"), enumValues)
    }

    @Test
    fun `topN and samplingInterval changes preserve native inputs when candidate pool covers topN`() {
        val base = MirageInputConfig(
            samplingIntervalMs = 1000L,
            topNConfidenceLimit = 4,
            maxObjects = 20,
            fields = setOf(MirageField.BBOX) // even if user unchecked SCORE
        )
        val tweakedCadence = base.copy(
            samplingIntervalMs = 2000L,
            topNConfidenceLimit = 8
        )
        assertTrue(base.hasSameNativeInferenceInputs(tweakedCadence))

        // Score is still requested in wire JSON so Top-N confidence ranking always works
        val wireFields = Json.parseToJsonElement(tweakedCadence.toDescribeOptionsJson())
            .jsonObject["fields"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertTrue("score" in wireFields)

        // Changing language or confidence floor triggers native re-inference
        assertFalse(base.hasSameNativeInferenceInputs(base.copy(language = MirageLanguage.FR)))
    }
}
