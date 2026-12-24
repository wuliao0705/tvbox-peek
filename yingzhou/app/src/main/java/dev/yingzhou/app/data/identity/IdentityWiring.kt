package dev.yingzhou.app.data.identity

import dev.yingzhou.app.data.LibraryStore
import dev.yingzhou.app.data.PlayGroup
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.player.LineFailureDiagnosis
import dev.yingzhou.app.player.PlaybackChainRules

/**
 * 线路D接线层（2026-12-24）：把第一批纯逻辑（统一身份/跨源续播/
 * 起播自愈择优）接到真实模型与播放器编排上。纯函数无 Android 依赖，
 * 落库在 LibraryStore（entityId）与 LineHealthStore（线路健康），
 * 消费端在 PlayerViewModel（autoTarget/resumeFor/自动换线）。
 *
 * 口径：
 * - 身份匹配用打分（[ContentIdentityResolver.sameWorkScore]）而非
 *   entityId 等值：entityId 含年份，跨源年份字段有无不一，等值会漏配；
 *   entityId 只作落库分组键。
 * - 跨源续播只接受 SAME_EPISODE / NEXT_EPISODE；NEAREST_AVAILABLE
 *   须向用户明示降级，播放器暂无明示通道，宁可不接续也不串集。
 * - 择优不推翻既有线路确定性排序：lineRank（直链>http>源内>解析>
 *   网盘）以惩罚项进总分，健康/清晰度/冷却只在量级内调整顺序，
 *   冷却中的直链可被健康 http 线超过，网盘线不会因 4K 抢到直链前。
 */
object IdentityWiring {

    /** 一条线路的落库健康摘要（LineHealthStore 读出后转换）。 */
    data class LineHealth(
        /** 历史取址成功率 0..1；null=无样本（择优给中性分）。 */
        val successRate: Double? = null,
        val lastFailedAtMs: Long = 0L,
    )

    /** typeName → WorkKind；播放链路默认影视，空白按 VIDEO（见文件头口径）。 */
    fun kindOfTypeName(typeName: String): WorkKind {
        val t = typeName.trim()
        return when {
            t.isEmpty() -> WorkKind.VIDEO
            "短剧" in t -> WorkKind.SHORT_DRAMA
            "小说" in t || "阅读" in t || "听书" in t -> WorkKind.NOVEL
            "漫画" in t || "图集" in t -> WorkKind.COMIC
            "音乐" in t -> WorkKind.MUSIC
            "有声" in t -> WorkKind.AUDIOBOOK
            "直播" in t -> WorkKind.LIVE
            else -> WorkKind.VIDEO
        }
    }

    fun candidateOf(vod: Vod, sourceId: String): WorkCandidate = WorkCandidate(
        title = vod.vodName,
        year = vod.vodYear.toIntOrNull() ?: TitleNormalizer.extractYear(vod.vodYear)
            ?: TitleNormalizer.extractYear(vod.vodRemarks),
        kind = kindOfTypeName(vod.typeName),
        ref = SourceRef(sourceId, vod.vodId, kindOfTypeName(vod.typeName)),
    )

    fun candidateOfHistory(entry: LibraryStore.HistoryEntry): WorkCandidate = WorkCandidate(
        title = entry.vodName,
        year = TitleNormalizer.extractYear(entry.vodRemarks)
            ?: TitleNormalizer.extractYear(entry.vodName),
        kind = kindOfTypeName(entry.typeName),
        ref = SourceRef(entry.sourceId, entry.vodId, kindOfTypeName(entry.typeName)),
    )

    /** 落库 entityId：只用条目自身字段确定性计算，旧数据 parse 时即补齐。 */
    fun entityIdFor(title: String, typeName: String, remarks: String): String {
        if (TitleNormalizer.normalize(title).isEmpty()) return ""
        return ContentIdentityResolver.entityIdOf(
            WorkCandidate(
                title = title,
                year = TitleNormalizer.extractYear(remarks)
                    ?: TitleNormalizer.extractYear(title),
                kind = kindOfTypeName(typeName),
            ),
        )
    }

    /** 电影 vs 剧集同名不合并（WorkKind 同为 VIDEO 打分挡不住，单加守卫）。 */
    private fun movieVsSeries(a: String, b: String): Boolean {
        fun isMovie(t: String) = "电影" in t
        fun isSeries(t: String) = "电视剧" in t || "连续剧" in t || "剧集" in t
        return (isMovie(a) && isSeries(b)) || (isMovie(b) && isSeries(a))
    }

