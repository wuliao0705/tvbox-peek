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
    /** 加载阶段文案（目录/取链/换线），替代无信息转圈（08）。 */
    var loadingStage by mutableStateOf(""); private set
    /** 图集查看器状态：帖子图片类线路不进播放器（08）。 */
    var gallery by mutableStateOf<DramaGallery?>(null); private set
    var galleryBusy by mutableStateOf(false); private set
    private var galleryJob: Job? = null
    private var prefetchJob: Job? = null
    private var prefetchedId = ""
    var error by mutableStateOf(""); private set
    var favorite by mutableStateOf(false); private set
    private var requested: Pair<Int, Int>? = null
    private val source get() = site.origin.sourceId
    private val library get() = AppGraph.library
    private var accepted: String? = null
    private var bound: PlaybackService? = null
    var lastStartupMs by mutableLongStateOf(0L); private set
    companion object {
        // 每源记住上次路线名，换剧/重进仍走用户选的路线。
        private val preferredRoute = mutableMapOf<String, String>()
    }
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
        val track = series?.groups?.getOrNull(group) ?: return
        if (track.episodes.getOrNull(index) == null) return
        if (DramaGalleryRules.isGalleryGroup(track)) { openGallery(group); return }
        galleryWasPlaying = false; closeGallery()
        preferredRoute[site.key] = track.name
        show(player, vod, group to index)
    }
    private var galleryWasPlaying = false
    fun closeGallery() {
        galleryJob?.cancel(); galleryJob = null; gallery = null; galleryBusy = false
        if (galleryWasPlaying) bound?.takeUnless { it.isStopped }?.kernel?.play()
        galleryWasPlaying = false
    }
    /** 打开图集：直链图片直接收，token 型地址逐个还原探测（限并发 4、上限 60 张）。 */
    fun openGallery(group: Int) {
        val detail = series ?: return
        val track = detail.groups.getOrNull(group) ?: return
        galleryWasPlaying = bound?.takeUnless { it.isStopped }
            ?.kernel?.exoPlayer()?.playWhenReady == true
        bound?.takeUnless { it.isStopped }?.kernel?.pause()
        galleryJob?.cancel()
        galleryBusy = true
        galleryJob = scope.launch {
            try {
                val origin = site.origin
                val entries = track.episodes.filter { it.url.isNotBlank() }.take(60)
                val gate = kotlinx.coroutines.sync.Semaphore(4)
                val resolved = coroutineScope {
                    entries.map { entry -> async {
                        gate.acquire()
                        try {
                            if (DramaGalleryRules.isImageUrl(entry.url)) entry.url to emptyMap<String, String>()
                            else {
                                val lease = PlaybackSource.newKey()
                                try {
                                    val data = withTimeout(20000L) {
                                        PlaybackSource.resolve(source, origin.extend, track.name,
                                            entry.url, lease, origin.pythonPath, origin.site,
                                            origin.kind, detail.vod.vodId)
                                    }
                                    if (DramaGalleryRules.isImageUrl(data.url) ||
                                        data.contentType.startsWith("image/", true))
                                        data.url to data.header else null
                                } finally { PlaybackSource.release(lease) }
                            }
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { null }
                        finally { gate.release() }
                    } }.awaitAll()
                }.filterNotNull()
                ensureActive()
                if (card?.vodId != detail.vod.vodId) return@launch
                if (resolved.isEmpty()) error = "图集暂时打不开，可换线路观看"
                else gallery = DramaGallery(detail.vod.vodName, track.name,
                    resolved.map { it.first }.distinct(),
                    resolved.firstOrNull { it.second.isNotEmpty() }?.second.orEmpty())
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "图集暂时打不开，可换线路观看" }
            finally { galleryBusy = false }
        }
    }
    /** 预载下一条详情目录（只一条、切条取消），滑到即播少等一趟目录（08）。 */
    fun prefetch(vod: Vod?) {
        if (closed || vod == null || vod.vodId.isBlank() || vod.vodId == prefetchedId ||
            vod.vodId == card?.vodId) return
        prefetchedId = vod.vodId
        prefetchJob?.cancel()
        prefetchJob = scope.launch {
            try { directory.fetch(vod.vodId) }
            catch (e: CancellationException) { throw e } catch (_: Exception) { }
        }
    }
    /** 加载太久/失败时换下一条视频线路同集（图集跳过）。 */
    fun chooseNextRoute(player: PlaybackService) {
        val groups = series?.groups ?: return
        val order = DramaRules.routeOrder(groups, line)
        val next = order.firstOrNull { it != line } ?: return
        choose(player, next, episode.coerceIn(0, (groups[next].episodes.size - 1).coerceAtLeast(0)))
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
        if (!same) { galleryWasPlaying = false; closeGallery() }
        val ticket = ++version
        job?.cancel()
        if (!sameBinding) bound?.takeUnless { it.isStopped }?.let {
            it.endManualSelection(); it.saveProgress(); it.kernel.pause()
        }
        bound = player
        player.beginManualSelection(); player.saveProgress(); player.kernel.pause()
        card = vod; loading = true; loadingStage = "正在取得剧集目录"; accepted = null; requested = aim; error = ""
        if (!same) { series = null; line = 0; episode = 0 }
        favorite = library.isFavorite(source, vod.vodId)
        job = scope.launch {
            var lease = ""
            val startedAt = System.currentTimeMillis()
            try {
                val detail = directory.fetch(vod.vodId)
                ensureActive(); if (ticket != version) return@launch
                series = detail
                // 只有图集、没有视频线路：直接开图集，不进播放器假加载（08）。
                if (DramaRules.routeOrder(detail.groups, -1).isEmpty()) {
                    val galleryIndex = detail.groups.indexOfFirst { DramaGalleryRules.isGalleryGroup(it) }
                    if (galleryIndex >= 0) {
                        line = galleryIndex; episode = 0; requested = galleryIndex to 0
                        loading = false; loadingStage = ""
                        openGallery(galleryIndex)
                        return@launch
                    }
                }
                val history = library.findHistory(source, vod.vodId)
                val preferredRaw = DramaRules.routeIndexByName(detail.groups, preferredRoute[site.key].orEmpty())
                val preferred = preferredRaw.takeIf {
                    it >= 0 && !DramaGalleryRules.isGalleryGroup(detail.groups[it]) } ?: -1
                val (rawGroup, rawIndex) = aim ?: run {
                    val base = DramaRules.initial(detail.groups, history?.groupIndex ?: -1,
                        history?.episodeIndex ?: -1, history?.episodeUrl.orEmpty()) ?: error("empty directory")
                    if (preferred >= 0) preferred to base.second.coerceIn(detail.groups[preferred].episodes.indices)
                    else base
                }
                // 目录缩水（源更新集数变少）时旧坐标越界：钳到合法范围，
                // 否则通用错误 + retry 同一坐标死循环。
                val group = rawGroup.coerceIn(detail.groups.indices)
                val index = rawIndex.coerceIn(detail.groups[group].episodes.indices)
                var track = detail.groups[group]; var entry = track.episodes[index]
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
                val origin = site.origin
                // 选中路线取链失败自动换其他路线同集，不让用户手动试。
                var data: PlayerData? = null
                var lastError: Exception? = null
                var usedGroup = group
                loadingStage = "正在取播放地址"
                for (candidate in DramaRules.routeOrder(detail.groups, group)) {
                    if (candidate != group) loadingStage = "当前线路不通，正在换线"
                    val candTrack = detail.groups[candidate]
                    val candEntry = candTrack.episodes.getOrNull(index) ?: continue
                    if (candEntry.url.isBlank()) continue
                    lease = PlaybackSource.newKey()
                    try {
                        val resolved = withTimeout(45000L) {
                            PlaybackSource.resolve(source, origin.extend, candTrack.name, candEntry.url, lease,
                                origin.pythonPath, origin.site, origin.kind, vod.vodId)
                        }
                        require(resolved.url.startsWith("https://", true) || resolved.url.startsWith("http://", true))
                        data = resolved; usedGroup = candidate; track = candTrack; entry = candEntry
                        break
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) {
                        lastError = e
                        if (lease.isNotBlank()) { PlaybackSource.release(lease); lease = "" }
                    }
                    ensureActive(); if (version != ticket || player.isStopped) return@launch
                }
                val resolvedData = data ?: throw (lastError ?: IllegalStateException("no route"))
                ensureActive(); if (version != ticket || player.isStopped) return@launch
                line = usedGroup; requested = usedGroup to index
                val item = PlaybackItem(detail.vod.vodName, entry.name, resolvedData, source, vod.vodId, usedGroup, index,
                    entry.url, position, detail.vod, detail.groups, origin.extend, lease, origin.pythonPath, origin.site, origin.kind)
                player.accept(item, force = force)
                accepted = lease; lease = ""
                lastStartupMs = System.currentTimeMillis() - startedAt
            } catch (e: Exception) {
                ensureActive()
                if (version == ticket) error = when {
                    e is TimeoutCancellationException -> "加载超时，请重试"
                    series == null -> "暂时没有取得剧集目录"
                    else -> "这集暂时无法播放，可重试或换线路"
                }
            } finally {
                if (lease.isNotBlank()) PlaybackSource.release(lease)
                if (ticket == version) { loading = false; loadingStage = ""; if (!player.isStopped) player.endManualSelection() }
            }
        }
    }
    fun close() {
        if (closed) return
        closed = true; foreground = false
        ++version; job?.cancel(); job = null; galleryJob?.cancel(); prefetchJob?.cancel()
        accepted = null; loading = false; gallery = null
        bound?.takeUnless { it.isStopped }?.endManualSelection()
        bound = null
        CoroutineScope(Dispatchers.IO).launch { runCatching { directory.close() } }
    }
}
