package com.example.miragedemo.model

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Output sections supported by Mirage's `cactus_describe` options payload.
 */
enum class MirageSection(val wireName: String, val displayLabel: String) {
    OBJECTS("objects", "Objects"),
    TEXT("text", "OCR Text"),
    SCENE("scene", "Scene"),
    RELATIONS("relations", "Relations"),
    REGIONS("regions", "Regions"),
    EVENTS("events", "Events"),
    REASONING("reasoning", "Reasoning")
}

/**
 * Per-object fields supported by Mirage's `fields` option.
 */
enum class MirageField(val wireName: String, val displayLabel: String) {
    BBOX("bbox", "Bounding Box"),
    SCORE("score", "Confidence"),
    MASK("mask", "Segmentation Mask"),
    DESCRIPTION("description", "Attributes"),
    POSITION("position", "Spatial Pos"),
    POINT("point", "Center Point"),
    COUNT("count", "Count")
}

/**
 * Segmentation mask serialization formats accepted by Cactus 4.2.2 (`mask_format`).
 */
enum class MirageMaskFormat(val wireName: String, val displayLabel: String) {
    LARGEST("largest", "Largest Outline"),
    POLYGONS("polygons", "Multi-Polygon"),
    MERGED("merged", "Merged Contour"),
    BITMAP("bitmap", "COCO RLE Bitmap")
}

/**
 * All 7 languages supported by Mirage's 8-layer decoder.
 */
enum class MirageLanguage(val code: String, val displayLabel: String) {
    EN("en", "English (en)"),
    DE("de", "Deutsch (de)"),
    FR("fr", "Français (fr)"),
    ES("es", "Español (es)"),
    IT("it", "Italiano (it)"),
    NL("nl", "Nederlands (nl)"),
    PL("pl", "Polski (pl)")
}

/**
 * Ready-made domain vocabulary keyword hints passed via `keywords` argument in `cactus_describe`.
 */
enum class MirageKeywordPreset(val displayLabel: String, val keywordsText: String) {
    NONE("None", ""),
    DESK_TECH("Desk & Tech", "laptop, monitor, keyboard, mouse, coffee mug, smartphone, notebook, pen"),
    KITCHEN("Kitchen & Café", "mug, cup, bottle, plate, bowl, fork, spoon, espresso, kettle"),
    SIGNAGE("Street & Signs", "stop sign, pole, street sign, crosswalk, car, bicycle, ARRÊT, EXIT"),
    RETAIL_DOCS("Labels & Receipts", "receipt, barcode, price tag, package, box, label, total")
}

/**
 * Constrained structured extraction (`options.form` / `Mirage.extract`) presets demonstrating
 * Mirage's "Decide in 22 MB" enum & bounded-integer decision capability.
 */
enum class MirageDecisionPreset(val displayLabel: String, val description: String) {
    OFF("Off", "Perception only (no separate constrained form pass)"),
    ENVIRONMENT(
        "Environment & Lighting",
        "Classifies indoor/outdoor setting and lighting condition with probabilities"
    ),
    DOCUMENT_SIGN(
        "Document / Signage Type",
        "Scores whether the frame shows a sign, receipt, label, screen, or general scene"
    ),
    OBJECT_COUNTER(
        "Bounded Item Counter",
        "Estimates discrete count (0..6) of primary items on surface"
    ),
    CUSTOM_ENUM(
        "Custom Choice Enum",
        "Supply your own field name and comma-separated candidate labels"
    )
}

/**
 * High-level 1-tap presets for switching between Mirage input instruction profiles live.
 */
enum class MirageTaskPreset(val displayLabel: String, val subtitle: String) {
    FAST_LIVE_OBJECTS("Fast Boxes", "Low-latency object boxes & scores"),
    OBJECTS_AND_MASKS("Masks + Attrs", "Polygons, colors/shapes & scene"),
    OBJECTS_AND_OCR("Boxes + OCR", "Objects plus Latin CTC text reader"),
    SCENE_GRAPH("Scene Graph", "Objects, relations & reasoning trace"),
    VISUAL_DECISION("Decide + Boxes", "Objects plus constrained form probabilities"),
    CUSTOM("Custom", "User-overridden Mirage options")
}

