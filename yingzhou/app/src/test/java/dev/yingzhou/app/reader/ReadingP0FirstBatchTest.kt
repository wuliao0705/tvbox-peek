package dev.yingzhou.app.reader

import dev.yingzhou.app.reader.legado.SourceCapability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** F组第一批止血：checkKeyWord层级、enabled双轨、详情/目录双状态机、分页预算同源。 */
class ReadingP0FirstBatchTest {

    @Test fun checkKeyWordReadsRuleSearchLevelFirst() {
        assertEquals("斗破苍穹", SourceCapability.checkKeyWord(
            """{"ruleSearch":{"checkKeyWord":"斗破苍穹"},"checkKeyWord":"顶层词"}"""))
        // ruleSearch 为 JSON 字符串形态同样读得到。
        assertEquals("凡人修仙传", SourceCapability.checkKeyWord(
            """{"ruleSearch":"{\"checkKeyWord\":\"凡人修仙传\"}"}"""))
        // 只有顶层时兼容兜底；都没有返回空串由校验入口用缺省词。
        assertEquals("旧词", SourceCapability.checkKeyWord("""{"checkKeyWord":"旧词"}"""))
        assertEquals("", SourceCapability.checkKeyWord("""{"ruleSearch":{"bookList":"x"}}"""))
        assertEquals("", SourceCapability.checkKeyWord(null))
    }

    @Test fun declaredEnabledParsesAllForms() {
        assertTrue(SourceCapability.declaredEnabled("""{"bookSourceName":"a"}"""))
        assertTrue(SourceCapability.declaredEnabled("""{"enabled":true}"""))
        assertFalse(SourceCapability.declaredEnabled("""{"enabled":false}"""))
        assertFalse(SourceCapability.declaredEnabled("""{"enabled":"false"}"""))
        assertFalse(SourceCapability.declaredEnabled("""{"enabled":0}"""))
        assertTrue(SourceCapability.declaredEnabled(null))
        assertTrue(SourceCapability.declaredEnabled("{oops"))
    }

    @Test fun tocFailureDoesNotKillDetail() {
        // 目录失败无缓存：目录 ERROR 可独立重试，详情仍 READY。
        assertEquals(DetailLoadState.ERROR,
            DetailTocStateRules.tocState(false, 0, "目录挂了", hasCachedToc = false))
        assertTrue(DetailTocStateRules.tocRetryVisible(DetailLoadState.ERROR))
        assertEquals(DetailLoadState.READY,
            DetailTocStateRules.detailState(false, hasDetail = true, detailError = ""))
        // 有缓存目录时刷新失败仍 READY（显示已保存目录）。
        assertEquals(DetailLoadState.READY,
            DetailTocStateRules.tocState(false, 120, "刷新失败", hasCachedToc = true))
        assertEquals(DetailLoadState.LOADING,
            DetailTocStateRules.tocState(true, 0, "", hasCachedToc = false))
        assertEquals(DetailLoadState.EMPTY,
            DetailTocStateRules.tocState(false, 0, "", hasCachedToc = false))
        // 代次不符的迟到结果丢弃。
        assertTrue(DetailTocStateRules.accept(3, 3))
        assertFalse(DetailTocStateRules.accept(2, 3))
    }

    @Test fun marginBudgetSameSourceAndLandscapeWider() {
        assertEquals(14f, TextPagination.marginDp(320f, false, 0f), 0.01f)
        assertEquals(22f, TextPagination.marginDp(412f, false, 0f), 0.01f)
        // 竖屏大屏 800dp：(800-670)/2=65；横屏 800dp 未超 960 上限取 32，不再窄栏。
        assertEquals(65f, TextPagination.marginDp(800f, false, 0f), 0.01f)
        assertEquals(32f, TextPagination.marginDp(800f, true, 0f), 0.01f)
        // 横屏 1280dp：(1280-960)/2=160。
        assertEquals(160f, TextPagination.marginDp(1280f, true, 0f), 0.01f)
        // 用户附加边距叠加且不低于 6。
        assertEquals(30f, TextPagination.marginDp(412f, false, 8f), 0.01f)
        assertEquals(6f, TextPagination.marginDp(412f, false, -30f), 0.01f)
        assertEquals(34, TextPagination.FOLIO_DP)
    }
}