    /**
     * 在历史里找与 [vod] 同作、来自其他源入口的最近真播放记录。
     * 元数据历史（只开过详情）没有集坐标，不作续播来源。
     */
    fun bestCrossSourceHistory(
        history: List<LibraryStore.HistoryEntry>,
        vod: Vod,
        sourceId: String,
    ): LibraryStore.HistoryEntry? {
        val target = candidateOf(vod, sourceId)
        if (TitleNormalizer.normalize(target.title).isEmpty()) return null
        return history
            .filter { !it.isMetadataOnly }
            .filter { !(it.sourceId == sourceId && it.vodId == vod.vodId) }
            .filter { !movieVsSeries(it.typeName, vod.typeName) }
            .map { it to ContentIdentityResolver.sameWorkScore(candidateOfHistory(it), target) }
            .filter { it.second >= ContentIdentityResolver.MERGE_THRESHOLD }
            .maxWithOrNull(
                compareBy<Pair<LibraryStore.HistoryEntry, Int>> { it.second }
                    .thenBy { it.first.updatedAt },
            )?.first
    }

    data class CrossResumeTarget(
        val groupIndex: Int,
        val episodeIndex: Int,
        val positionMs: Long,
        val action: ResumeAction,
        val fromSourceId: String,
        val fromVodId: String,
    )

    /**
     * 跨源续播目标：在 [rankedGroupOrder] 顺序的线路里逐条用
     * [CrossSourceResumeRules.decide] 对集，首条给出同集/下一集的线路胜出。
     * 原集名解析不出集号则不接续（不拿集索引冒充集号，防串集）。
     */
    fun crossResumeTarget(
        history: List<LibraryStore.HistoryEntry>,
        vod: Vod,
        sourceId: String,
        groups: List<PlayGroup>,
        rankedGroupOrder: List<Int>,
    ): CrossResumeTarget? {
        val from = bestCrossSourceHistory(history, vod, sourceId) ?: return null
        val fromKey = EpisodeMapping.parse(from.episodeName)
        if (fromKey.number == null) return null
        val point = ResumePoint(fromKey, from.positionMs, from.durationMs)
        val finished = CrossSourceResumeRules.isFinished(from.positionMs, from.durationMs)
        for (groupIndex in rankedGroupOrder) {
            val group = groups.getOrNull(groupIndex) ?: continue
            val refs = group.episodes.mapIndexedNotNull { index, ep ->
                if (ep.url.isBlank()) null
                else EpisodeRef(sourceId, index.toString(), ep.name, EpisodeMapping.parse(ep.name))
            }
            if (refs.isEmpty()) continue
            val decision = CrossSourceResumeRules.decide(point, refs)
            val target = decision.target ?: continue
            if (decision.action != ResumeAction.SAME_EPISODE &&
                decision.action != ResumeAction.NEXT_EPISODE
            ) continue
            return CrossResumeTarget(
                groupIndex = groupIndex,
                episodeIndex = target.episodeId.toIntOrNull() ?: continue,
                // 已看完且无下一集时 decide 停在同集片尾；自动起播不该从片尾开始。
                positionMs = if (finished) 0L else decision.startPositionMs,
                action = decision.action,
                fromSourceId = from.sourceId,
                fromVodId = from.vodId,
            )
        }
        return null
    }

    /**
     * 已选定集的跨源续播位置：只有跨源判定为同集且集索引正是所选集才带进度，
     * 其余（下一集/最近集/对不上）一律 0，不把别集进度带进本集。
     */
    fun crossResumePositionMs(
        history: List<LibraryStore.HistoryEntry>,
        vod: Vod,
        sourceId: String,
        groups: List<PlayGroup>,
        groupIndex: Int,
        episodeIndex: Int,
    ): Long {
        val order = listOf(groupIndex) + groups.indices.filter { it != groupIndex }
        val target = crossResumeTarget(history, vod, sourceId, groups, order) ?: return 0L
        return if (target.action == ResumeAction.SAME_EPISODE &&
            target.episodeIndex == episodeIndex
        ) target.positionMs else 0L
    }

    // ---------- 起播自愈 / 择优 ----------