/**
 * Quick presets for live camera inference cadence (`samplingIntervalMs`).
 */
enum class MirageSamplingPreset(val intervalMs: Long, val shortLabel: String, val detailLabel: String) {
    MAX_FPS(0L, "Max", "Continuous (no delay)"),
    FAST_4HZ(250L, "0.25s", "4.0 Hz · 250 ms"),
    BALANCED_2HZ(500L, "0.5s", "2.0 Hz · 500 ms"),
    CALM_1HZ(1000L, "1.0s", "1.0 Hz · 1.0 s"),
    BATTERY_SAVER_05HZ(2000L, "2.0s", "0.5 Hz · 2.0 s"),
    ULTRA_SAVER_03HZ(3000L, "3.0s", "0.33 Hz · 3.0 s")
}

/**
 * Complete immutable configuration representing all supported tweaks to Mirage's input instructions
 * plus live camera battery & decluttering controls ([samplingIntervalMs] and [topNConfidenceLimit]).
 */
data class MirageInputConfig(
    val activePreset: MirageTaskPreset = MirageTaskPreset.FAST_LIVE_OBJECTS,
    val samplingIntervalMs: Long = 1000L,
    val topNConfidenceLimit: Int = 4,
    val sections: Set<MirageSection> = setOf(MirageSection.OBJECTS, MirageSection.SCENE),
    val fields: Set<MirageField> = setOf(
        MirageField.BBOX,
        MirageField.SCORE,
        MirageField.DESCRIPTION
    ),
    val maskFormat: MirageMaskFormat = MirageMaskFormat.POLYGONS,
    val language: MirageLanguage = MirageLanguage.EN,
    val keywordsInput: String = "",
    val objectConfidence: Float = 0.35f,
    val textConfidence: Float = 0.35f,
    val maxObjects: Int = 20,
    val maxTextLines: Int = 12,
    val maxTokens: Int = 256,
    val nmsEnabled: Boolean = true,
    val nmsIou: Float = 0.70f,
    val agnosticNms: Boolean = false,
    val cpuThreads: Int = 0, // 0 = auto fast cores in Cactus runtime
    val decisionPreset: MirageDecisionPreset = MirageDecisionPreset.OFF,
    val customDecisionField: String = "focus_item",
    val customDecisionChoices: String = "mug, laptop, phone, book, bottle"
) {
    /**
     * Compact label for the HUD badge / button (e.g. "Max", "0.5s", "1.0s").
     */
    val samplingShortLabel: String
        get() = if (samplingIntervalMs <= 0L) {
            "Max"
        } else if (samplingIntervalMs % 1000L == 0L) {
            "${samplingIntervalMs / 1000L}s"
        } else {
            String.format(Locale.US, "%.2fs", samplingIntervalMs / 1000f).trimEnd('0').trimEnd('.') + "s"
        }

    /**
     * Detailed description of the current sampling interval & frequency.
     */
    val samplingDetailLabel: String
        get() = if (samplingIntervalMs <= 0L) {
            "Continuous (Max FPS)"
        } else {
            val seconds = samplingIntervalMs / 1000f
            val hz = 1000f / samplingIntervalMs.toFloat()
            String.format(Locale.US, "Every %.2fs (%.1f Hz)", seconds, hz)
        }

    /**
     * Returns true when two configs produce identical native `cactus_describe` runs
     * (i.e. only UI/cadence filters like [samplingIntervalMs] or [topNConfidenceLimit] changed).
     */
    fun hasSameNativeInferenceInputs(other: MirageInputConfig): Boolean {
        return sections == other.sections &&
            fields == other.fields &&
            maskFormat == other.maskFormat &&
            language == other.language &&
            normalizedKeywords() == other.normalizedKeywords() &&
            objectConfidence == other.objectConfidence &&
            textConfidence == other.textConfidence &&
            max(maxObjects, topNConfidenceLimit) == max(other.maxObjects, other.topNConfidenceLimit) &&
            maxTextLines == other.maxTextLines &&
            maxTokens == other.maxTokens &&
            nmsEnabled == other.nmsEnabled &&
            nmsIou == other.nmsIou &&
            agnosticNms == other.agnosticNms &&
            cpuThreads == other.cpuThreads &&
            decisionPreset == other.decisionPreset &&
            customDecisionField == other.customDecisionField &&
            customDecisionChoices == other.customDecisionChoices
    }

    /**
     * Cycles through [MirageSamplingPreset] intervals for 1-tap adjustment from the main camera bar.
     */
    fun nextSamplingPresetIntervalMs(): Long {
        val presets = MirageSamplingPreset.entries
        val currentIdx = presets.indexOfFirst { it.intervalMs == samplingIntervalMs }
        return if (currentIdx < 0) {
            MirageSamplingPreset.CALM_1HZ.intervalMs
        } else {
            presets[(currentIdx + 1) % presets.size].intervalMs
        }
    }

    /**
     * Rounds floats cleanly to 2 decimal places so JSON options stay compact and deterministic.
     */
    private fun round2(value: Float): Double =
        ((value.coerceIn(0.01f, 0.99f) * 100f).roundToInt() / 100.0)

    /**
     * Builds the JSON `options` string passed to `cactus_describe` for the visual perception pass.
     * Always includes `"score"` so Top-N confidence ranking has calibrated scores for every proposal.
     */
    fun toDescribeOptionsJson(): String {
        val orderedSections = MirageSection.entries.filter { it in sections }
            .ifEmpty { listOf(MirageSection.OBJECTS) }
        val fieldsWithScore = fields + MirageField.SCORE
        val orderedFields = MirageField.entries.filter { it in fieldsWithScore }
            .ifEmpty { listOf(MirageField.BBOX, MirageField.SCORE) }
        val effectiveMaxObjects = max(maxObjects, topNConfidenceLimit).coerceIn(1, 64)

        val obj = buildJsonObject {
            put("sections", buildJsonArray {
                orderedSections.forEach { add(JsonPrimitive(it.wireName)) }
            })
            put("fields", buildJsonArray {
                orderedFields.forEach { add(JsonPrimitive(it.wireName)) }
            })
            if (MirageField.MASK in orderedFields) {
                put("mask_format", maskFormat.wireName)
            }
            put("conf", round2(objectConfidence))
            if (MirageSection.TEXT in orderedSections) {
                put("text_conf", round2(textConfidence))
                put("max_text_lines", max(maxTextLines, topNConfidenceLimit).coerceIn(1, 32))
            }
            put("max_objects", effectiveMaxObjects)
            put("max_tokens", maxTokens.coerceIn(64, 768))
            put("nms", nmsEnabled)
            if (nmsEnabled) {
                put("iou", round2(nmsIou))
                if (agnosticNms) {
                    put("agnostic_nms", true)
                }
            }
        }
        return obj.toString()
    }

    /**
     * Builds the optional constrained `form` extraction JSON payload (`{"form": ...}`),
     * or returns null when [decisionPreset] is [MirageDecisionPreset.OFF].
     */
    fun toFormOptionsJson(): String? {
        val formSchema: JsonObject = when (decisionPreset) {
            MirageDecisionPreset.OFF -> return null
            MirageDecisionPreset.ENVIRONMENT -> buildJsonObject {
                put("setting", buildJsonObject {
                    put("enum", buildJsonArray {
                        listOf("indoor", "outdoor", "vehicle", "screen").forEach {
                            add(JsonPrimitive(it))
                        }
                    })
                })
                put("lighting", buildJsonObject {
                    put("enum", buildJsonArray {
                        listOf("bright", "dim", "natural", "artificial").forEach {
                            add(JsonPrimitive(it))
                        }
                    })
                })
            }

            MirageDecisionPreset.DOCUMENT_SIGN -> buildJsonObject {
                put("category", buildJsonObject {
                    put("enum", buildJsonArray {
                        listOf("sign", "receipt", "product_label", "document", "general_scene").forEach {
                            add(JsonPrimitive(it))
                        }
                    })
                })
            }

            MirageDecisionPreset.OBJECT_COUNTER -> buildJsonObject {
                put("visible_items", buildJsonObject {
                    put("type", "integer")
                    put("minimum", 0)
                    put("maximum", 6)
                })
            }

            MirageDecisionPreset.CUSTOM_ENUM -> {
                val cleanField = customDecisionField
                    .trim()
                    .lowercase(Locale.ROOT)
                    .replace(Regex("[^a-z0-9_]+"), "_")
                    .trim('_')
                    .ifEmpty { "choice" }
                val choices = customDecisionChoices
                    .split(',', '\n', ';')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .ifEmpty { listOf("yes", "no") }

                buildJsonObject {
                    put(cleanField, buildJsonObject {
                        put("enum", buildJsonArray {
                            choices.forEach { add(JsonPrimitive(it)) }
                        })
                    })
                }
            }
        }

        return buildJsonObject {
            put("form", formSchema)
        }.toString()
    }

    /**
     * Converts comma- or newline-separated user keywords into the newline-delimited UTF-8 string
     * expected by `cactus_describe(..., keywords, ...)`, or null when blank.
     */
    fun normalizedKeywords(): String? {
        val lines = keywordsInput
            .split(',', '\n', ';')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        return if (lines.isEmpty()) null else lines.joinToString("\n")
    }

    companion object {
        const val MIN_TOP_N = 1
        const val MAX_TOP_N = 20
        const val MIN_SAMPLING_MS = 0L
        const val MAX_SAMPLING_MS = 5000L

        fun fromPreset(preset: MirageTaskPreset, current: MirageInputConfig = MirageInputConfig()): MirageInputConfig {
            return when (preset) {
                MirageTaskPreset.FAST_LIVE_OBJECTS -> current.copy(
                    activePreset = preset,
                    sections = setOf(MirageSection.OBJECTS, MirageSection.SCENE),
                    fields = setOf(MirageField.BBOX, MirageField.SCORE, MirageField.DESCRIPTION),
                    maxTokens = 192,
                    nmsEnabled = true,
                    decisionPreset = MirageDecisionPreset.OFF
                )

                MirageTaskPreset.OBJECTS_AND_MASKS -> current.copy(
                    activePreset = preset,
                    sections = setOf(MirageSection.OBJECTS, MirageSection.SCENE),
                    fields = setOf(
                        MirageField.BBOX,
                        MirageField.SCORE,
                        MirageField.MASK,
                        MirageField.DESCRIPTION,
                        MirageField.POSITION
                    ),
                    maskFormat = MirageMaskFormat.POLYGONS,
                    maxTokens = 384,
                    nmsEnabled = true,
                    decisionPreset = MirageDecisionPreset.OFF
                )

                MirageTaskPreset.OBJECTS_AND_OCR -> current.copy(
                    activePreset = preset,
                    sections = setOf(MirageSection.OBJECTS, MirageSection.TEXT),
                    fields = setOf(MirageField.BBOX, MirageField.SCORE),
                    maxTokens = 256,
                    nmsEnabled = true,
                    decisionPreset = MirageDecisionPreset.OFF
                )

                MirageTaskPreset.SCENE_GRAPH -> current.copy(
                    activePreset = preset,
                    sections = setOf(
                        MirageSection.SCENE,
                        MirageSection.OBJECTS,
                        MirageSection.TEXT,
                        MirageSection.RELATIONS,
                        MirageSection.REASONING
                    ),
                    fields = setOf(
                        MirageField.BBOX,
                        MirageField.SCORE,
                        MirageField.DESCRIPTION,
                        MirageField.POSITION
                    ),
                    maxTokens = 512,
                    nmsEnabled = true,
                    decisionPreset = MirageDecisionPreset.OFF
                )

                MirageTaskPreset.VISUAL_DECISION -> current.copy(
                    activePreset = preset,
                    sections = setOf(MirageSection.OBJECTS),
                    fields = setOf(MirageField.BBOX, MirageField.SCORE, MirageField.DESCRIPTION),
                    maxTokens = 224,
                    nmsEnabled = true,
                    decisionPreset = if (current.decisionPreset == MirageDecisionPreset.OFF) {
                        MirageDecisionPreset.ENVIRONMENT
                    } else {
                        current.decisionPreset
                    }
                )

                MirageTaskPreset.CUSTOM -> current.copy(activePreset = MirageTaskPreset.CUSTOM)
            }
        }
    }
}
