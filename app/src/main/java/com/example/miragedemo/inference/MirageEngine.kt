package com.example.miragedemo.inference

import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import com.example.miragedemo.model.FrameCoordinateMetadata
import com.example.miragedemo.model.MirageDecisionPreset
import com.example.miragedemo.model.MirageField
import com.example.miragedemo.model.MirageInferenceResult
import com.example.miragedemo.model.MirageInputConfig
import com.example.miragedemo.model.MirageLanguage
import com.example.miragedemo.model.MirageSection
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * Abstraction over Mirage vision inference so real ARM64/ARMv7 devices run the native
 * 21.6 MB Cactus 4.2.2 engine while x86_64 host emulators degrade gracefully.
 */
interface MirageEngine {
    val backendLabel: String
    val isNativeHardwareEngine: Boolean

    suspend fun initialize(weightsFile: File, cpuThreads: Int = 0): Result<Unit>
    suspend fun updateThreads(cpuThreads: Int)
    suspend fun analyze(
        bitmap: Bitmap,
        config: MirageInputConfig,
        frameCoordinates: FrameCoordinateMetadata? = null
    ): Result<MirageInferenceResult>
}

/**
 * Production on-device Mirage engine backed by Cactus 4.2.2 C++ runtime (`libcactus.a`)
 * and `mirage.cact` (2-bit quantized 51.3M-parameter weights, 21.6 MB).
 */
class NativeMirageEngine(
    @OptIn(ExperimentalCoroutinesApi::class)
    private val inferenceDispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1)
) : MirageEngine {

    private var appliedThreads: Int = -1

    override val backendLabel: String =
        "Mirage 21.6 MB · Cactus 4.2.2 (${Build.SUPPORTED_ABIS.firstOrNull() ?: "ARM"})"

    override val isNativeHardwareEngine: Boolean = true

    override suspend fun initialize(weightsFile: File, cpuThreads: Int): Result<Unit> =
        withContext(inferenceDispatcher) {
            MirageNativeBridge.setThreads(cpuThreads)
            appliedThreads = cpuThreads
            MirageNativeBridge.loadModelFromFile(weightsFile.absolutePath)
        }

    override suspend fun updateThreads(cpuThreads: Int) = withContext(inferenceDispatcher) {
        if (cpuThreads != appliedThreads) {
            MirageNativeBridge.setThreads(cpuThreads)
            appliedThreads = cpuThreads
        }
    }

    override suspend fun analyze(
        bitmap: Bitmap,
        config: MirageInputConfig,
        frameCoordinates: FrameCoordinateMetadata?
    ): Result<MirageInferenceResult> = withContext(inferenceDispatcher) {
        runCatching {
            if (config.cpuThreads != appliedThreads) {
                MirageNativeBridge.setThreads(config.cpuThreads)
                appliedThreads = config.cpuThreads
            }

            val startMs = SystemClock.elapsedRealtime()
            val describeOptionsJson = config.toDescribeOptionsJson()
            val languageCode = config.language.code
            val keywords = config.normalizedKeywords()

            val primaryJson = MirageNativeBridge.describeBitmap(
                bitmap = bitmap,
                optionsJson = describeOptionsJson,
                language = languageCode,
                keywords = keywords
            ).getOrThrow()

            // When user activates a constrained decision form, run the dedicated form extraction
            // pass on the same image so object bounding boxes + decision probabilities coexist.
            val formOptionsJson = config.toFormOptionsJson()
            val formJson = if (formOptionsJson != null) {
                MirageNativeBridge.describeBitmap(
                    bitmap = bitmap,
                    optionsJson = formOptionsJson,
                    language = languageCode,
                    keywords = keywords
                ).getOrNull()
            } else {
                null
            }

            val elapsedMs = (SystemClock.elapsedRealtime() - startMs).coerceAtLeast(1L)

            MirageJsonParser.parse(
                describeJson = primaryJson,
                formJson = formJson,
                frameWidth = bitmap.width,
                frameHeight = bitmap.height,
                latencyMs = elapsedMs,
                isSimulatedFallback = false
            ).copy(frameCoordinates = frameCoordinates)
        }
    }
}

