package com.example.miragedemo.inference

import com.example.miragedemo.model.MirageInferenceResult
import com.example.miragedemo.model.MirageObject
import com.example.miragedemo.model.MirageTextLine

/**
 * Filters a [MirageInferenceResult] down to the highest-[topN] recognized items ranked by
 * confidence (`score` descending) so bounding box overlays stay clean and readable.
 *
 * - Ranks recognized objects and OCR text regions by confidence score descending
 *   (items with finite scores always rank ahead of unscored items; ties preserve original order).
 * - Keeps only the highest `N` recognized items overall, sorted by confidence descending.
 * - Prunes scene-graph `relations` whose subject or target entity was filtered out.
 */
object MirageResultFilter {

    private sealed interface RankedCandidate {
        val scoreOrNegative: Float
        val originalOrder: Int

        data class ObjectItem(
            val obj: MirageObject,
            override val scoreOrNegative: Float,
            override val originalOrder: Int
        ) : RankedCandidate

        data class TextItem(
            val line: MirageTextLine,
            override val scoreOrNegative: Float,
            override val originalOrder: Int
        ) : RankedCandidate
    }

    fun filterTopNByConfidence(
        result: MirageInferenceResult,
        topN: Int
    ): MirageInferenceResult {
        val clampedLimit = topN.coerceAtLeast(1)
        val totalBefore = result.objects.size + result.textLines.size
        if (totalBefore == 0) {
            return result.copy(totalRecognizedCount = 0)
        }

        val candidates = ArrayList<RankedCandidate>(totalBefore)
        result.objects.forEachIndexed { idx, obj ->
            val score = obj.score?.takeIf { it.isFinite() } ?: -1f
            candidates.add(RankedCandidate.ObjectItem(obj, score, idx))
        }
        val offset = result.objects.size
        result.textLines.forEachIndexed { idx, line ->
            val score = line.score?.takeIf { it.isFinite() } ?: -1f
            candidates.add(RankedCandidate.TextItem(line, score, offset + idx))
        }

        val topCandidates = candidates
            .sortedWith(
                compareByDescending<RankedCandidate> { it.scoreOrNegative }
                    .thenBy { it.originalOrder }
            )
            .take(clampedLimit)

        val keptObjects = topCandidates
            .filterIsInstance<RankedCandidate.ObjectItem>()
            .map { it.obj }

        val keptTextLines = topCandidates
            .filterIsInstance<RankedCandidate.TextItem>()
            .map { it.line }

        val keptEntityIds = keptObjects.mapNotNullTo(HashSet()) { it.entityId }
        val keptRelations = if (result.relations.isEmpty()) {
            emptyList()
        } else {
            result.relations.filter { rel ->
                rel.subjectId in keptEntityIds && rel.objectId in keptEntityIds
            }
        }

        return result.copy(
            objects = keptObjects,
            textLines = keptTextLines,
            relations = keptRelations,
            totalRecognizedCount = totalBefore
        )
    }
}
