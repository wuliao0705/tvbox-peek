package dev.yingzhou.app.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchMergeRulesTest {
    private fun hit(source: String, id: String, name: String, author: String = "", richness: Int = 0) =
        SearchHit(source, "源$source", id, name, author, richness, "$source/$id")

    @Test fun sameBookAcrossSourcesMergesWithCount() {
        val merged = mergeSearchHits(listOf(
            hit("a", "1", "《斗破苍穹》", "天蚕土豆"),
            hit("b", "9", "斗破苍穹", "天蚕 土豆"),
            hit("c", "2", "武动乾坤", "天蚕土豆"),
        ))
        assertEquals(2, merged.size)
        assertEquals(2, merged[0].sourceCount)
        assertEquals("2 个来源", merged[0].sourceCountLabel)
        assertEquals(listOf("源a", "源b"), merged[0].sourceNames)
        assertEquals(1, merged[1].sourceCount)
        assertEquals("", merged[1].sourceCountLabel)
    }

    @Test fun sameNameDifferentAuthorDoesNotMerge() {
        val merged = mergeSearchHits(listOf(
            hit("a", "1", "同名书", "作者甲"),
            hit("b", "2", "同名书", "作者乙"),
        ))
        assertEquals(2, merged.size)
    }

    @Test fun sameSourceDuplicateIdDeduped() {
        val merged = mergeSearchHits(listOf(
            hit("a", "1", "书", "甲"), hit("a", "1", "书", "甲"), hit("a", "2", "书", "甲"),
        ))
        assertEquals(1, merged.size)
        assertEquals(2, merged[0].hits.size)
        assertEquals(1, merged[0].sourceCount)
    }

    @Test fun primaryIsRichestAndFirst() {
        val merged = mergeSearchHits(listOf(
            hit("a", "1", "书", "甲", richness = 1),
            hit("b", "2", "书", "甲", richness = 5),
        ))
        assertEquals("b/2", merged[0].primary.payload)
        assertEquals("b/2", merged[0].hits.first().payload)
    }

    @Test fun blankNameOrIdNeverMerges() {
        val merged = mergeSearchHits(listOf(
            hit("a", "1", ""), hit("b", "2", ""), hit("c", "", "书"),
        ))
        assertEquals(2, merged.size)
    }

    @Test fun blankAuthorMergesIntoUniqueAuthorGroup() {
        val merged = mergeSearchHits(listOf(
            hit("a", "1", "斗破苍穹", "天蚕土豆"),
            hit("b", "2", "《斗破苍穹》", ""),
            hit("c", "3", "斗破苍穹", "  "),
        ))
        assertEquals(1, merged.size)
        assertEquals(3, merged[0].sourceCount)
    }

    @Test fun blankAuthorStaysSeparateWhenAuthorsConflict() {
        val merged = mergeSearchHits(listOf(
            hit("a", "1", "同名书", "作者甲"),
            hit("b", "2", "同名书", "作者乙"),
            hit("c", "3", "同名书", ""),
        ))
        assertEquals(3, merged.size)
    }

    @Test fun groupOrderIsFirstAppearance() {
        val merged = mergeSearchHits(listOf(
            hit("a", "1", "乙书", "甲"), hit("b", "2", "甲书", "甲"), hit("c", "3", "乙书", "甲"),
        ))
        assertEquals(listOf("乙书", "甲书"), merged.map { it.primary.name })
    }
}
