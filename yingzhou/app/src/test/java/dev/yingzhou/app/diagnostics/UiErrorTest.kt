package dev.yingzhou.app.diagnostics

import org.junit.Assert.*
import org.junit.Test
import java.net.SocketTimeoutException

// 统一错误模型单测（未本地运行，随打包跑全量）。
class UiErrorTest {
    @Test fun timeoutIsRetryableWithStableCode() {
        val e = UiErrors.fromThrowable(SocketTimeoutException(), "danmaku", "连不上弹幕服务")
        assertEquals("net.timeout", e.code)
        assertTrue(e.retryable)
        assertEquals(RetryScope.ALL, e.retryScope)
        assertEquals("重试", e.primaryActionLabel)
        assertTrue(e.traceId.startsWith("yz"))
    }

    @Test fun http403NotRetryableHttp503Retryable() {
        val forbidden = UiErrors.fromThrowable(
            RuntimeException("HTTP 403"), "search", "搜索失败")
        assertEquals("http.403", forbidden.code)
        assertFalse(forbidden.retryable)
        val unavailable = UiErrors.fromThrowable(
            RuntimeException("HTTP 503"), "search", "搜索失败")
        assertTrue(unavailable.retryable)
    }

    @Test fun partialRetriesOnlyFailed() {
        val e = UiErrors.fromThrowable(
            SocketTimeoutException(), "search", "部分来源没响应", partial = true)
        assertEquals(RetryScope.FAILED_ONLY, e.retryScope)
        assertEquals("重试失败部分", e.primaryActionLabel)
        assertEquals("2 个来源成功，1 个失败；成功的结果已在下面。",
            UiErrors.partialSummary(2, 1))
    }

    @Test fun permissionGoesToReconfigure() {
        val e = UiErrors.fromThrowable(SecurityException(), "plugin", "插件调用被拒")
        assertEquals("perm.denied", e.code)
        assertEquals(RetryScope.RECONFIGURE, e.retryScope)
        assertEquals("去配置", e.primaryActionLabel)
    }

    @Test fun bareMessageReplacedByFallback() {
        val e = UiErrors.fromMessage("加载失败", scope = "home",
            fallbackTitle = "片目没加载出来")
        assertEquals("片目没加载出来", e.title)
        val human = UiErrors.fromMessage("当前站源已失效，请重新选择",
            scope = "home", fallbackTitle = "片目没加载出来")
        assertEquals("当前站源已失效，请重新选择", human.title)
    }

    @Test fun fiveStatesNeverDowngradeSuccessToEmpty() {
        assertEquals(PageState.PARTIAL, UiErrors.pageState(false, 3, 1, 1))
        assertEquals(PageState.CONTENT, UiErrors.pageState(false, 3, 1, 0))
        assertEquals(PageState.ERROR, UiErrors.pageState(false, 0, 0, 2))
        assertEquals(PageState.EMPTY, UiErrors.pageState(false, 0, 1, 0))
        assertEquals(PageState.LOADING, UiErrors.pageState(true, 0, 0, 0))
        // 有旧内容刷新中不全屏转圈
        assertEquals(PageState.CONTENT, UiErrors.pageState(true, 3, 1, 0))
    }

    @Test fun loadingLabelShowsElapsedAfter8s() {
        assertEquals("正在搜索", UiErrors.loadingLabel("正在搜索", 3_000))
        assertTrue(UiErrors.loadingLabel("正在搜索", 9_500, "3/10").contains("已等待 9 秒"))
    }

    @Test fun retryGateSingleFlight() {
        val gate = RetryGate()
        assertTrue(gate.tryAcquire("search"))
        assertFalse(gate.tryAcquire("search"))
        assertTrue(gate.tryAcquire("live"))
        gate.release("search")
        assertTrue(gate.tryAcquire("search"))
    }

    @Test fun emptyKindsHaveDistinctActions() {
        val labels = EmptyKind.entries.map { it.actionLabel }
        assertEquals(labels.size, labels.distinct().size)
    }
}
