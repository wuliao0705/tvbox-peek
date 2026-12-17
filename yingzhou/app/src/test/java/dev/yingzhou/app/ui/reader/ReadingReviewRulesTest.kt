package dev.yingzhou.app.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * B组（详情/目录/登录/评论）纯规则回归：详情页评论入口显隐、
 * 互动面板页签、自定义按钮去重门控。
 */
class ReadingReviewRulesTest {
    private fun script(mode: String): String {
        val ctx = """{"mode":"$mode","bid":"1","cid":"2","pid":3}"""
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(ctx.toByteArray())
        return """fq3Tap("$token",java)"""
    }

    @Test fun detailKeepsOnlyBookAndCustomActions() {
        val rows = listOf(
            BookAction("书籍讨论", script("book")),
            BookAction("本章说", script("chapter")),
            BookAction("段评", script("paragraph")),
            BookAction("签到", "signIn()"),
        )
        assertEquals(listOf("书籍讨论", "签到"),
            detailVisibleActions(rows, bookReview = true, isVideo = false).map { it.title })
        // 源明确不支持书评 / 视频条目：书籍讨论隐藏，自定义入口保留。
        assertEquals(listOf("签到"),
            detailVisibleActions(rows, bookReview = false, isVideo = false).map { it.title })
        assertEquals(listOf("签到"),
            detailVisibleActions(rows, bookReview = true, isVideo = true).map { it.title })
        // 能力未知时保留源已给出的真实书籍讨论入口。
        assertEquals(listOf("书籍讨论", "签到"),
            detailVisibleActions(rows, bookReview = null, isVideo = false).map { it.title })
    }

    @Test fun interactionTabsOnlySupportedKinds() {
        assertEquals(listOf("本章说" to "chapter", "书籍讨论" to "book", "段评" to "paragraph"),
            interactionTabs(book = true, chapter = true, paragraph = true, rowKinds = emptySet()))
        assertEquals(listOf("段评" to "paragraph"),
            interactionTabs(book = false, chapter = false, paragraph = false,
                rowKinds = setOf("paragraph")))
        // 全不支持：单个页签承载不支持说明，不摆假页签。
        assertEquals(listOf("本章说" to "chapter"),
            interactionTabs(book = false, chapter = false, paragraph = false, rowKinds = emptySet()))
    }

    @Test fun customButtonVisibility() {
        // 已有书籍讨论入口时同类自定义按钮不重复。
        assertFalse(customButtonVisible("书评", true, true, true,
            isVideoOrDownload = false, hasDiscussionEntry = true))
        assertTrue(customButtonVisible("书评", true, false, false,
            isVideoOrDownload = false, hasDiscussionEntry = false))
        // 视频/下载不套评论；非评论按钮照常。
        assertFalse(customButtonVisible("段评", true, true, true,
            isVideoOrDownload = true, hasDiscussionEntry = false))
        assertTrue(customButtonVisible("每日签到", false, false, false,
            isVideoOrDownload = true, hasDiscussionEntry = false))
        // 能力不成立的层级隐藏。
        assertFalse(customButtonVisible("本章说", true, false, true,
            isVideoOrDownload = false, hasDiscussionEntry = false))
    }
}
