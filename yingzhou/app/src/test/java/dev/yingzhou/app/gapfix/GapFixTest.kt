package dev.yingzhou.app.gapfix

import dev.yingzhou.app.data.LibraryStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GapFixTest {

    // ---- BackupGuard ----
    @Test fun `备份版本过高或缺失拒绝`() {
        assertTrue(BackupGuard.checkText(100, 0, 1) is BackupGuard.Verdict.Reject)
        assertTrue(BackupGuard.checkText(100, 2, 1) is BackupGuard.Verdict.Reject)
        assertEquals(BackupGuard.Verdict.Ok, BackupGuard.checkText(100, 1, 1))
        assertTrue(BackupGuard.checkText(BackupGuard.MAX_TEXT_CHARS + 1, 1, 1)
            is BackupGuard.Verdict.Reject)
    }

    @Test fun `备份字段与时间钳制`() {
        assertEquals(BackupGuard.MAX_FIELD_CHARS, BackupGuard.field("x".repeat(5000)).length)
        assertEquals(0, BackupGuard.index(-3))
        assertEquals(100L, BackupGuard.position(999, 100))
        assertEquals(0L, BackupGuard.position(-5, 100))
        val now = 1_000_000L
        assertEquals(now, BackupGuard.timestamp(now + 86_400_000, now))
        assertEquals(now - 1000, BackupGuard.timestamp(now - 1000, now))
        assertEquals(0L, BackupGuard.timestamp(-1, now))
    }

    // ---- RetryPolicy ----
    @Test fun `不可重试失败不重试`() {
        assertFalse(RetryPolicy.decide(RetryPolicy.Failure.HTTP_4XX, 1).retry)
        assertFalse(RetryPolicy.decide(RetryPolicy.Failure.HTTP_401_403, 1).retry)
        assertFalse(RetryPolicy.decide(RetryPolicy.Failure.TLS, 1).retry)
        assertFalse(RetryPolicy.decide(RetryPolicy.Failure.CANCELLED, 1).retry)
        assertFalse(RetryPolicy.decide(RetryPolicy.Failure.TIMEOUT, RetryPolicy.MAX_ATTEMPTS).retry)
    }

    @Test fun `弱网退避递增且尊重RetryAfter`() {
        val d1 = RetryPolicy.decide(RetryPolicy.Failure.TIMEOUT, 1, seed = 42)
        val d2 = RetryPolicy.decide(RetryPolicy.Failure.TIMEOUT, 2, seed = 42)
        assertTrue(d1.retry && d2.retry)
        assertTrue(d2.delayMs > d1.delayMs)
        assertTrue(d1.delayMs in 800..1200)
        assertEquals(5000L, RetryPolicy.decide(RetryPolicy.Failure.HTTP_429, 1, retryAfterMs = 5000).delayMs)
        assertEquals(RetryPolicy.Failure.HTTP_5XX, RetryPolicy.fromHttpCode(503))
        assertEquals(RetryPolicy.Failure.HTTP_401_403, RetryPolicy.fromHttpCode(403))
    }

    // ---- CacheBudget ----
    @Test fun `存储危急全清可重建缓存并警告`() {
        val sizes = mapOf(CacheBudget.Category.IMAGE to 300L, CacheBudget.Category.EPG to 50L)
        val plan = CacheBudget.plan(freeBytes = 10L * 1024 * 1024, sizes = sizes)
        assertEquals(CacheBudget.Pressure.CRITICAL, plan.pressure)
        assertTrue(plan.warnUser)
        assertEquals(350L, plan.steps.sumOf { it.second })
        assertEquals(CacheBudget.Category.IMAGE, plan.steps.first().first)
    }

    @Test fun `空间充足且未超软上限不清`() {
        val plan = CacheBudget.plan(
            freeBytes = 10L * 1024 * 1024 * 1024,
            sizes = mapOf(CacheBudget.Category.IMAGE to 100L * 1024 * 1024),
        )
        assertEquals(0L, plan.targetFreeBytes)
        assertTrue(plan.steps.isEmpty())
        assertFalse(CacheBudget.canWrite(5L * 1024 * 1024, 1024))
    }

    // ---- DataSaverPolicy ----
    @Test fun `漫游最严计量省流WiFi全开`() {
        assertEquals(DataSaverPolicy.Level.STRICT,
            DataSaverPolicy.level(DataSaverPolicy.Env(metered = true, roaming = true)))
        val saver = DataSaverPolicy.decide(DataSaverPolicy.Env(metered = true))
        assertFalse(saver.prefetchPosters)
        assertTrue(saver.prefetchChapters)
        assertFalse(saver.backgroundRefresh)
        val full = DataSaverPolicy.decide(DataSaverPolicy.Env(metered = false))
        assertTrue(full.prefetchNextEpisode && full.autoplayDrama)
        // 充电时低电量不收敛
        assertEquals(DataSaverPolicy.Level.FULL, DataSaverPolicy.level(
            DataSaverPolicy.Env(metered = false, batteryPercent = 10, charging = true)))
    }

    // ---- LibraryMerge ----
    @Test fun `历史合并不倒退不重复`() {
        val local = listOf(LibraryStore.HistoryEntry(
            sourceId = "a", vodId = "1", positionMs = 500, updatedAt = 200))
        val incoming = listOf(
            LibraryStore.HistoryEntry(sourceId = "a", vodId = "1", positionMs = 100, updatedAt = 100),
            LibraryStore.HistoryEntry(sourceId = "b", vodId = "1", positionMs = 0, updatedAt = 300),
            LibraryStore.HistoryEntry(sourceId = "a", vodId = "", updatedAt = 400),
        )
        val merged = LibraryMerge.mergeHistory(local, incoming)
        assertEquals(2, merged.size)
        assertEquals(500L, merged.first { it.sourceId == "a" }.positionMs)
        assertEquals("b", merged.first().sourceId)
    }

    @Test fun `收藏合并保留最早收藏时间`() {
        val local = listOf(LibraryStore.FavoriteEntry(sourceId = "a", vodId = "1", createdAt = 500))
        val incoming = listOf(LibraryStore.FavoriteEntry(sourceId = "a", vodId = "1", createdAt = 100))
        val merged = LibraryMerge.mergeFavorites(local, incoming)
        assertEquals(1, merged.size)
        assertEquals(100L, merged[0].createdAt)
    }

    // ---- SearchRank ----
    @Test fun `搜索归一去重排序`() {
        assertEquals(SearchRank.normalizeKey("庆余年 第二季（2024）"),
            SearchRank.normalizeKey("庆余年"))
        assertEquals(SearchRank.normalizeKey("ＡＢＣ： 剧场版"), "abc剧场版")
        val hits = listOf(
            SearchRank.Hit("庆余年第二季", "s1", "1", year = 2024, hasPoster = true),
            SearchRank.Hit("庆余年", "s2", "2"),
            SearchRank.Hit("无关推荐", "s1", "3"),
            SearchRank.Hit("庆余年外传", "s3", "4"),
        )
        val ranked = SearchRank.rank("庆余年", hits)
        assertEquals(2, ranked.size)
        assertEquals(2, ranked.first().sourceCount)
        assertTrue(ranked.first().score > ranked.last().score)
    }

    // ---- CrashLoopGuard ----
    @Test fun `十分钟崩三次进安全模式`() {
        val now = 10_000_000L
        val crashes = listOf(now - 1000, now - 2000, now - 3000)
        assertTrue(CrashLoopGuard.decide(crashes, now).safeMode)
        assertFalse(CrashLoopGuard.decide(crashes.drop(1), now).safeMode)
        // 成功启动之后的旧崩溃不计
        assertFalse(CrashLoopGuard.decide(crashes, now, lastSuccessfulStartAt = now - 500).safeMode)
        // 未来时间戳忽略
        assertFalse(CrashLoopGuard.decide(listOf(now + 9999, now + 8888, now + 7777), now).safeMode)
        assertEquals(CrashLoopGuard.KEEP, CrashLoopGuard.record((1L..30L).toList(), 31).size)
    }

    // ---- LoginHealth ----
    @Test fun `登录态分类`() {
        val now = 10_000_000_000L
        assertEquals(LoginHealth.State.NOT_LOGGED_IN,
            LoginHealth.decide(LoginHealth.Input(false, now = now)).state)
        assertEquals(LoginHealth.State.KICKED,
            LoginHealth.decide(LoginHealth.Input(true, lastUnauthorized = true, now = now)).state)
        assertEquals(LoginHealth.State.EXPIRED,
            LoginHealth.decide(LoginHealth.Input(true, expiresAt = now - 1, now = now)).state)
        val soon = LoginHealth.decide(LoginHealth.Input(
            true, expiresAt = now + 3600_000, lastVerifiedAt = now, now = now))
        assertEquals(LoginHealth.State.EXPIRING_SOON, soon.state)
        assertFalse(soon.probeSilently)
        val healthy = LoginHealth.decide(LoginHealth.Input(true, now = now))
        assertEquals(LoginHealth.State.HEALTHY, healthy.state)
        assertTrue(healthy.probeSilently)
        assertTrue(LoginHealth.anyExpired(listOf(0, now - 1), now))
        assertFalse(LoginHealth.anyExpired(listOf(0, now + 1), now))
    }

    // ---- ContentState ----
    @Test fun `刷新失败保留旧内容不白屏`() {
        val stale = ContentState.decide(ContentState.Input(
            loading = false, itemCount = 20, hasError = true, everLoaded = true))
        assertEquals(ContentState.Ui.CONTENT_STALE, stale.ui)
        assertTrue(stale.showBanner)
        val err = ContentState.decide(ContentState.Input(false, 0, hasError = true))
        assertEquals(ContentState.Ui.ERROR, err.ui)
        assertTrue(err.showActions)
        val empty = ContentState.decide(ContentState.Input(false, 0, hasError = false, everLoaded = true))
        assertEquals(ContentState.Ui.EMPTY, empty.ui)
        assertTrue(empty.showActions)
        assertEquals(ContentState.Ui.LOADING,
            ContentState.decide(ContentState.Input(true, 0, hasError = false)).ui)
    }

    // ---- A11yPolicy ----
    @Test fun `对比度与大字体分桶`() {
        assertTrue(A11yPolicy.contrastRatio(0x000000, 0xFFFFFF) > 20.0)
        assertTrue(A11yPolicy.isReadable(0x000000, 0xFFFFFF))
        assertFalse(A11yPolicy.isReadable(0xAAAAAA, 0xFFFFFF))
        assertEquals(A11yPolicy.FontBucket.NORMAL, A11yPolicy.fontBucket(1.0f))
        assertEquals(A11yPolicy.FontBucket.LARGE, A11yPolicy.fontBucket(1.3f))
        assertEquals(A11yPolicy.FontBucket.XLARGE, A11yPolicy.fontBucket(2.0f))
        assertEquals(2, A11yPolicy.columnsFor(3, 1.3f))
        assertEquals(1, A11yPolicy.columnsFor(2, 2.0f))
        assertEquals(12, A11yPolicy.touchPaddingDp(24))
        assertEquals(0, A11yPolicy.touchPaddingDp(48))
    }

    @Test fun `字号三乘数复合封顶不压系统档`() {
        // 常规：系统1.0 × App0.95 × 主题1.0 原样生效
        assertEquals(0.95f, A11yPolicy.effectiveFontScale(1f, .95f, 1f), 0.001f)
        // 系统正常时 App+主题合力封顶 1.6（1.30×1.20=1.56 未触顶、1.30×1.30 触顶）
        assertEquals(1.56f, A11yPolicy.effectiveFontScale(1f, 1.30f, 1.20f), 0.001f)
        assertEquals(1.6f, A11yPolicy.effectiveFontScale(1f, 1.30f, 1.30f), 0.001f)
        // 系统已放大 2.0：不再叠加，但也不压低系统档
        assertEquals(2.0f, A11yPolicy.effectiveFontScale(2f, 1.30f, 1.20f), 0.001f)
        // 用户主动调小照常生效（系统2.0 × 0.85 = 1.7）
        assertEquals(1.7f, A11yPolicy.effectiveFontScale(2f, .85f, 1f), 0.001f)
        // 坏入参回退
        assertEquals(1.0f, A11yPolicy.effectiveFontScale(Float.NaN, 0f, -1f), 0.001f)
    }

    // ---- LooseJson ----
    @Test fun `宽松JSON规范化不误伤字符串`() {
        assertEquals("{\n\"a\":1}", LooseJson.normalize("{// 注释\n\"a\":1,}"))
        assertEquals("{\"a\":\"http://x/y\"}",
            LooseJson.normalize("{'a':'http://x/y'}"))
        assertEquals("[1,2 ]", LooseJson.normalize("[1,2, /*尾*/]"))
        assertEquals("{\"a\":\"b,c\"}", LooseJson.normalize("{\"a\":\"b,c\",}"))
        // 未闭合字符串原样返回，不改坏
        assertEquals("{'a':'x}", LooseJson.normalize("{'a':'x}"))
    }

    // ---- ContentSniff ----
    @Test fun `内容辨型以内容为准`() {
        assertEquals(ContentSniff.Kind.HLS_PLAYLIST,
            ContentSniff.sniffText("#EXTM3U\n#EXT-X-TARGETDURATION:10\nseg.ts"))
        assertEquals(ContentSniff.Kind.LIVE_CHANNEL_LIST,
            ContentSniff.sniffText("#EXTM3U\n#EXTINF:-1,央视一台\nhttp://x/1.m3u8"))
        assertEquals(ContentSniff.Kind.GZIP,
            ContentSniff.sniffBytes(byteArrayOf(0x1F, 0x8B.toByte(), 8, 0)))
        assertEquals(ContentSniff.Kind.HTML_PAGE,
            ContentSniff.sniffText("<!DOCTYPE html><html>请登录</html>"))
        assertEquals(ContentSniff.Kind.JSON, ContentSniff.sniffText("  {\"sites\":[]}"))
        assertTrue(ContentSniff.looksLikeLoginPage("<input type=\"password\">"))
        assertFalse(ContentSniff.looksLikeLoginPage("<html>节目表</html>"))
    }
}