    /** 逐线诊断 → 自愈失败类：登录/空址/解析坏换线，超时/网络先重试同线。 */
    fun failureKindOf(kind: LineFailureDiagnosis.Kind): PlaybackFailureKind = when (kind) {
        LineFailureDiagnosis.Kind.TIMEOUT,
        LineFailureDiagnosis.Kind.NETWORK,
        LineFailureDiagnosis.Kind.DNS,
        LineFailureDiagnosis.Kind.RATE_LIMIT,
        -> PlaybackFailureKind.NETWORK_TIMEOUT
        LineFailureDiagnosis.Kind.DECODER -> PlaybackFailureKind.DECODE_UNSUPPORTED
        LineFailureDiagnosis.Kind.UNKNOWN -> PlaybackFailureKind.UNKNOWN
        else -> PlaybackFailureKind.RESOLVE_FAILED
    }

    /** 线路名里的清晰度高度；认不出回 0（未知，不编造）。 */
    fun heightPxOf(lineName: String): Int {
        val t = lineName.lowercase()
        return when {
            "2160" in t || "4k" in t -> 2160
            "1440" in t || "2k" in t -> 1440
            "1080" in t -> 1080
            "720" in t -> 720
            "480" in t -> 480
            "360" in t -> 360
            else -> 0
        }
    }

    private fun sampleUrl(group: PlayGroup, episodeIndex: Int): String =
        group.episodes.getOrNull(episodeIndex)?.url?.takeIf { it.isNotBlank() }
            ?: group.episodes.firstOrNull { it.url.isNotBlank() }?.url.orEmpty()

    /** 目标集可播线路 → 自愈/择优候选（lineId=线路下标字符串）。 */
    fun candidatesOf(
        groups: List<PlayGroup>,
        episodeIndex: Int,
        sourceId: String,
        healthByGroup: Map<Int, LineHealth> = emptyMap(),
        currentGroup: Int = -1,
    ): List<LineCandidate> = groups.indices
        .filter { groups[it].episodes.getOrNull(episodeIndex)?.url?.isNotBlank() == true }
        .map { index ->
            val health = healthByGroup[index]
            LineCandidate(
                lineId = index.toString(),
                sourceId = sourceId,
                heightPx = heightPxOf(groups[index].name),
                successRate = health?.successRate,
                lastFailedAtMs = health?.lastFailedAtMs ?: 0L,
                isCurrent = index == currentGroup,
            )
        }

    /** 择优总分：择优分 - 1.5×lineRank（见文件头口径）。 */
    fun effectiveScore(
        groups: List<PlayGroup>,
        groupIndex: Int,
        episodeIndex: Int,
        healthByGroup: Map<Int, LineHealth> = emptyMap(),
        nowMs: Long = 0L,
    ): Double {
        val group = groups[groupIndex]
        val candidate = LineCandidate(
            lineId = groupIndex.toString(),
            sourceId = "",
            heightPx = heightPxOf(group.name),
            successRate = healthByGroup[groupIndex]?.successRate,
            lastFailedAtMs = healthByGroup[groupIndex]?.lastFailedAtMs ?: 0L,
        )
        val rank = PlaybackChainRules.lineRank(group.name, sampleUrl(group, episodeIndex))
        return SourceCandidateRanker.score(candidate, nowMs) - 1.5 * rank
    }

    /**
     * 线路择优顺序：目标集可播优先池（全不可播时退任意集可播池，
     * 与 PlaybackChainRules.bestGroupIndex 同口径），池内按有效分降序、
     * 同分保持下标序。不阻塞起播：无探针数据也直接给序。
     */
    fun rankedGroupOrder(
        groups: List<PlayGroup>,
        episodeIndex: Int = 0,
        healthByGroup: Map<Int, LineHealth> = emptyMap(),
        nowMs: Long = 0L,
    ): List<Int> {
        val atEpisode = groups.indices.filter {
            groups[it].episodes.getOrNull(episodeIndex)?.url?.isNotBlank() == true
        }
        val pool = atEpisode.ifEmpty {
            groups.indices.filter { i -> groups[i].episodes.any { it.url.isNotBlank() } }
        }
        return pool.sortedWith(
            compareByDescending<Int> { effectiveScore(groups, it, episodeIndex, healthByGroup, nowMs) }
                .thenBy { it },
        )
    }

    /** 起播择优线路；无可播线路回 -1（与 bestGroupIndex 同口径）。 */
    fun pickStartupGroup(
        groups: List<PlayGroup>,
        episodeIndex: Int = 0,
        healthByGroup: Map<Int, LineHealth> = emptyMap(),
        nowMs: Long = 0L,
    ): Int = rankedGroupOrder(groups, episodeIndex, healthByGroup, nowMs).firstOrNull() ?: -1
}
