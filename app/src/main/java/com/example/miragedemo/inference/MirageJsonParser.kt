package com.example.miragedemo.inference

import com.example.miragedemo.model.MirageFormFieldResult
import com.example.miragedemo.model.MirageInferenceResult
import com.example.miragedemo.model.MirageObject
import com.example.miragedemo.model.MirageRegion
import com.example.miragedemo.model.MirageRelation
import com.example.miragedemo.model.MirageTextLine
import com.example.miragedemo.model.NormalizedBox
import com.example.miragedemo.model.NormalizedPoint
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Parses raw JSON emitted by Mirage (`cactus_describe`) into strongly typed [MirageInferenceResult].
 *
 * Handles known Mirage engine nuances:
 * - Occasional non-standard `-nan` / `nan` tokens in detection scores -> sanitized to `null`.
 * - Single-ring `[x1, y1, ...]` vs multi-ring `[[x1, y1, ...], ...]` polygon masks vs RLE dicts.
 * - Dynamic open-vocabulary attribute maps in `scene` and `objects[i].description`.
 * - Merging an optional second `{"form": ...}` decision pass with the primary perception pass.
 */
object MirageJsonParser {

    private val lenientJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    // Matches bare -nan / nan / NaN float tokens outside JSON string values (after ':' or ',' or '[')
    private val bareNanRegex = Regex("""(?<=[:,\[\s])-?(?:nan|NaN|Infinity|inf)(?=[,\]\}\s])""")

    fun sanitizeRawJson(raw: String): String {
        if (raw.isBlank()) return "{}"
        return bareNanRegex.replace(raw, "null")
    }

    fun parse(
        describeJson: String,
        formJson: String? = null,
        frameWidth: Int = 0,
        frameHeight: Int = 0,
        latencyMs: Long = 0L,
        isSimulatedFallback: Boolean = false
    ): MirageInferenceResult {
        val sanitizedDescribe = sanitizeRawJson(describeJson)
        val root = runCatching {
            lenientJson.parseToJsonElement(sanitizedDescribe) as? JsonObject
        }.getOrNull() ?: JsonObject(emptyMap())

        val scene = (root["scene"] as? JsonObject)?.toFlatStringMap().orEmpty()

        val objects = (root["objects"] as? JsonArray)
            ?.mapIndexedNotNull { idx, elem -> parseObject(idx, elem as? JsonObject) }
            .orEmpty()

        val regions = (root["regions"] as? JsonArray)
            ?.mapNotNull { elem -> parseRegion(elem as? JsonObject) }
            .orEmpty()

        val textLines = (root["text"] as? JsonArray)
            ?.mapIndexedNotNull { idx, elem -> parseTextLine(idx, elem as? JsonObject) }
            .orEmpty()

        val relations = (root["relations"] as? JsonArray)
            ?.mapNotNull { elem -> parseRelation(elem as? JsonObject) }
            .orEmpty()

        val events = (root["events"] as? JsonArray)
            ?.mapNotNull { elem -> elem.toReadableEventString() }
            .orEmpty()

        val reasoning = (root["reasoning"] as? JsonPrimitive)?.contentOrNull
            ?.takeIf { it.isNotBlank() }

        // Parse form results from either the primary JSON or the dedicated form pass
        val primaryFormObj = root["form"] as? JsonObject
        val secondaryFormObj = formJson?.let { rawForm ->
            val sanitizedForm = sanitizeRawJson(rawForm)
            val parsed = runCatching {
                lenientJson.parseToJsonElement(sanitizedForm) as? JsonObject
            }.getOrNull()
            (parsed?.get("form") as? JsonObject) ?: parsed
        }
        val effectiveFormObj = secondaryFormObj ?: primaryFormObj
        val formResults = effectiveFormObj?.let { parseFormResults(it) }.orEmpty()

        val combinedRawJson = if (formJson != null && secondaryFormObj != null && primaryFormObj == null) {
            val mergedMap = root.toMutableMap()
            mergedMap["form"] = secondaryFormObj
            JsonObject(mergedMap).toString()
        } else {
            sanitizedDescribe
        }

        return MirageInferenceResult(
            scene = scene,
            objects = objects,
            regions = regions,
            textLines = textLines,
            relations = relations,
            events = events,
            reasoning = reasoning,
            formResults = formResults,
            rawJson = combinedRawJson,
            frameWidth = frameWidth,
            frameHeight = frameHeight,
            latencyMs = latencyMs,
            isSimulatedFallback = isSimulatedFallback
        )
    }

