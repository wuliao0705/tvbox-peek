package dev.yingzhou.app.follow

import dev.yingzhou.app.data.LibraryStore
import dev.yingzhou.app.gapfix.SearchRank

// 作者：无聊
/**
 * 追剧更新中心纯逻辑（自主想法 28）：FollowModels/FollowStore 此前只有
 * 备份消费端，本文件补「从历史/收藏加入、与本机历史同步集数、低频
 * 检查调度判定、中心页汇总」四块，全部纯函数可单测。
 *
 * 口径：集数只认备注/集名里真实写明的数字（更新至N集/全N集/第N集），
 * 解析不到记 0=未知，绝不编造更新。同步只用本机已有历史快照，不发
 * 网络请求；回源探活需搜索引擎接线，另行排期（见 FollowSync 说明）。
 */
object FollowCenterRules {

    /** 追剧键：与历史同键（sourceId|vodId），同步时可精确对上。 */
    fun keyOf(sourceId: String, vodId: String): String = "$sourceId|$vodId"

    /** 备注里的最新集：更新至N集/全N集/第N集；无真实数字回 0。 */
    fun latestFromRemarks(remarks: String): Int {
        val s = remarks.replace(Regex("\\s+"), "")
        Regex("(?:更新至第?|全)(\\d+)集").find(s)?.let {
            return it.groupValues[1].toIntOrNull() ?: 0
        }
        if (s.contains("已完结") || s == "完结") {
            Regex("(\\d+)集").find(s)?.let { return it.groupValues[1].toIntOrNull() ?: 0 }
        }
        return 0
    }

    fun isFinishedRemarks(remarks: String): Boolean {
        val s = remarks.replace(Regex("\\s+"), "")
        return s.contains("已完结") || s == "完结" || s.contains("全集完") ||
            Regex("^全\\d+集$").containsMatchIn(s)
    }

    /** 集名里的集号：第12集/EP12/12；解析不到回 0。 */
    fun episodeNumber(episodeName: String): Int {
        val s = episodeName.trim()
        Regex("第\\s*(\\d+)\\s*[集话期]").find(s)?.let {
            return it.groupValues[1].toIntOrNull() ?: 0
        }
        Regex("(?i)\\bEP?\\s*(\\d+)\\b").find(s)?.let {
            return it.groupValues[1].toIntOrNull() ?: 0
        }
        return s.toIntOrNull() ?: 0
    }

    fun fromHistory(entry: LibraryStore.HistoryEntry, now: Long): FollowItem? {
        if (entry.vodId.isBlank() || entry.vodName.isBlank()) return null
        return FollowItem(
            key = keyOf(entry.sourceId, entry.vodId),
            title = entry.vodName.trim(),
            cover = entry.vodPic,
            latestEpisode = latestFromRemarks(entry.vodRemarks),
            watchedEpisode = episodeNumber(entry.episodeName),
            finished = isFinishedRemarks(entry.vodRemarks),
            addedAt = now,
        )
    }

    fun fromFavorite(entry: LibraryStore.FavoriteEntry, now: Long): FollowItem? {
        if (entry.vodId.isBlank() || entry.vodName.isBlank()) return null
        return FollowItem(
            key = keyOf(entry.sourceId, entry.vodId),
            title = entry.vodName.trim(),
            cover = entry.vodPic,
            latestEpisode = latestFromRemarks(entry.vodRemarks),
            finished = isFinishedRemarks(entry.vodRemarks),
            addedAt = now,
        )
    }

    /** 可加入候选：历史+收藏去重（同键取历史，带已看集），剔除已追剧。 */
    fun candidates(
        history: List<LibraryStore.HistoryEntry>,
        favorites: List<LibraryStore.FavoriteEntry>,
        followedKeys: Set<String>,
        now: Long,
    ): List<FollowItem> {
        val byKey = LinkedHashMap<String, FollowItem>()
        history.forEach { fromHistory(it, now)?.let { item -> byKey.putIfAbsent(item.key, item) } }
        favorites.forEach { fromFavorite(it, now)?.let { item -> byKey.putIfAbsent(item.key, item) } }
        // 同剧跨源只出一条候选（归一标题相同视为同剧，避免候选刷屏）。
        val seenTitles = HashSet<String>()
        return byKey.values.filter { item ->
            item.key !in followedKeys &&
                seenTitles.add(SearchRank.normalizeKey(item.title).ifBlank { item.key })
        }
    }

