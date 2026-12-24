package dev.yingzhou.app.data.identity

/**
 * 跨源联合搜索同名合并+失效过滤、稍后队列跨模块、想看清单上新监控判定
 * （必做档地基，纯逻辑，未接线）。
 */

enum class SourceHealth { OK, DEGRADED, DEAD, UNKNOWN }

/** 一条跨源搜索命中。 */
data class UnifiedSearchHit(
    val candidate: WorkCandidate,
    val sourceId: String,
    val health: SourceHealth = SourceHealth.UNKNOWN,
    /** 源内相关性序（越小越靠前），无则 Int.MAX_VALUE。 */
    val rankInSource: Int = Int.MAX_VALUE,
)

/** 合并后的一条结果：同一作品多源入口。 */
data class MergedSearchResult(
    val entity: WorkEntity,
    val hits: List<UnifiedSearchHit>,
    /** 可用入口数（非 DEAD）。 */
    val usableSources: Int,
)

object UnifiedSearchMerger {
    /**
     * 合并规则：
     * 1) 失效过滤：DEAD 源命中直接剔除（不点死链）；若某作品只剩 DEAD 入口则整条不出现。
     * 2) 同名同作（ContentIdentityResolver 阈值）合并为一条，多入口保留。
     * 3) 排序：可用入口多者优先（更可能播得动），其次最佳源内序，再标题。
     * 跨模块：kind 不同默认不合并（视频与小说同名分开），与身份层口径一致。
     */
    fun merge(hits: List<UnifiedSearchHit>): List<MergedSearchResult> {
        val alive = hits.filter { it.health != SourceHealth.DEAD }
        if (alive.isEmpty()) return emptyList()
        val groups = mutableListOf<MutableList<UnifiedSearchHit>>()
        for (h in alive) {
            if (TitleNormalizer.normalize(h.candidate.title).isEmpty()) continue
            val g = groups.firstOrNull {
                ContentIdentityResolver.isSameWork(it.first().candidate, h.candidate)
            }
            if (g != null) g.add(h) else groups.add(mutableListOf(h))
        }
        return groups.map { g ->
            val entity = ContentIdentityResolver.merge(g.map { it.candidate }).first()
            MergedSearchResult(entity = entity, hits = g, usableSources = g.map { it.sourceId }.distinct().size)
        }.sortedWith(
            compareByDescending<MergedSearchResult> { it.usableSources }
                .thenBy { r -> r.hits.minOf { it.rankInSource } }
                .thenBy { it.entity.title },
        )
    }
}

/** 稍后队列条目：看/听/读一个队列管全部。 */
enum class LaterModule { WATCH, LISTEN, READ, COMIC }

data class LaterItem(
    val itemId: String,
    val module: LaterModule,
    val title: String,
    val entityId: String? = null,
    val addedAtMs: Long,
    val done: Boolean = false,
)

object LaterQueueRules {
    const val MAX_QUEUE = 500

    /**
     * 入队：同 entityId（或同 itemId）未完成条目已存在则不重复入队，返回原队列；
     * 超上限时淘汰最旧的已完成条目，仍超则淘汰最旧条目。
     */
    fun enqueue(queue: List<LaterItem>, item: LaterItem): List<LaterItem> {
        val dup = queue.any {
            !it.done && (it.itemId == item.itemId ||
                (item.entityId != null && it.entityId == item.entityId))
        }
        if (dup) return queue
        var next = queue + item
        while (next.size > MAX_QUEUE) {
            val dropIdx = next.indexOfFirst { it.done }.takeIf { it >= 0 } ?: 0
            next = next.filterIndexed { i, _ -> i != dropIdx }
        }
        return next
    }

    fun markDone(queue: List<LaterItem>, itemId: String): List<LaterItem> =
        queue.map { if (it.itemId == itemId) it.copy(done = true) else it }

    fun remove(queue: List<LaterItem>, itemId: String): List<LaterItem> =
        queue.filterNot { it.itemId == itemId }

