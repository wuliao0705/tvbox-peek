package dev.yingzhou.app.ui.drama

import androidx.compose.runtime.*
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.*
import dev.yingzhou.app.player.*
import kotlinx.coroutines.*

/** One coordinator per visible player. Only the service ever owns an accepted media lease. */
internal class DramaSession(val site: DramaSite, private val scope: CoroutineScope) {
    private val directory = DramaDirectory(site)
    private var job: Job? = null
    private var version = 0L
    var card by mutableStateOf<Vod?>(null); private set
    var series by mutableStateOf<Series?>(null); private set
    var line by mutableIntStateOf(0); private set
    var episode by mutableIntStateOf(0); private set
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf(""); private set
    var favorite by mutableStateOf(false); private set
    private var requested: Pair<Int, Int>? = null
    private val source get() = site.origin.sourceId
    private val library get() = AppGraph.library
    private var accepted: String? = null
    private var bound: PlaybackService? = null
    private var foreground = true
    private var closed = false

    // Called directly from the lifecycle observer, not a later Compose frame.
    fun setForeground(visible: Boolean) {
        if (closed || foreground == visible) return
        foreground = visible
        if (!visible) {
            ++version
            job?.cancel(); job = null; loading = false
            bound?.takeUnless { it.isStopped }?.let { player ->
                player.beginManualSelection() // also cancels a service-owned pending next episode
                player.saveProgress(); player.kernel.pause()
            }
        } else {
            bound?.takeUnless { it.isStopped }?.endManualSelection()
        }
    }

    fun toggleFollow() {
        val vod = series?.vod ?: card ?: return
        if (library.isFavorite(source, vod.vodId)) library.removeFavorite(source, vod.vodId)
        else library.addFavorite(LibraryStore.FavoriteEntry(source, vod.vodId, vod.vodName, vod.vodPic, vod.vodRemarks, "短剧"))
        favorite = library.isFavorite(source, vod.vodId)
    }
    fun owns(item: PlaybackItem?) = item != null && !loading && error.isBlank() && item.sourceId == source &&
        item.vodId == card?.vodId && item.sourceKey == accepted
    fun sync(item: PlaybackItem?) {
        if (item == null || loading || error.isNotEmpty() || accepted == null || item.vodId != card?.vodId ||
            item.sourceId != source || item.groups != series?.groups) return
        // An automatic next episode owns a fresh source key.
        if (item.sourceKey != accepted && item.groupIndex == line && item.episodeIndex == episode + 1) {
            episode = item.episodeIndex; accepted = item.sourceKey; requested = line to episode
        }
    }
    fun retry(player: PlaybackService) { card?.let { show(player, it, requested, force = true) } }
    fun choose(player: PlaybackService, group: Int, index: Int) {
        val vod = card ?: return
        if (series?.groups?.getOrNull(group)?.episodes?.getOrNull(index) == null) return
        show(player, vod, group to index)
    }
    fun show(player: PlaybackService, vod: Vod, target: Pair<Int, Int>? = null, force: Boolean = false) {
        if (closed || !foreground || player.isStopped) return
        val same = card?.vodId == vod.vodId
        val sameBinding = bound === player
        if (same && sameBinding && !force && error.isEmpty()) {
            if (loading && job?.isActive == true && (target == null || requested == target)) return
            if (owns(player.activeItem()) && (target == null || target == (line to episode))) return
        }
        val aim = target ?: requested.takeIf { same }
        val ticket = ++version
        job?.cancel()
        if (!sameBinding) bound?.takeUnless { it.isStopped }?.let {
            it.endManualSelection(); it.saveProgress(); it.kernel.pause()
        }
        bound = player
        player.beginManualSelection(); player.saveProgress(); player.kernel.pause()
        card = vod; loading = true; accepted = null; requested = aim; error = ""
        if (!same) { series = null; line = 0; episode = 0 }
        favorite = library.isFavorite(source, vod.vodId)
        job = scope.launch {
            var lease = ""
            try {
                val detail = directory.fetch(vod.vodId)
                ensureActive(); if (ticket != version) return@launch
                series = detail
                val history = library.findHistory(source, vod.vodId)
                val (group, index) = aim ?: DramaRules.initial(detail.groups, history?.groupIndex ?: -1,
                    history?.episodeIndex ?: -1, history?.episodeUrl.orEmpty()) ?: error("empty directory")
                val track = detail.groups[group]; val entry = track.episodes[index]
                require(entry.url.isNotBlank())
                line = group; episode = index; requested = group to index
                val old = player.activeItem()
                val position = when {
                    old?.matches(source, vod.vodId, group, index) == true && old.episodeToken == entry.url ->
                        DramaRules.position(true, player.kernel.positionMs, player.kernel.durationMs)
                    same && group != old?.groupIndex && index == old?.episodeIndex && old?.vodId == vod.vodId && old.sourceId == source ->
                        DramaRules.position(true, player.kernel.positionMs, player.kernel.durationMs)
                    else -> DramaRules.position(history?.episodeUrl == entry.url && history.groupIndex == group && history.episodeIndex == index,
                        history?.positionMs ?: 0, history?.durationMs ?: 0)
                }
                lease = PlaybackSource.newKey()
                val origin = site.origin
                val data = withTimeout(45000L) {
                    PlaybackSource.resolve(source, origin.extend, track.name, entry.url, lease, origin.pythonPath,
                        origin.site, origin.kind, vod.vodId)
                }
                ensureActive(); if (version != ticket || player.isStopped) return@launch
                require(data.url.startsWith("https://", true) || data.url.startsWith("http://", true))
                val item = PlaybackItem(detail.vod.vodName, entry.name, data, source, vod.vodId, group, index,
                    entry.url, position, detail.vod, detail.groups, origin.extend, lease, origin.pythonPath, origin.site, origin.kind)
                player.accept(item, force = force)
                accepted = lease; lease = ""
            } catch (e: Exception) {
                ensureActive()
                if (version == ticket) error = when {
                    e is TimeoutCancellationException -> "加载超时，请重试"
                    series == null -> "暂时没有取得剧集目录"
                    else -> "这集暂时无法播放，可重试或换线路"
                }
            } finally {
                if (lease.isNotBlank()) PlaybackSource.release(lease)
                if (ticket == version) { loading = false; if (!player.isStopped) player.endManualSelection() }
            }
        }
    }
    fun close() {
        if (closed) return
        closed = true; foreground = false
        ++version; job?.cancel(); job = null; accepted = null; loading = false
        bound?.takeUnless { it.isStopped }?.endManualSelection()
        bound = null
        CoroutineScope(Dispatchers.IO).launch { runCatching { directory.close() } }
    }
}
