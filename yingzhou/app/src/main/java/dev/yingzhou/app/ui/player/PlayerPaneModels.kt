package dev.yingzhou.app.ui.player

import dev.yingzhou.app.data.*
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.subscription.SubscriptionSite

/** Immutable values captured from playback, independent of the current browse selection. */
data class RecommendationSnapshot(
    val sourceId: String, val pythonPath: String, val extend: String,
    val kind: String, val site: SubscriptionSite?,
) {
    companion object {
        fun from(item: PlaybackItem) = RecommendationSnapshot(item.sourceId, item.pythonPath,
            item.sourceExtend, item.sourceKind, item.subscriptionSite)
    }
}

data class PlayerRecommendations(
    val loading: Boolean = false,
    val items: List<Vod> = emptyList(),
    val error: String? = null,
    val loadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val page: Int = 0,
    val pageCount: Int = 0,
    val categoryName: String = "",
)

/** The Vod and its immutable origin travel together, including for duplicate IDs across sites. */
data class SourceSearchResult(val vod: Vod, val origin: RecommendationSnapshot) {
    val key: String get() = "${origin.sourceId}\u0000${vod.vodId}"
}

/** One-shot navigation handoff. Does not alter settings, homepage, or service-owned playback. */
object SearchPlaybackTarget {
    private var pending: SourceSearchResult? = null
    @Synchronized fun offer(result: SourceSearchResult) { pending = result }
    @Synchronized fun take(vodId: String): SourceSearchResult? {
        val result = pending
        pending = null
        return result?.takeIf { it.vod.vodId == vodId }
    }
}

enum class PlayerSearchScope(val label: String) {
    CURRENT("当前播放源"), SELECTED("指定其他源"), INTERFACE("当前播放接口全部源"), ALL("全部接口＋自定义源")
}

data class SearchSource(
    val snapshot: RecommendationSnapshot, val name: String, val groupId: String, val groupName: String,
    val searchable: Boolean = true, val quickSearch: Boolean = true,
) { val id: String get() = snapshot.sourceId }

data class SourceSearchGroup(
    val source: SearchSource, val items: List<SourceSearchResult> = emptyList(),
    val loading: Boolean = false, val error: String? = null,
    val page: Int = 0, val pageCount: Int = 0, val hasMore: Boolean = false,
)

data class PlayerSearchState(
    val sources: List<SearchSource> = emptyList(), val groups: List<SourceSearchGroup> = emptyList(),
    val keyword: String = "", val scope: PlayerSearchScope = PlayerSearchScope.CURRENT,
    val loading: Boolean = false, val cancelled: Boolean = false, val error: String? = null,
    val searched: Int = 0, val total: Int = 0, val hasMoreSources: Boolean = false,
    val opening: Boolean = false,
)

fun PlaybackItem.favoriteEntry() = LibraryStore.FavoriteEntry(
    sourceId = sourceId, vodId = vodId, vodName = vod.vodName,
    vodPic = vod.vodPic, vodRemarks = vod.vodRemarks, typeName = vod.typeName,
    vodTag = vod.vodTag,
)

/** Preserve source-provided IDs. No synthetic IDs or guessed category identifiers. */
internal fun recommendationItems(items: List<Vod>): List<Vod> =
    items.filter { it.vodId.isNotBlank() && it.vodName.isNotBlank() }.distinctBy { it.vodId }

