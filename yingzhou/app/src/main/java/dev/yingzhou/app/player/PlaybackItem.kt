package dev.yingzhou.app.player

import dev.yingzhou.app.data.PlayerData
import dev.yingzhou.app.data.PlayGroup
import dev.yingzhou.app.data.Vod

/** Identity is the source's original episode token, never the resolved/relay URL. */
data class PlaybackIdentity(
    val sourceId: String, val vodId: String, val groupIndex: Int,
    val episodeIndex: Int, val episodeToken: String,
)

data class PlaybackItem(
    val title: String, val episodeName: String, val data: PlayerData,
    val sourceId: String, val vodId: String, val groupIndex: Int,
    val episodeIndex: Int, val episodeToken: String, val resumeMs: Long,
    val vod: Vod, val groups: List<PlayGroup>, val sourceExtend: String,
    val sourceKey: String = "",
    val pythonPath: String = sourceId.removePrefix("py:").takeIf { sourceId.startsWith("py:") }.orEmpty(),
    val subscriptionSite: dev.yingzhou.app.subscription.SubscriptionSite? = null,
    val sourceKind: String = "CMS",
) {
    val identity: PlaybackIdentity get() = PlaybackIdentity(sourceId, vodId, groupIndex, episodeIndex, episodeToken)
    fun matches(source: String, id: String, group: Int, episode: Int): Boolean =
        sourceId == source && vodId == id && groupIndex == group && episodeIndex == episode
}
