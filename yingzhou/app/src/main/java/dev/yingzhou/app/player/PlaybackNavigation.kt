package dev.yingzhou.app.player

import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** MainActivity forwards notification intents; the nav host consumes exact active-item requests. */
object PlaybackNavigation {
    private val _open = MutableStateFlow<PlaybackItem?>(null)
    private var requested: PlaybackIdentity? = null
    fun target(item: PlaybackItem) { requested = item.identity }
    fun takeTarget(vodId: String, group: Int, episode: Int): PlaybackItem? {
        val active = PlaybackService.state.value.item ?: return null
        if (requested != active.identity || active.vodId != vodId || active.groupIndex != group || active.episodeIndex != episode) return null
        requested = null
        return active
    }
    val open = _open.asStateFlow()
    fun handleIntent(intent: Intent?) {
        if (intent?.action == PlaybackService.ACTION_OPEN) requestActive()
    }
    fun requestActive() {
        val item = PlaybackService.state.value.item
        if (item != null) target(item)
        _open.value = item
    }
    fun consumed() { _open.value = null }
}