/**
 * Fallback simulation engine activated ONLY when running on an ABI without an official
 * Cactus prebuilt binary (e.g., an x86_64 desktop emulator without ARM translation).
 *
 * Samples actual frame pixel luminance/chroma quadrants and honors [MirageInputConfig]
 * overrides (`sections`, `fields`, `language`, `conf`, `keywords`, `form`) so developers
 * can test the full UI, overlays, and options pipeline on any x86_64 emulator.
 */
class SimulatedFallbackMirageEngine : MirageEngine {

    override val backendLabel: String =
        "ABI Fallback (${Build.SUPPORTED_ABIS.firstOrNull() ?: "x86_64"} Simulator)"

    override val isNativeHardwareEngine: Boolean = false

    override suspend fun initialize(weightsFile: File, cpuThreads: Int): Result<Unit> =
        Result.success(Unit)

    override suspend fun updateThreads(cpuThreads: Int) = Unit

    override suspend fun analyze(
        bitmap: Bitmap,
        config: MirageInputConfig,
        frameCoordinates: FrameCoordinateMetadata?
    ): Result<MirageInferenceResult> = withContext(Dispatchers.Default) {
        val startMs = SystemClock.elapsedRealtime()

        // Sample average brightness & dominant color in center to keep simulation responsive to real pixels
        val cx = (bitmap.width / 2).coerceAtLeast(0)
        val cy = (bitmap.height / 2).coerceAtLeast(0)
        val centerPixel = if (bitmap.width > 0 && bitmap.height > 0) bitmap.getPixel(cx, cy) else 0
        val r = (centerPixel shr 16) and 0xFF
        val g = (centerPixel shr 8) and 0xFF
        val b = centerPixel and 0xFF
        val isBright = (r + g + b) / 3 > 115
        val colorWord = when {
            r > g + 35 && r > b + 35 -> "red"
            g > r + 25 && g > b + 25 -> "green"
            b > r + 25 && b > g + 25 -> "blue"
            isBright -> "white"
            else -> "charcoal"
        }

        val localizedNames = when (config.language) {
            MirageLanguage.EN -> Triple("coffee mug", "laptop", "notebook")
            MirageLanguage.DE -> Triple("Kaffeetasse", "Laptop", "Notizbuch")
            MirageLanguage.FR -> Triple("tasse à café", "ordinateur portable", "carnet")
            MirageLanguage.ES -> Triple("taza de café", "portátil", "cuaderno")
            MirageLanguage.IT -> Triple("tazza", "portatile", "quaderno")
            MirageLanguage.NL -> Triple("koffiemok", "laptop", "notitieboek")
            MirageLanguage.PL -> Triple("kubek", "laptop", "notatnik")
        }

        val keywordOverride = config.normalizedKeywords()
            ?.lineSequence()
            ?.firstOrNull()
            ?.takeIf { it.isNotBlank() }

        val candidates = listOf(
            Triple(keywordOverride ?: localizedNames.first, listOf(140, 340, 410, 760), 0.86f),
            Triple(localizedNames.second, listOf(430, 210, 910, 720), 0.78f),
            Triple(localizedNames.third, listOf(210, 730, 680, 940), 0.48f)
        ).filter { it.third >= config.objectConfidence }
            .take(config.maxObjects)

        val simJson = buildJsonObject {
            if (MirageSection.SCENE in config.sections) {
                put("scene", buildJsonObject {
                    put("lighting", if (isBright) "bright ambient light" else "dim indoor light")
                    put("background", "$colorWord workspace")
                })
            }
            if (MirageSection.OBJECTS in config.sections) {
                put("objects", buildJsonArray {
                    candidates.forEachIndexed { idx, (label, box, score) ->
                        add(buildJsonObject {
                            put("id", idx + 1)
                            put("name", label)
                            if (MirageField.BBOX in config.fields) {
                                put("bbox", buildJsonArray { box.forEach { add(JsonPrimitive(it)) } })
                            }
                            if (MirageField.SCORE in config.fields) {
                                put("score", JsonPrimitive(score))
                            }
                            if (MirageField.POSITION in config.fields) {
                                put("position", if (idx == 0) "center left" else "center right")
                            }
                            if (MirageField.DESCRIPTION in config.fields) {
                                put("description", buildJsonObject {
                                    put("color", if (idx == 0) colorWord else "silver")
                                })
                            }
                            if (MirageField.MASK in config.fields) {
                                val (x1, y1, x2, y2) = box
                                put("mask", buildJsonArray {
                                    add(buildJsonArray {
                                        listOf(x1 + 12, y1 + 10, x2 - 12, y1 + 10, x2 - 8, y2 - 10, x1 + 8, y2 - 10)
                                            .forEach { add(JsonPrimitive(it)) }
                                    })
                                })
                            }
                        })
                    }
                })
            }
            if (MirageSection.TEXT in config.sections && 0.81f >= config.textConfidence) {
                put("text", buildJsonArray {
                    add(buildJsonObject {
                        put("string", "MIRAGE 22MB")
                        put("bbox", buildJsonArray { listOf(480, 260, 840, 340).forEach { add(JsonPrimitive(it)) } })
                        put("score", JsonPrimitive(0.81f))
                    })
                })
            }
            if (MirageSection.RELATIONS in config.sections && candidates.size >= 2) {
                put("relations", buildJsonArray {
                    add(buildJsonObject {
                        put("subject", 1)
                        put("predicate", "next_to")
                        put("object", 2)
                    })
                })
            }
            if (MirageSection.REASONING in config.sections) {
                put(
                    "reasoning",
                    "lang: ${config.language.code} | simulated x86_64 fallback pass | deploy to arm64-v8a device for native Cactus 4.2.2 Mirage inference"
                )
            }
        }.toString()

        val formJson = when (config.decisionPreset) {
            MirageDecisionPreset.OFF -> null
            MirageDecisionPreset.ENVIRONMENT ->
                """{"form":{"setting":{"value":"indoor","probabilities":{"indoor":0.88,"outdoor":0.06,"vehicle":0.02,"screen":0.04}},"lighting":{"value":"${if (isBright) "bright" else "dim"}","probabilities":{"bright":${if (isBright) 0.79 else 0.18},"dim":${if (isBright) 0.11 else 0.74},"natural":0.05,"artificial":0.05}}}}"""
            MirageDecisionPreset.DOCUMENT_SIGN ->
                """{"form":{"category":{"value":"general_scene","probabilities":{"general_scene":0.76,"sign":0.08,"receipt":0.05,"product_label":0.06,"document":0.05}}}}"""
            MirageDecisionPreset.OBJECT_COUNTER ->
                """{"form":{"visible_items":{"value":${candidates.size},"probabilities":{"0":0.03,"1":0.12,"2":0.21,"3":0.58,"4":0.06}}}}"""
            MirageDecisionPreset.CUSTOM_ENUM -> {
                val choices = config.customDecisionChoices.split(',', '\n', ';')
                    .map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("yes", "no") }
                val winner = choices.first()
                buildJsonObject {
                    put("form", buildJsonObject {
                        put(config.customDecisionField.ifBlank { "choice" }, buildJsonObject {
                            put("value", winner)
                            put("probabilities", buildJsonObject {
                                choices.forEachIndexed { index, item ->
                                    put(item, if (index == 0) 0.72f else (0.28f / (choices.size - 1).coerceAtLeast(1)))
                                }
                            })
                        })
                    })
                }.toString()
            }
        }

        val elapsed = (SystemClock.elapsedRealtime() - startMs).coerceAtLeast(8L)
        Result.success(
            MirageJsonParser.parse(
                describeJson = simJson,
                formJson = formJson,
                frameWidth = bitmap.width,
                frameHeight = bitmap.height,
                latencyMs = elapsed,
                isSimulatedFallback = true
            )
        )
    }
}

object MirageEngineFactory {
    fun create(): MirageEngine {
        return if (MirageNativeBridge.isHardwareEngineSupported()) {
            NativeMirageEngine()
        } else {
            SimulatedFallbackMirageEngine()
        }
    }
}
