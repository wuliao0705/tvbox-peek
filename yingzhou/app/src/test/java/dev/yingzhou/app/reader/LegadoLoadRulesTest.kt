package dev.yingzhou.app.reader

import dev.yingzhou.app.data.ContentKind
import dev.yingzhou.app.reader.legado.DiscoveryAction
import dev.yingzhou.app.reader.legado.LoginForm
import dev.yingzhou.app.reader.legado.SourceCompatRules
import org.junit.Assert.*
import org.junit.Test

class LegadoLoadRulesTest {
    @Test fun preloadWindowPriority() {
        assertEquals(listOf(6, 4, 7, 8), LegadoLoadRules.preloadWindow(5, 20))
        assertEquals(listOf(1, 2, 3), LegadoLoadRules.preloadWindow(0, 20))
        assertEquals(listOf(18), LegadoLoadRules.preloadWindow(19, 20))
        assertTrue(LegadoLoadRules.preloadWindow(0, 0).isEmpty())
    }

    @Test fun legadoPreloadIsSerialSoPanelsWinTheSourceGate() {
        assertEquals(1, LegadoLoadRules.concurrency("LEGADO", download = false))
        assertEquals(3, LegadoLoadRules.concurrency("LEGADO", download = true))
        assertEquals(3, LegadoLoadRules.concurrency("PYTHON", download = false))
    }

    @Test fun failureClassificationAndRetry() {
        assertEquals(LoadFailureKind.AUTH, LegadoLoadRules.classify("登录已过期"))
        assertEquals(LoadFailureKind.RATE_LIMIT, LegadoLoadRules.classify("请求频繁"))
        assertEquals(LoadFailureKind.PARSE_EMPTY, LegadoLoadRules.classify("源没有返回章节内容"))
        assertEquals(0, LegadoLoadRules.maxAutoRetries(LoadFailureKind.AUTH))
        assertEquals(2, LegadoLoadRules.maxAutoRetries(LoadFailureKind.NETWORK))
        assertTrue(LegadoLoadRules.backoffMillis(LoadFailureKind.RATE_LIMIT, 1) >
            LegadoLoadRules.backoffMillis(LoadFailureKind.NETWORK, 1))
    }

    @Test fun failoverPicksClosestLine() {
        assertEquals(1 to 5, LegadoLoadRules.failoverTarget(listOf(100, 98, 20), 0, 5))
        assertNull(LegadoLoadRules.failoverTarget(listOf(100), 0, 5))
        assertEquals(1 to 19, LegadoLoadRules.failoverTarget(listOf(100, 20), 0, 50))
    }

    @Test fun chapterLocate() {
        val titles = listOf("第一章 起", "第二章 承", "第十二章 转")
        assertEquals(2, LegadoLoadRules.locateChapter(titles, "12"))
        assertEquals(1, LegadoLoadRules.locateChapter(titles, "承"))
        assertEquals(-1, LegadoLoadRules.locateChapter(titles, "不存在的"))
    }

    @Test fun mediaKindPriority() {
        // 章节实际形态优先于书源标签
        assertEquals(ContentKind.IMAGES,
            SourceCompatRules.mediaKind("https://x.example/p1.jpg", bookSourceType = "0"))
        assertEquals(ContentKind.VIDEO,
            SourceCompatRules.mediaKind("https://x.example/a.m3u8", bookSourceType = "0"))
        assertEquals(ContentKind.TEXT,
            SourceCompatRules.mediaKind("novel://chapter", bookSourceType = "4"))
        // 无章节形态时标签兜底
        assertEquals(ContentKind.VIDEO,
            SourceCompatRules.mediaKind("https://x.example/chapter", bookSourceType = "1"))
        assertEquals(ContentKind.IMAGES,
            SourceCompatRules.mediaKind("https://x.example/chapter", bookSourceType = "2"))
    }

    @Test fun loginForms() {
        assertEquals(LoginForm.NONE, SourceCompatRules.loginForm(false, false, false, false))
        assertEquals(LoginForm.TOKEN_LOCALSTORAGE,
            SourceCompatRules.loginForm(false, false, false, true))
        assertEquals(LoginForm.MIXED, SourceCompatRules.loginForm(true, false, true, false))
        assertTrue(SourceCompatRules.loginRecoveryAdvice(LoginForm.TOKEN_LOCALSTORAGE)
            .contains("token"))
    }

    @Test fun discoveryAuthActionsLoginFirst() {
        val actions = SourceCompatRules.discoveryActions(
            "请登录后查看", hasLogin = true, searchable = true, hasCategories = true)
        assertEquals(DiscoveryAction.LOGIN, actions.first())
    }

    @Test fun memoryLruEvicts() {
        val cache = MemoryLruCache<String, String>(2, 100) { it.length.toLong() }
        cache.put("a", "1"); cache.put("b", "2"); cache.get("a"); cache.put("c", "3")
        assertTrue(cache.contains("a")); assertFalse(cache.contains("b"))
        assertTrue(cache.contains("c"))
    }
}
