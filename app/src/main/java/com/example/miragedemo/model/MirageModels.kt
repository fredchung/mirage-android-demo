package com.example.miragedemo.model

/**
 * Axis-aligned bounding box in Mirage's normalized [0..1000] coordinate system
 * relative to the analyzed upright image frame.
 */
data class NormalizedBox(
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float
) {
    val width: Float get() = (x2 - x1).coerceAtLeast(0f)
    val height: Float get() = (y2 - y1).coerceAtLeast(0f)
    val isValid: Boolean get() = x2 > x1 && y2 > y1
}

/**
 * Normalized 2D vertex in Mirage's [0..1000] coordinate system.
 */
data class NormalizedPoint(
    val x: Float,
    val y: Float
)

/**
 * Open-vocabulary recognized object entity returned by Mirage.
 * Note: multiple detected instances of the same semantic entity share [entityId].
 */
data class MirageObject(
    val instanceIndex: Int,
    val entityId: Int?,
    val name: String,
    val bbox: NormalizedBox?,
    val score: Float?,
    val position: String?,
    val attributes: Map<String, String> = emptyMap(),
    val polygonRings: List<List<NormalizedPoint>> = emptyList(),
    val hasRleBitmapMask: Boolean = false,
    val point: NormalizedPoint? = null,
    val count: Int? = null
) {
    /**
     * Compact human-readable summary of semantic attributes (e.g. "red · octagonal").
     */
    val attributeSummary: String
        get() = attributes.values
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString(" · ")
}

/**
 * Detected & decoded Latin-script text line from Mirage's 48x320 CTC crop OCR head.
 */
data class MirageTextLine(
    val index: Int,
    val text: String,
    val bbox: NormalizedBox?,
    val score: Float?
)

/**
 * Scene-graph relation triple linking two Mirage entity IDs (e.g., 2 --attached_to--> 1).
 */
data class MirageRelation(
    val subjectId: Int,
    val predicate: String,
    val objectId: Int
)

/**
 * Unboxed semantic region emitted when `regions` section is active.
 */
data class MirageRegion(
    val entityId: Int?,
    val name: String,
    val position: String?,
    val attributes: Map<String, String> = emptyMap()
)

/**
 * Result of a single constrained form / decision field (`Mirage.extract` / `options.form`),
 * including its chosen value (or null when Mirage abstains with "-") and probability distribution.
 */
data class MirageFormFieldResult(
    val fieldName: String,
    val selectedValue: String?,
    val probabilities: Map<String, Float> = emptyMap(),
    val sourceBox: NormalizedBox? = null
)

/**
 * Unified structured output from a Mirage perception + optional decision pass.
 */
data class MirageInferenceResult(
    val scene: Map<String, String> = emptyMap(),
    val objects: List<MirageObject> = emptyList(),
    val regions: List<MirageRegion> = emptyList(),
    val textLines: List<MirageTextLine> = emptyList(),
    val relations: List<MirageRelation> = emptyList(),
    val events: List<String> = emptyList(),
    val reasoning: String? = null,
    val formResults: List<MirageFormFieldResult> = emptyList(),
    val rawJson: String = "{}",
    val frameWidth: Int = 0,
    val frameHeight: Int = 0,
    val latencyMs: Long = 0L,
    val isSimulatedFallback: Boolean = false,
    val totalRecognizedCount: Int = objects.size + textLines.size
)

/**
 * Lifecycle state of the 21.6 MB `mirage.cact` model and native Cactus runtime.
 */
sealed interface MirageEngineStatus {
    data object Idle : MirageEngineStatus
    data class ProvisioningWeights(
        val message: String,
        val progressFraction: Float? = null
    ) : MirageEngineStatus

    data object LoadingNativeEngine : MirageEngineStatus

    data class Ready(
        val backendLabel: String,
        val weightsSizeMb: Float,
        val isNativeHardwareEngine: Boolean
    ) : MirageEngineStatus

    data class Error(val reason: String) : MirageEngineStatus
}