    private fun parseObject(index: Int, obj: JsonObject?): MirageObject? {
        if (obj == null) return null
        val entityId = (obj["id"] as? JsonPrimitive)?.intOrNull
        val name = (obj["name"] as? JsonPrimitive)?.contentOrNull
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: entityId?.let { "object_$it" }
            ?: "object_${index + 1}"

        val bbox = parseBox(obj["bbox"] as? JsonArray)
        val score = (obj["score"] as? JsonPrimitive)?.floatOrNull?.takeIf { it.isFinite() }
        val position = (obj["position"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        val attributes = when (val desc = obj["description"]) {
            is JsonObject -> desc.toFlatStringMap()
            is JsonPrimitive -> desc.contentOrNull?.takeIf { it.isNotBlank() }
                ?.let { mapOf("detail" to it) }.orEmpty()
            else -> emptyMap()
        }

        val maskElem = obj["mask"]
        val hasRleMask = maskElem is JsonObject
        val polygonRings = parseMaskRings(maskElem)

        val point = parsePoint(obj["point"] as? JsonArray)
        val count = (obj["count"] as? JsonPrimitive)?.intOrNull

        return MirageObject(
            instanceIndex = index,
            entityId = entityId,
            name = name,
            bbox = bbox,
            score = score,
            position = position,
            attributes = attributes,
            polygonRings = polygonRings,
            hasRleBitmapMask = hasRleMask,
            point = point,
            count = count
        )
    }

    private fun parseRegion(obj: JsonObject?): MirageRegion? {
        if (obj == null) return null
        val name = (obj["name"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: return null
        val id = (obj["id"] as? JsonPrimitive)?.intOrNull
        val pos = (obj["position"] as? JsonPrimitive)?.contentOrNull
        val attrs = (obj["description"] as? JsonObject)?.toFlatStringMap().orEmpty()
        return MirageRegion(entityId = id, name = name, position = pos, attributes = attrs)
    }

    private fun parseTextLine(index: Int, obj: JsonObject?): MirageTextLine? {
        if (obj == null) return null
        val text = ((obj["string"] as? JsonPrimitive)?.contentOrNull
            ?: (obj["text"] as? JsonPrimitive)?.contentOrNull)
            ?.takeIf { it.isNotEmpty() }
            ?: return null
        val bbox = parseBox(obj["bbox"] as? JsonArray)
        val score = (obj["score"] as? JsonPrimitive)?.floatOrNull?.takeIf { it.isFinite() }
        return MirageTextLine(
            index = index,
            text = text,
            bbox = bbox,
            score = score
        )
    }

    private fun parseRelation(obj: JsonObject?): MirageRelation? {
        if (obj == null) return null
        val subject = (obj["subject"] as? JsonPrimitive)?.intOrNull ?: return null
        val predicate = (obj["predicate"] as? JsonPrimitive)?.contentOrNull
            ?.takeIf { it.isNotBlank() } ?: return null
        val target = (obj["object"] as? JsonPrimitive)?.intOrNull ?: return null
        return MirageRelation(subjectId = subject, predicate = predicate, objectId = target)
    }

    private fun parseFormResults(formObj: JsonObject): List<MirageFormFieldResult> {
        return formObj.entries.mapNotNull { (fieldName, valueElem) ->
            when (valueElem) {
                is JsonObject -> {
                    val rawVal = valueElem["value"]
                    val selected = when (rawVal) {
                        null, is JsonNull -> null
                        is JsonPrimitive -> rawVal.contentOrNull?.takeIf { it != "-" }
                        else -> rawVal.toString()
                    }
                    val probsObj = valueElem["probabilities"] as? JsonObject
                    val probs = probsObj?.entries?.mapNotNull { (choice, probElem) ->
                        val p = (probElem as? JsonPrimitive)?.floatOrNull
                        if (p != null && p.isFinite()) choice to p else null
                    }?.toMap().orEmpty()
                    val box = parseBox(valueElem["bbox"] as? JsonArray)
                    MirageFormFieldResult(
                        fieldName = fieldName,
                        selectedValue = selected,
                        probabilities = probs,
                        sourceBox = box
                    )
                }

                is JsonPrimitive -> MirageFormFieldResult(
                    fieldName = fieldName,
                    selectedValue = if (valueElem is JsonNull) null else valueElem.contentOrNull
                )

                else -> null
            }
        }
    }

    private fun parseBox(arr: JsonArray?): NormalizedBox? {
        if (arr == null || arr.size < 4) return null
        val x1 = (arr[0] as? JsonPrimitive)?.floatOrNull ?: return null
        val y1 = (arr[1] as? JsonPrimitive)?.floatOrNull ?: return null
        val x2 = (arr[2] as? JsonPrimitive)?.floatOrNull ?: return null
        val y2 = (arr[3] as? JsonPrimitive)?.floatOrNull ?: return null
        val box = NormalizedBox(
            x1 = x1.coerceIn(0f, 1000f),
            y1 = y1.coerceIn(0f, 1000f),
            x2 = x2.coerceIn(0f, 1000f),
            y2 = y2.coerceIn(0f, 1000f)
        )
        return box.takeIf { it.isValid }
    }

    private fun parsePoint(arr: JsonArray?): NormalizedPoint? {
        if (arr == null || arr.size < 2) return null
        val x = (arr[0] as? JsonPrimitive)?.floatOrNull ?: return null
        val y = (arr[1] as? JsonPrimitive)?.floatOrNull ?: return null
        return NormalizedPoint(x.coerceIn(0f, 1000f), y.coerceIn(0f, 1000f))
    }

    private fun parseMaskRings(maskElem: JsonElement?): List<List<NormalizedPoint>> {
        val arr = maskElem as? JsonArray ?: return emptyList()
        if (arr.isEmpty()) return emptyList()

        // Case 1: Single flat ring [x1, y1, x2, y2, ...] (used by mask_format="largest"/"merged")
        if (arr[0] is JsonPrimitive) {
            val ring = parseCoordinateList(arr)
            return if (ring.size >= 3) listOf(ring) else emptyList()
        }

        // Case 2: Nested list of rings [[x1, y1, ...], [x1, y1, ...]] (used by mask_format="polygons")
        return arr.mapNotNull { sub ->
            val ring = (sub as? JsonArray)?.let { parseCoordinateList(it) }
            ring?.takeIf { it.size >= 3 }
        }
    }

    private fun parseCoordinateList(coords: JsonArray): List<NormalizedPoint> {
        val points = ArrayList<NormalizedPoint>(coords.size / 2)
        var i = 0
        while (i + 1 < coords.size) {
            val x = (coords[i] as? JsonPrimitive)?.floatOrNull
            val y = (coords[i + 1] as? JsonPrimitive)?.floatOrNull
            if (x != null && y != null && x.isFinite() && y.isFinite()) {
                points.add(NormalizedPoint(x.coerceIn(0f, 1000f), y.coerceIn(0f, 1000f)))
            }
            i += 2
        }
        return points
    }

    private fun JsonObject.toFlatStringMap(): Map<String, String> {
        val out = LinkedHashMap<String, String>(size)
        for ((k, v) in entries) {
            val str = when (v) {
                is JsonNull -> null
                is JsonPrimitive -> v.contentOrNull
                else -> v.toString()
            }
            if (!str.isNullOrBlank()) {
                out[k] = str
            }
        }
        return out
    }

    private fun JsonElement.toReadableEventString(): String? {
        return when (this) {
            is JsonPrimitive -> contentOrNull?.takeIf { it.isNotBlank() }
            is JsonObject -> entries.joinToString(", ") { "${it.key}: ${(it.value as? JsonPrimitive)?.contentOrNull ?: it.value}" }
                .takeIf { it.isNotBlank() }
            else -> null
        }
    }
}
