package com.example.miragedemo.inference

import com.example.miragedemo.model.MirageInferenceResult
import com.example.miragedemo.model.MirageObject
import com.example.miragedemo.model.MirageRelation
import com.example.miragedemo.model.MirageTextLine
import com.example.miragedemo.model.NormalizedBox
import org.junit.Assert.assertEquals
import org.junit.Test

class MirageResultFilterTest {

    @Test
    fun `keeps highest N recognized items sorted by descending confidence and prunes dangling relations`() {
        val box = NormalizedBox(10f, 10f, 200f, 200f)
        val raw = MirageInferenceResult(
            objects = listOf(
                MirageObject(0, entityId = 1, name = "low_conf_wall", bbox = box, score = 0.31f, position = null),
                MirageObject(1, entityId = 2, name = "coffee_mug", bbox = box, score = 0.92f, position = null),
                MirageObject(2, entityId = 3, name = "unscored_bg", bbox = box, score = null, position = null),
                MirageObject(3, entityId = 4, name = "laptop", bbox = box, score = 0.84f, position = null),
                MirageObject(4, entityId = 5, name = "table", bbox = box, score = 0.61f, position = null)
            ),
            textLines = listOf(
                MirageTextLine(0, text = "STOP", bbox = box, score = 0.88f),
                MirageTextLine(1, text = "faint", bbox = box, score = 0.29f)
            ),
            relations = listOf(
                MirageRelation(subjectId = 2, predicate = "next_to", objectId = 4), // both kept in top 3
                MirageRelation(subjectId = 2, predicate = "on", objectId = 5)       // entity 5 pruned in top 3
            )
        )

        val top3 = MirageResultFilter.filterTopNByConfidence(raw, topN = 3)

        // Total recognized before filtering = 5 objects + 2 text lines = 7
        assertEquals(7, top3.totalRecognizedCount)
        // Top 3 overall by score: coffee_mug (0.92), OCR "STOP" (0.88), laptop (0.84)
        assertEquals(listOf("coffee_mug", "laptop"), top3.objects.map { it.name })
        assertEquals(listOf("STOP"), top3.textLines.map { it.text })
        // Only relation between kept entities (#2 and #4) remains
        assertEquals(1, top3.relations.size)
        assertEquals("next_to", top3.relations[0].predicate)
    }

    @Test
    fun `unscored items sort after scored items and ties preserve original order`() {
        val raw = MirageInferenceResult(
            objects = listOf(
                MirageObject(0, entityId = 1, name = "unscored_first", bbox = null, score = null, position = null),
                MirageObject(1, entityId = 2, name = "tie_a", bbox = null, score = 0.75f, position = null),
                MirageObject(2, entityId = 3, name = "tie_b", bbox = null, score = 0.75f, position = null)
            )
        )

        val top2 = MirageResultFilter.filterTopNByConfidence(raw, topN = 2)
        assertEquals(listOf("tie_a", "tie_b"), top2.objects.map { it.name })
    }
}
