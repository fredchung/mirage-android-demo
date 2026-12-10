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
 * CameraX frame geometry captured alongside an analyzed live frame so Mirage's normalized
 * `[0..1000]` upright coordinates can be projected accurately into `PreviewView` coordinates
 * across any sensor orientation, display rotation, `cropRect`, and front-camera mirroring.
 */
data class FrameCoordinateMetadata(
    val cropLeft: Int,
    val cropTop: Int,
    val cropWidth: Int,
    val cropHeight: Int,
    val rotationDegrees: Int,
    val displayRotation: Int,
    val sensorToBufferValues: FloatArray? = null,
    val isFrontCamera: Boolean = false
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as FrameCoordinateMetadata
        if (cropLeft != other.cropLeft) return false
        if (cropTop != other.cropTop) return false
        if (cropWidth != other.cropWidth) return false
        if (cropHeight != other.cropHeight) return false
        if (rotationDegrees != other.rotationDegrees) return false
        if (displayRotation != other.displayRotation) return false
        if (isFrontCamera != other.isFrontCamera) return false
        if (sensorToBufferValues != null) {
            if (other.sensorToBufferValues == null) return false
            if (!sensorToBufferValues.contentEquals(other.sensorToBufferValues)) return false
        } else if (other.sensorToBufferValues != null) {
            return false
        }
        return true
    }

    override fun hashCode(): Int {
        var result = cropLeft
        result = 31 * result + cropTop
        result = 31 * result + cropWidth
        result = 31 * result + cropHeight
        result = 31 * result + rotationDegrees
        result = 31 * result + displayRotation
        result = 31 * result + (sensorToBufferValues?.contentHashCode() ?: 0)
        result = 31 * result + isFrontCamera.hashCode()
        return result
    }
}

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
    val totalRecognizedCount: Int = objects.size + textLines.size,
    val frameCoordinates: FrameCoordinateMetadata? = null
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
