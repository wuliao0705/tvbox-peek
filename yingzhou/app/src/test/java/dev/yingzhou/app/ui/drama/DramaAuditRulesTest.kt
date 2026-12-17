package dev.yingzhou.app.ui.drama

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DramaAuditRulesTest {
    @Test
    fun parseEpisodeNumberNormalizesFullWidthDigitsAndSpaces() {
        assertEquals(12, DramaAuditRules.parseEpisodeNumber("第　１２ 集"))
        assertEquals(7, DramaAuditRules.parseEpisodeNumber(" ７ "))
        assertEquals(12, DramaAuditRules.parseEpisodeNumber("第+12集"))
    }

    @Test
    fun parseEpisodeNumberRejectsInvalidAndExtremeValues() {
        assertNull(DramaAuditRules.parseEpisodeNumber(""))
        assertNull(DramaAuditRules.parseEpisodeNumber("第0集"))
        assertNull(DramaAuditRules.parseEpisodeNumber("－1集"))
        assertNull(DramaAuditRules.parseEpisodeNumber("1000001"))
        assertNull(DramaAuditRules.parseEpisodeNumber("999999999999999999999"))
    }

    @Test
    fun hasEpisodeGapIgnoresDuplicatesAndInvalidNumbers() {
        assertFalse(DramaAuditRules.hasEpisodeGap(listOf(1, 2, 2, 3, 0, -1)))
        assertTrue(DramaAuditRules.hasEpisodeGap(listOf(1, 3, 3)))
        assertTrue(DramaAuditRules.hasEpisodeGap(listOf(2, 3)))
        assertFalse(DramaAuditRules.hasEpisodeGap(emptyList()))
    }

    @Test
    fun completionRequiresExplicitPositiveStatus() {
        assertTrue(DramaAuditRules.isExplicitlyComplete(" 已完结 "))
        assertTrue(DramaAuditRules.isExplicitlyComplete("全剧终"))
        assertFalse(DramaAuditRules.isExplicitlyComplete("未完结"))
        assertFalse(DramaAuditRules.isExplicitlyComplete("更新中"))
        assertFalse(DramaAuditRules.isExplicitlyComplete(""))
    }

    @Test
    fun resumePositionResetsAtOrNearTheTail() {
        assertEquals(0L, DramaAuditRules.resumePosition(0L, 10_000L))
        assertEquals(0L, DramaAuditRules.resumePosition(10_000L, 10_000L))
        assertEquals(0L, DramaAuditRules.resumePosition(8_500L, 10_000L))
        assertEquals(0L, DramaAuditRules.resumePosition(8_501L, 10_000L))
        assertEquals(8_499L, DramaAuditRules.resumePosition(8_499L, 10_000L))
        assertEquals(1_000L, DramaAuditRules.resumePosition(1_000L, 0L))
    }

    @Test
    fun dedupeHistoryTokensKeepsNewestFirstAndDropsInvalidEntries() {
        val tooLong = "x".repeat(8_193)
        assertEquals(
            listOf("new", "old"),
            DramaAuditRules.dedupeHistoryTokens(listOf(" new ", "", "new", tooLong, "old"))
        )
    }

    @Test
    fun publicScriptAdmissionRequiresPublicSourceAndValidEntryPoints() {
        val validScript = """
            async def homeContent():
                pass
            def detailContent():
                pass
        """.trimIndent()

        assertTrue(DramaAuditRules.isPublicScriptAdmissible(validScript, true))
        assertFalse(DramaAuditRules.isPublicScriptAdmissible(validScript, false))
        assertFalse(DramaAuditRules.isPublicScriptAdmissible("", true))
        // home + player 亦可准入（详情或播放二选一，与 DramaDetailRules 同口径）
        assertTrue(
            DramaAuditRules.isPublicScriptAdmissible(
                "async def homeContent():\ndef playerContent():",
                true
            )
        )
        assertFalse(
            DramaAuditRules.isPublicScriptAdmissible(
                "hongguo decrypt\n$validScript",
                true
            )
        )
        assertFalse(
            DramaAuditRules.isPublicScriptAdmissible(
                "绕过会员付费墙\n$validScript",
                true
            )
        )
        assertFalse(
            DramaAuditRules.isPublicScriptAdmissible(
                "x".repeat(2_097_153),
                true
            )
        )
    }

    @Test
    fun paywallCopyRequestsLegalPrompt() {
        assertTrue(DramaAuditRules.requiresLegalPaywallPrompt("本集需要会员"))
        assertTrue(DramaAuditRules.requiresLegalPaywallPrompt("试看结束，请充值"))
        assertFalse(DramaAuditRules.requiresLegalPaywallPrompt("免费公开内容"))
        assertFalse(DramaAuditRules.requiresLegalPaywallPrompt(""))
    }

    @Test
    fun preloadBudgetHonorsRequestSessionAndPerCallCaps() {
        assertEquals(0L, DramaAuditRules.preloadBudgetBytes(-1L, 0L, 100L))
        assertEquals(0L, DramaAuditRules.preloadBudgetBytes(100L, 100L, 100L))
        assertEquals(50L, DramaAuditRules.preloadBudgetBytes(100L, 50L, 100L))
        assertEquals(
            8L * 1024L * 1024L,
            DramaAuditRules.preloadBudgetBytes(Long.MAX_VALUE, 0L, Long.MAX_VALUE)
        )
        assertEquals(0L, DramaAuditRules.preloadBudgetBytes(Long.MAX_VALUE, -1L, Long.MAX_VALUE))
    }

    @Test
    fun nextEpisodeAndOrientationRestoreRespectBoundaries() {
        assertEquals(1, DramaAuditRules.nextEpisodeIndex(0, 2))
        assertNull(DramaAuditRules.nextEpisodeIndex(1, 2))
        assertNull(DramaAuditRules.nextEpisodeIndex(-1, 2))
        assertEquals(
            4_000L,
            DramaAuditRules.orientationRestorePosition(4_000L, 10_000L, 11_000L)
        )
        assertEquals(
            0L,
            DramaAuditRules.orientationRestorePosition(9_000L, 10_000L, 11_000L)
        )
        assertEquals(
            0L,
            DramaAuditRules.orientationRestorePosition(4_000L, 10_000L, 4_500L)
        )
    }
}
