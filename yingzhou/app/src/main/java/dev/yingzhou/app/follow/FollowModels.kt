package dev.yingzhou.app.follow

// 作者：无聊

/** 追剧日历纯逻辑：追剧列表、更新判定、提醒去重、周历分组、一键续播定位。 */
data class FollowItem(
    val key: String,
    val title: String,
    val cover: String = "",
    val sourceName: String = "",
    /** 已知最新集号（0=未知）。 */
    val latestEpisode: Int = 0,
    /** 用户看到的集号。 */
    val watchedEpisode: Int = 0,
    val finished: Boolean = false,
    /** 每周更新星期 1=周一..7=周日，0=未知。 */
    val updateWeekday: Int = 0,
    val lastCheckedAt: Long = 0L,
    val lastNotifiedEpisode: Int = 0,
    val addedAt: Long = 0L,
) {
    val hasNew: Boolean get() = latestEpisode > watchedEpisode
    val newCount: Int get() = (latestEpisode - watchedEpisode).coerceAtLeast(0)
}

enum class UpdateKind { NONE, NEW_EPISODE, FINISHED, FIRST_SEEN }

object FollowRules {

    /** 对比上次记录与本次探到的最新集，判定更新类型。 */
    fun detectUpdate(item: FollowItem, probedLatest: Int, probedFinished: Boolean): UpdateKind {
        if (probedLatest <= 0) return UpdateKind.NONE
        if (item.latestEpisode == 0) return UpdateKind.FIRST_SEEN
        if (probedFinished && !item.finished && probedLatest >= item.latestEpisode) {
            return UpdateKind.FINISHED
        }
        if (probedLatest > item.latestEpisode) return UpdateKind.NEW_EPISODE
        return UpdateKind.NONE
    }

    /** 是否该发更新提醒：有新集且这一集还没提醒过（去重）。 */
    fun shouldNotify(item: FollowItem): Boolean =
        item.hasNew && item.latestEpisode > item.lastNotifiedEpisode

    /** 一键续播目标集：看到的下一集，封顶到最新集；没看过从第 1 集。 */
    fun resumeEpisode(item: FollowItem): Int {
        val next = item.watchedEpisode + 1
        return if (item.latestEpisode > 0) next.coerceAtMost(item.latestEpisode)
        else next.coerceAtLeast(1)
    }

    /** 周历分组：星期(1..7) -> 当天更新的追剧；未知星期归 0。 */
    fun byWeekday(items: List<FollowItem>): Map<Int, List<FollowItem>> =
        items.groupBy { if (it.updateWeekday in 1..7) it.updateWeekday else 0 }
            .toSortedMap(compareBy { if (it == 0) 8 else it })

    /** 排序：有新集在前，其次未完结，再按添加倒序。 */
    fun sorted(items: List<FollowItem>): List<FollowItem> =
        items.sortedWith(
            compareByDescending<FollowItem> { it.hasNew }
                .thenBy { it.finished }
                .thenByDescending { it.addedAt },
        )

    /** 提醒文案。 */
    fun notifyText(item: FollowItem): String {
        val title = item.title.ifBlank { "追更作品" }
        return when {
            item.finished && item.hasNew -> "《${title}》已完结，更新到第 ${item.latestEpisode} 集"
            item.newCount > 1 -> "《${title}》更新了 ${item.newCount} 集，最新第 ${item.latestEpisode} 集"
            item.hasNew -> "《${title}》更新到第 ${item.latestEpisode} 集"
            else -> ""
        }
    }
}