    data class SyncResult(val items: List<FollowItem>, val newlyUpdated: List<FollowItem>)

    /**
     * 与本机历史同步：同键精确对上，或归一标题相同（换源看过同一部）。
     * latest/watched 只增不减（旧快照不把集数打回去），finished 只置真。
     * newlyUpdated=本次同步后新出现「有新集且未提醒过」的条目。
     */
    fun syncWithHistory(
        items: List<FollowItem>,
        history: List<LibraryStore.HistoryEntry>,
        now: Long,
    ): SyncResult {
        val byKey = history.associateBy { keyOf(it.sourceId, it.vodId) }
        val byTitle = history.groupBy { SearchRank.normalizeKey(it.vodName) }
        val newly = mutableListOf<FollowItem>()
        val synced = items.map { item ->
            val matches = listOfNotNull(byKey[item.key]) +
                byTitle[SearchRank.normalizeKey(item.title)].orEmpty()
            if (matches.isEmpty()) return@map item.copy(lastCheckedAt = now)
            val latest = maxOf(item.latestEpisode,
                matches.maxOf { latestFromRemarks(it.vodRemarks) })
            val watched = maxOf(item.watchedEpisode,
                matches.maxOf { episodeNumber(it.episodeName) })
            val updated = item.copy(
                latestEpisode = latest,
                watchedEpisode = watched,
                finished = item.finished || matches.any { isFinishedRemarks(it.vodRemarks) },
                cover = item.cover.ifBlank { matches.firstOrNull { it.vodPic.isNotBlank() }?.vodPic.orEmpty() },
                lastCheckedAt = now,
            )
            if (FollowRules.shouldNotify(updated) && !FollowRules.shouldNotify(item)) {
                newly += updated
            }
            updated
        }
        return SyncResult(synced, newly)
    }

    /** 低频检查判定：从未查过或距上次 ≥6 小时才到期（启动时检查，不常驻后台）。 */
    const val CHECK_INTERVAL_MS = 6L * 60 * 60 * 1000
    fun dueForCheck(item: FollowItem, now: Long): Boolean =
        !item.finished && (item.lastCheckedAt <= 0L || now - item.lastCheckedAt >= CHECK_INTERVAL_MS)

    fun anyDue(items: List<FollowItem>, now: Long): Boolean = items.any { dueForCheck(it, now) }

    data class Summary(val total: Int, val withNew: Int, val newEpisodes: Int, val finished: Int)

    fun summary(items: List<FollowItem>): Summary = Summary(
        total = items.size,
        withNew = items.count { it.hasNew },
        newEpisodes = items.sumOf { it.newCount },
        finished = items.count { it.finished },
    )

    fun weekdayLabel(weekday: Int): String = when (weekday) {
        1 -> "周一更新"; 2 -> "周二更新"; 3 -> "周三更新"; 4 -> "周四更新"
        5 -> "周五更新"; 6 -> "周六更新"; 7 -> "周日更新"; else -> "更新日未知"
    }

    /** 中心页状态文案：只报真实集数，未知明说未知。 */
    fun statusLabel(item: FollowItem): String = when {
        item.hasNew && item.finished -> "已完结 · 还有 ${item.newCount} 集没看"
        item.hasNew -> "更新到第 ${item.latestEpisode} 集 · ${item.newCount} 集没看"
        item.finished && item.latestEpisode > 0 -> "已完结 · 共 ${item.latestEpisode} 集"
        item.latestEpisode > 0 && item.watchedEpisode >= item.latestEpisode ->
            "已追平到第 ${item.latestEpisode} 集"
        item.watchedEpisode > 0 -> "看到第 ${item.watchedEpisode} 集"
        else -> "还没开始看"
    }
}
