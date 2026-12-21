package dev.yingzhou.app.player

/**
 * HTTP 分片与断点续传计划纯逻辑（本次从哪里续、如何切分），不发网络请求。
 * 思路参考 Ketch / Android-HttpDownloadManager 的公开功能概念，只借鉴口径。
 * 只用于公开合法可访问内容；服务端不支持 Range 或检查点失效时安全降级，不拼造区间。
 */
object SegmentedDownloadPlanner {
    data class Segment(val start: Long, val endInclusive: Long) {
        val bytes: Long get() = if (endInclusive >= start) endInclusive - start + 1 else 0L
    }

    enum class Mode { SEGMENTED, SINGLE, ALREADY_COMPLETE, INVALID }

    data class Plan(
        val mode: Mode,
        val resumeFrom: Long,
        val segments: List<Segment>,
        /** 检查点被作废重下时为 true（资源已变/越界/损坏）。 */
        val checkpointDiscarded: Boolean = false,
    )

    /**
     * @param totalBytes 资源总长，未知传 <=0
     * @param rangeSupported 服务端是否明确支持 Range
     * @param checkpointBytes 已下载字节（检查点），无传 0
     * @param checkpointTotal 记录检查点时的总长，与现总长不一致视为资源已变
     */
    fun plan(
        totalBytes: Long,
        rangeSupported: Boolean,
        maxSegments: Int = 4,
        minSegmentBytes: Long = 4L * 1024 * 1024,
        checkpointBytes: Long = 0L,
        checkpointTotal: Long = 0L,
    ): Plan {
        if (totalBytes <= 0L) {
            // 长度未知：只能单段整下，旧检查点无法校验一律作废
            return Plan(Mode.SINGLE, 0L, emptyList(), checkpointDiscarded = checkpointBytes > 0L)
        }
        var resume = checkpointBytes
        var discarded = false
        if (resume < 0L || resume > totalBytes ||
            (checkpointTotal > 0L && checkpointTotal != totalBytes)
        ) {
            resume = 0L
            discarded = checkpointBytes != 0L
        }
        if (resume == totalBytes) return Plan(Mode.ALREADY_COMPLETE, resume, emptyList(), discarded)
        if (!rangeSupported) {
            // 不支持断点：有半截也只能重下整段
            return Plan(Mode.SINGLE, 0L, listOf(Segment(0L, totalBytes - 1)), discarded || resume > 0L)
        }
        val remaining = totalBytes - resume
        val bySize = (remaining / minSegmentBytes.coerceAtLeast(1L)).toInt()
        val count = minOf(maxSegments.coerceAtLeast(1), maxOf(1, bySize))
        if (count <= 1) {
            return Plan(Mode.SINGLE, resume, listOf(Segment(resume, totalBytes - 1)), discarded)
        }
        val base = remaining / count
        val extra = (remaining % count).toInt()
        val segments = ArrayList<Segment>(count)
        var start = resume
        for (i in 0 until count) {
            val len = base + if (i < extra) 1L else 0L
            segments += Segment(start, start + len - 1)
            start += len
        }
        return Plan(Mode.SEGMENTED, resume, segments, discarded)
    }

    /** 校验服务端实际返回区间与计划一致，不一致时调用方应退回单段计划。 */
    fun segmentMatches(planSegment: Segment, actualStart: Long, actualEndInclusive: Long): Boolean =
        planSegment.start == actualStart && planSegment.endInclusive == actualEndInclusive
}