    /** 置顶（稍后队列里“先看这个”）：移到未完成区最前。 */
    fun moveToFront(queue: List<LaterItem>, itemId: String): List<LaterItem> {
        val item = queue.firstOrNull { it.itemId == itemId } ?: return queue
        return listOf(item) + queue.filterNot { it.itemId == itemId }
    }

    /** 下一个待办：未完成中入队最早（或按 module 过滤）；全完成返回 null。 */
    fun nextPending(queue: List<LaterItem>, module: LaterModule? = null): LaterItem? =
        queue.filter { !it.done && (module == null || it.module == module) }
            .minByOrNull { it.addedAtMs }

    /** 跨模块计数（未完成）：给角标/首页卡用。 */
    fun pendingCounts(queue: List<LaterItem>): Map<LaterModule, Int> =
        LaterModule.entries.associateWith { m -> queue.count { !it.done && it.module == m } }
}

/** 想看清单条目 + 上新监控状态。 */
data class WatchlistEntry(
    val entityId: String,
    val title: String,
    /** 已知最新集（用户已看/已通知到的水位）；null=未建立水位。 */
    val knownLatest: EpisodeKey? = null,
    val lastNotifiedAtMs: Long = 0L,
    val muted: Boolean = false,
)

data class WatchlistUpdate(
    val entry: WatchlistEntry,
    /** 本次新发现的集（水位之后的新集，按序）。 */
    val newEpisodes: List<EpisodeRef>,
    val shouldNotify: Boolean,
    val reason: String,
)

object WatchlistMonitor {
    /** 同一作品通知冷却：冷却内有新集也合并延后，避免连环打扰。 */
    const val NOTIFY_COOLDOWN_MS = 6L * 60 * 60 * 1000

    /**
     * 上新判定：拿某源当前集列表与水位比。
     * - 无水位（首次监控）：只建水位不通知（不把存量当上新刷屏）。
     * - 有新集且未静音、过冷却：通知，并推进水位。
     * - 有新集但静音/冷却内：不通知，但仍推进水位（下次只报更新的，不重复报）。
     * 特别篇不算上新（番外不触发追更通知）。
     */
    fun check(
        entry: WatchlistEntry,
        currentEpisodes: List<EpisodeRef>,
        nowMs: Long,
    ): WatchlistUpdate {
        val regular = currentEpisodes.filter { !it.key.special && it.key.number != null }
        val latest = regular.maxByOrNull { it.key }
            ?: return WatchlistUpdate(entry, emptyList(), false, "源无可用集，保持水位")
        val known = entry.knownLatest
        if (known == null) {
            return WatchlistUpdate(
                entry.copy(knownLatest = latest.key), emptyList(), false, "首次监控，只建水位不通知",
            )
        }
        val fresh = EpisodeMapping.sorted(regular.filter { it.key > known })
        if (fresh.isEmpty()) {
            return WatchlistUpdate(entry, emptyList(), false, "无新集")
        }
        val advanced = entry.copy(knownLatest = latest.key)
        if (entry.muted) {
            return WatchlistUpdate(advanced, fresh, false, "已静音，只推进水位")
        }
        if (entry.lastNotifiedAtMs > 0 && nowMs - entry.lastNotifiedAtMs < NOTIFY_COOLDOWN_MS) {
            return WatchlistUpdate(advanced, fresh, false, "通知冷却内，合并延后")
        }
        return WatchlistUpdate(
            advanced.copy(lastNotifiedAtMs = nowMs), fresh, true, "有 ${fresh.size} 集上新",
        )
    }

    /** 批量检查：只回有变化（新集或建水位）的条目更新。 */
    fun checkAll(
        entries: List<WatchlistEntry>,
        episodesByEntity: Map<String, List<EpisodeRef>>,
        nowMs: Long,
    ): List<WatchlistUpdate> = entries.mapNotNull { e ->
        val eps = episodesByEntity[e.entityId] ?: return@mapNotNull null
        val u = check(e, eps, nowMs)
        if (u.newEpisodes.isEmpty() && u.entry.knownLatest == e.knownLatest) null else u
    }
}
