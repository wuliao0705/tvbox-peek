package dev.yingzhou.app

import dev.yingzhou.app.player.DownloadTaskQueue
import dev.yingzhou.app.player.SegmentedDownloadPlanner
import dev.yingzhou.app.reader.ScreenTextTranslationPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubDistill20261219Test {
    @Test fun queuePriorityConcurrencyAndRetry() {
        val tasks = listOf(
            DownloadTaskQueue.Task("low", priority = 0, createdAtMillis = 1),
            DownloadTaskQueue.Task("high", priority = 5, createdAtMillis = 9),
            DownloadTaskQueue.Task("done", state = DownloadTaskQueue.State.DONE),
            DownloadTaskQueue.Task("wait", state = DownloadTaskQueue.State.WAITING_RETRY, nextRetryAtMillis = 10_000),
        )
        val batch = DownloadTaskQueue.nextRunnable(tasks, runningCount = 1, maxConcurrent = 2, nowMillis = 5_000)
        assertEquals(listOf("high"), batch.map { it.id }) // 名额只剩1，优先级高先跑，退避未到不跑
        val t = DownloadTaskQueue.Task("a", maxRetries = 2)
        val f1 = DownloadTaskQueue.onFailure(t, DownloadTaskQueue.ErrorKind.NETWORK, 1_000)
        assertEquals(DownloadTaskQueue.State.WAITING_RETRY, f1.state)
        assertEquals(3_000L, f1.nextRetryAtMillis) // 2s 退避
        val f2 = DownloadTaskQueue.onFailure(f1, DownloadTaskQueue.ErrorKind.NETWORK, 3_000)
        val f3 = DownloadTaskQueue.onFailure(f2, DownloadTaskQueue.ErrorKind.NETWORK, 10_000)
        assertEquals(DownloadTaskQueue.State.FAILED, f3.state) // 重试耗尽进终态
        // 永久错误不重试，限流退避至少30s
        assertEquals(DownloadTaskQueue.State.FAILED,
            DownloadTaskQueue.onFailure(t, DownloadTaskQueue.ErrorKind.NOT_FOUND, 0).state)
        assertTrue(DownloadTaskQueue.backoffMillis(0, DownloadTaskQueue.ErrorKind.RATE_LIMITED) >= 30_000L)
        assertEquals(DownloadTaskQueue.State.CANCELLED, DownloadTaskQueue.cancel(t).state)
        assertEquals(DownloadTaskQueue.State.DONE,
            DownloadTaskQueue.cancel(DownloadTaskQueue.onSuccess(t)).state)
    }

    @Test fun segmentedPlanContiguousAndCheckpointRules() {
        val mb = 1024L * 1024
        val p = SegmentedDownloadPlanner.plan(40 * mb, rangeSupported = true, maxSegments = 4)
        assertEquals(SegmentedDownloadPlanner.Mode.SEGMENTED, p.mode)
        assertEquals(40 * mb, p.segments.sumOf { it.bytes })
        assertTrue(p.segments.zipWithNext().all { (a, b) -> b.start == a.endInclusive + 1 })
        // 断点续传从检查点切分
        val r = SegmentedDownloadPlanner.plan(40 * mb, true, checkpointBytes = 10 * mb, checkpointTotal = 40 * mb)
        assertEquals(10 * mb, r.resumeFrom)
        assertEquals(30 * mb, r.segments.sumOf { it.bytes })
        // 资源已变（总长不一致）作废检查点
        val changed = SegmentedDownloadPlanner.plan(50 * mb, true, checkpointBytes = 10 * mb, checkpointTotal = 40 * mb)
        assertEquals(0L, changed.resumeFrom); assertTrue(changed.checkpointDiscarded)
        // 不支持 Range：半截也整段重下
        val noRange = SegmentedDownloadPlanner.plan(40 * mb, false, checkpointBytes = 10 * mb, checkpointTotal = 40 * mb)
        assertEquals(SegmentedDownloadPlanner.Mode.SINGLE, noRange.mode)
        assertEquals(0L, noRange.resumeFrom)
        // 已下完 / 长度未知
        assertEquals(SegmentedDownloadPlanner.Mode.ALREADY_COMPLETE,
            SegmentedDownloadPlanner.plan(40 * mb, true, checkpointBytes = 40 * mb, checkpointTotal = 40 * mb).mode)
        assertEquals(SegmentedDownloadPlanner.Mode.SINGLE,
            SegmentedDownloadPlanner.plan(0, true).mode)
        assertFalse(SegmentedDownloadPlanner.segmentMatches(p.segments[0], 1, 2))
    }

    @Test fun screenTranslationNormalizeMergeFallback() {
        val regions = listOf(
            ScreenTextTranslationPlanner.Region("b", 0.27f, 0.10f, 0.20f, 0.05f, "world"),
            ScreenTextTranslationPlanner.Region("a", 0.05f, 0.10f, 0.20f, 0.05f, "hello"),
            ScreenTextTranslationPlanner.Region("low", 0.05f, 0.30f, 0.20f, 0.05f, "noise", confidence = 0.2f),
            ScreenTextTranslationPlanner.Region("out", 0.95f, 0.50f, 0.20f, 0.05f, "edge"),
            ScreenTextTranslationPlanner.Region("blank", 0.05f, 0.60f, 0.20f, 0.05f, "  "),
        )
        val reqs = ScreenTextTranslationPlanner.mergeRequests(regions, "en", "zh")
        assertEquals(2, reqs.size) // 同行 hello+world 合并，edge 单独；低置信/空白已丢
        assertEquals("hello world", reqs[0].text)
        assertEquals(listOf("a", "b"), reqs[0].regionIds)
        // 服务选择与失败回退原文
        assertEquals(ScreenTextTranslationPlanner.Service.OFFLINE,
            ScreenTextTranslationPlanner.chooseService(true, true, preferOffline = true))
        assertEquals(ScreenTextTranslationPlanner.Service.NONE,
            ScreenTextTranslationPlanner.chooseService(false, false, preferOffline = false))
        val mapped = ScreenTextTranslationPlanner.mapResults(
            ScreenTextTranslationPlanner.normalize(regions), mapOf("a" to "你好"))
        assertEquals("你好", mapped.first { it.regionId == "a" }.displayText)
        val fallback = mapped.first { it.regionId == "b" }
        assertEquals("world", fallback.displayText); assertFalse(fallback.translated)
    }
}
