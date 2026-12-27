package dev.yingzhou.app.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.IncognitoMode
import dev.yingzhou.app.data.LibraryStore
import dev.yingzhou.app.data.LoadState
import dev.yingzhou.app.data.PlayGroup
import dev.yingzhou.app.data.PlayUrlParser
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.data.YingzhouException
import dev.yingzhou.app.diagnostics.PerfTrace
import dev.yingzhou.app.player.PlaybackChainRules
import dev.yingzhou.app.recommendation.EnrichedTitleDetail
import dev.yingzhou.app.recommendation.TitleDetailRepository
import dev.yingzhou.app.recommendation.TitleDetailRules
import dev.yingzhou.app.recommendation.TmdbMatchStore
import dev.yingzhou.app.ui.player.SourceSearchResolver
import dev.yingzhou.app.ui.player.SourceSearchResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DetailViewModel : ViewModel() {

    private val repo = AppGraph.content
    private val library = AppGraph.library

    private val _state = MutableStateFlow<LoadState<Vod>>(LoadState.Idle)
    val state: StateFlow<LoadState<Vod>> = _state.asStateFlow()

    private val _groups = MutableStateFlow<List<PlayGroup>>(emptyList())
    val groups: StateFlow<List<PlayGroup>> = _groups.asStateFlow()

    private val _selectedGroup = MutableStateFlow(0)
    val selectedGroup: StateFlow<Int> = _selectedGroup.asStateFlow()

    private val _selectedEpisode = MutableStateFlow(0)
    val selectedEpisode: StateFlow<Int> = _selectedEpisode.asStateFlow()

    private val _resume =
        MutableStateFlow<PlaybackChainRules.ResumeDecision?>(null)
    val resume: StateFlow<PlaybackChainRules.ResumeDecision?> =
        _resume.asStateFlow()

    private var historyGroup = -1
    private var historyEpisode = -1
    private var historyPositionMs = 0L
    private var historyDurationMs = 0L

    private var loadedSourceId = ""
    private var loadedKey = ""

    private val _isFavorite = MutableStateFlow(false)
    val isFavorite: StateFlow<Boolean> = _isFavorite.asStateFlow()

    private val _detail = MutableStateFlow<EnrichedTitleDetail?>(null)
    val detail: StateFlow<EnrichedTitleDetail?> = _detail.asStateFlow()

    private val _enriching = MutableStateFlow(false)
    val enriching: StateFlow<Boolean> = _enriching.asStateFlow()

    private val _sourceId = MutableStateFlow("")
    val sourceId: StateFlow<String> = _sourceId.asStateFlow()

    // 22轮27：收藏/手动匹配刷新失败给一次性提示，不再静默无反馈。
    private val _message = MutableStateFlow("")
    val message: StateFlow<String> = _message.asStateFlow()
    fun clearMessage() { _message.value = "" }

    private var generation = 0
    private var enrichGeneration = 0
    private var loadJob: Job? = null
    private var enrichJob: Job? = null
    private var favoriteBusy = false

    private fun refreshResume() {
        val groupIndex = _selectedGroup.value
        val urls = _groups.value.getOrNull(groupIndex)
            ?.episodes?.map { it.url }.orEmpty()

        val validHistoryIndex = historyEpisode.takeIf { index ->
            historyGroup == groupIndex &&
                index in urls.indices &&
                urls[index].isNotBlank()
        }

        val decision = PlaybackChainRules.resumeDecision(
            urls,
            validHistoryIndex,
            if (validHistoryIndex != null) historyPositionMs else 0L,
            if (validHistoryIndex != null) historyDurationMs else 0L,
        )

        _resume.value = decision
        _selectedEpisode.value = decision?.episodeIndex
            ?.takeIf { it in urls.indices && urls[it].isNotBlank() }
            ?: PlaybackChainRules.nearestPlayable(urls, 0)
            ?: 0
    }

    private fun resetForNewTitle() {
        loadedSourceId = ""
        _groups.value = emptyList()
        _selectedGroup.value = 0
        _selectedEpisode.value = 0
        _resume.value = null
        _detail.value = null
        _isFavorite.value = false

        historyGroup = -1
        historyEpisode = -1
        historyPositionMs = 0L
        historyDurationMs = 0L
    }

    private fun hasPlayableEpisode(group: PlayGroup): Boolean =
        group.episodes.any { it.url.isNotBlank() }

    private fun chooseDefaultGroup(
        groups: List<PlayGroup>,
        lastLine: String,
        sourceId: String = "",
    ): Int {
        if (groups.isEmpty()) return 0

        // 健康择优：默认首线按 LineHealth 历史成功率+lineRank 综合分选，
        // 不再只看线路名（上次刚失败的线下次还当首线是起播慢主因之一）。
        val health = if (sourceId.isBlank()) emptyMap() else runCatching {
            dev.yingzhou.app.data.LineHealthStore(
                AppGraph.settings.applicationContext).healthFor(sourceId, groups)
        }.getOrDefault(emptyMap())
        val best = dev.yingzhou.app.data.identity.IdentityWiring.pickStartupGroup(
            groups, episodeIndex = 0, healthByGroup = health,
            nowMs = System.currentTimeMillis(),
        ).takeIf { it in groups.indices } ?: PlaybackChainRules.bestGroupIndex(
            groups.map { group ->
                group.name to group.episodes.map { it.url }
            },
        )

        val playableBest = best.takeIf {
            it in groups.indices && hasPlayableEpisode(groups[it])
        } ?: groups.indexOfFirst { hasPlayableEpisode(it) }

        if (playableBest !in groups.indices) return 0

        val remembered = groups.indexOfFirst {
            it.name == lastLine && hasPlayableEpisode(it)
        }

        if (remembered !in groups.indices) return playableBest
        // 记住的线近期老失败：不优先，落健康择优首线。
        val rememberedHealth = health[remembered]
        if (!dev.yingzhou.app.player.StartupLineRules.rememberedUsable(
                rememberedHealth?.successRate,
                rememberedHealth?.lastFailedAtMs ?: 0L,
                System.currentTimeMillis(),
            )) return playableBest

        val rememberedGroup = groups[remembered]
        val bestGroup = groups[playableBest]

        val rememberedRank = PlaybackChainRules.lineRank(
            rememberedGroup.name,
            rememberedGroup.episodes.firstOrNull {
                it.url.isNotBlank()
            }?.url.orEmpty(),
        )

        val bestRank = PlaybackChainRules.lineRank(
            bestGroup.name,
            bestGroup.episodes.firstOrNull {
                it.url.isNotBlank()
            }?.url.orEmpty(),
        )

        return if (rememberedRank <= bestRank) remembered else playableBest
    }

    /**
     * 仅恢复有效历史线路。
     * 重返已加载页面时，历史没有变化就保留用户手动选择的线路。
     */
    private fun restoreHistory(
        vod: Vod,
        sourceId: String,
        fallbackGroup: Int,
        returning: Boolean = false,
    ) {
        val previous = library.findHistory(sourceId, vod.vodId)
        // 元数据历史（只开过详情没播过）的 0/0 是默认值不是坐标：
        // 整体按无历史处理，不抢占默认/手动线路（兼容旧 0/0 数据）。
        val playable = previous?.takeUnless { it.isMetadataOnly }
        val nextGroup = playable?.groupIndex ?: -1
        val nextEpisode = playable?.episodeIndex ?: -1
        val nextPosition = (playable?.positionMs ?: 0L).coerceAtLeast(0L)
        val nextDuration = (playable?.durationMs ?: 0L).coerceAtLeast(0L)

        val changed = nextGroup != historyGroup ||
            nextEpisode != historyEpisode ||
            nextPosition != historyPositionMs ||
            nextDuration != historyDurationMs

        if (returning && !changed) return

        val groups = _groups.value
        val validHistoryGroup = nextGroup.takeIf { index ->
            index in groups.indices && hasPlayableEpisode(groups[index])
        }

        val validFallback = fallbackGroup.takeIf { it in groups.indices } ?: 0

        // 只写过详情元数据、尚无实际播放时，不抢占默认/当前手动线路。
        val metadataOnly = previous?.isMetadataOnly == true

        _selectedGroup.value = if (metadataOnly) {
            validFallback
        } else {
            validHistoryGroup ?: validFallback
        }

        historyGroup = validHistoryGroup ?: -1
        historyEpisode = nextEpisode
        historyPositionMs = nextPosition
        historyDurationMs = nextDuration

        refreshResume()
    }

    fun load(
        vodId: String,
        force: Boolean = false,
        searchTarget: SourceSearchResult? = null,
        listing: Vod? = null,
    ) {
        val sourceId = searchTarget?.origin?.sourceId
            ?: library.currentSourceId()
        val key = "$sourceId\u0000$vodId"

        if (!force && loadedKey == key) {
            if (_state.value is LoadState.Loading &&
                loadJob?.isActive == true
            ) {
                return
            }

            val existing = (_state.value as? LoadState.Success<Vod>)?.data
            if (existing != null) {
                restoreHistory(
                    vod = existing,
                    sourceId = sourceId,
                    fallbackGroup = _selectedGroup.value,
                    returning = true,
                )
                _isFavorite.value = library.isFavorite(
                    sourceId,
                    existing.vodId,
                )
                return
            }
        }

        val changedTitle = loadedKey != key
        loadedKey = key
        generation++
        enrichGeneration++

        val gen = generation
        loadJob?.cancel()
        enrichJob?.cancel()
        _enriching.value = false
        _state.value = LoadState.Loading

        // 同片重试保留已有资料，跨片时清理全部关联状态。
        if (changedTitle) resetForNewTitle()

        val perfFirst = PerfTrace.begin("detail-first-screen")
        loadJob = viewModelScope.launch {
            try {
                val rawVod = if (searchTarget != null) {
                    val resolver = SourceSearchResolver()
                    try {
                        resolver.detail(searchTarget)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (searchTarget.vod.vodPlayUrl.isNotBlank()) {
                            searchTarget.vod
                        } else {
                            throw e
                        }
                    } finally {
                        resolver.close()
                    }
                } else {
                    repo.detail(vodId)
                }

                if (gen != generation) return@launch

                // 详情接口常不回封面/类型：用列表卡快照补齐展示字段，
                // 漫画封面不再进详情就丢（线路/集地址仍以详情为准）。
                val vod = rawVod?.let { detail ->
                    listing?.takeIf { it.vodId == detail.vodId || it.vodId == vodId }
                        ?.let { detail.copy(
                            vodPic = detail.vodPic.ifBlank { it.vodPic },
                            vodPicHeaders = if (detail.vodPic.isBlank()) it.vodPicHeaders
                                else detail.vodPicHeaders.ifBlank { it.vodPicHeaders },
                            vodBackdrop = detail.vodBackdrop.ifBlank { it.vodBackdrop },
                            contentType = detail.contentType.ifBlank { it.contentType },
                            typeName = detail.typeName.ifBlank { it.typeName },
                            vodRemarks = detail.vodRemarks.ifBlank { it.vodRemarks },
                            vodClass = detail.vodClass.ifBlank { it.vodClass },
                        ) } ?: detail
                }
                if (vod == null) {
                    _state.value = LoadState.Failure(
                        "没有取到详情",
                        "数据源对 id=$vodId 返回了空列表。",
                    )
                    return@launch
                }

                val lastLine = AppGraph.settings.lastPlayLine
                val parsed = withContext(Dispatchers.Default) {
                    val groups = PlayUrlParser.parse(
                        vod.vodPlayFrom,
                        vod.vodPlayUrl,
                    )
                    groups to chooseDefaultGroup(groups, lastLine, sourceId)
                }

                if (gen != generation) return@launch

                if (searchTarget == null &&
                    sourceId != library.currentSourceId()
                ) {
                    _state.value = LoadState.Failure(
                        "站源已切换",
                        "加载期间切换了站源，请返回后在当前站源重新打开。",
                    )
                    return@launch
                }

                loadedSourceId = sourceId
                _sourceId.value = sourceId
                _groups.value = parsed.first

                restoreHistory(
                    vod = vod,
                    sourceId = sourceId,
                    fallbackGroup = parsed.second,
                )

                _isFavorite.value = library.isFavorite(sourceId, vod.vodId)
                _detail.value = TitleDetailRules.merge(vod, null, null)
                _enriching.value = true
                _state.value = LoadState.Success(vod)
                PerfTrace.end("detail-first-screen", perfFirst, "详情数据就绪", vod.vodName)

                // 文件夹条目正常不进详情（导航层已分发）；万一源在详情里回
                // folder 标记，也不写历史、不做 TMDB/豆瓣补齐、不预载假选集。
                // py 小说/漫画不做 TMDB/豆瓣补齐、不预载播放集（书籍详情分流）。
                val bookForm = dev.yingzhou.app.reader.PyBookDetailRules
                    .form(vod, parsed.first)
                if (!vod.isFolder) {
                    recordHistory(vod, sourceId)
                    if (dev.yingzhou.app.reader.PyBookDetailRules.isBook(bookForm)) {
                        _enriching.value = false
                    } else {
                        startEnrichment(vod, gen)
                        if (searchTarget == null) prefetchSelectedEpisode(vod)
                    }
                } else {
                    _enriching.value = false
                }
                // 全局预载层：详情页空闲时预热历史/收藏（内部节流+WiFi 门控）。
                dev.yingzhou.app.player.PreloadCoordinator.warmGlobal(
                    AppGraph.settings.applicationContext)
            } catch (e: CancellationException) {
                throw e
            } catch (e: YingzhouException) {
                if (gen == generation) {
                    _enriching.value = false
                    _state.value = LoadState.Failure(
                        e.message ?: "详情加载失败",
                        e.detail,
                    )
                }
            } catch (e: Exception) {
                if (gen == generation) {
                    _enriching.value = false
                    _state.value = LoadState.Failure(
                        "详情加载失败",
                        dev.yingzhou.app.diagnostics.HumanError.sanitize(e.message, "网络或站源异常，可重试或换站源搜同名"),
                    )
                }
            }
        }
    }

    /**
     * 首次补齐和手动刷新共用一个任务。
     * 设置保存可能发生在首次补齐尚未结束时，单独校验补齐代际。
     */
    private fun startEnrichment(vod: Vod, detailGeneration: Int, forceTmdb: Boolean = false) {
        enrichGeneration++
        val requestGeneration = enrichGeneration

        enrichJob?.cancel()
        _enriching.value = true

        val perfEnrich = PerfTrace.begin("detail-enrich")
        enrichJob = viewModelScope.launch {
            try {
                val ctx = AppGraph.settings.applicationContext
                val override = TmdbMatchStore(ctx).override(
                    loadedSourceId.ifBlank { library.currentSourceId() }, vod.vodId)
                val enriched = TitleDetailRepository(ctx)
                    .enrich(vod, forceTmdb, override)

                if (detailGeneration == generation &&
                    requestGeneration == enrichGeneration
                ) {
                    _detail.value = enriched
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 外部资料失败时保留已展示的站点资料或上次有效资料；
                // 手动匹配/解除匹配触发的刷新失败要明说（22轮27）。
                if (forceTmdb && detailGeneration == generation &&
                    requestGeneration == enrichGeneration) {
                    _message.value = "资料刷新失败，已保留当前详情，可稍后重试"
                }
            } finally {
                if (detailGeneration == generation &&
                    requestGeneration == enrichGeneration
                ) {
                    _enriching.value = false
                    PerfTrace.end("detail-enrich", perfEnrich, "TMDB/豆瓣补齐", vod.vodName)
                } else {
                    PerfTrace.cancel("detail-enrich", perfEnrich)
                }
            }
        }
    }

    /** 手动匹配（详情 ⓘ 内发起）：绕过类目跳过，失败仍静默。 */
    fun refreshEnriched() {
        val vod = (_state.value as? LoadState.Success<Vod>)?.data ?: return
        startEnrichment(vod, generation, forceTmdb = true)
    }

    /**
     * 优化04：内联播放退出后重读历史续播（集号/进度/线路以播放器
     * 保存的为准），详情页高亮与继续播放键不再停在进页时的旧续播集。
     */
    fun refreshResumeFromHistory() {
        val vod = (_state.value as? LoadState.Success<Vod>)?.data ?: return
        restoreHistory(
            vod = vod,
            sourceId = loadedSourceId.ifBlank { library.currentSourceId() },
            fallbackGroup = _selectedGroup.value,
            returning = true,
        )
    }

    fun selectGroup(index: Int) {
        val group = _groups.value.getOrNull(index) ?: return
        if (index == _selectedGroup.value) return

        _selectedGroup.value = index
        refreshResume()

        if (hasPlayableEpisode(group) && IncognitoMode.shouldRecord) {
            AppGraph.settings.lastPlayLine = group.name
        }
        // 换线后预载目标跟着换：新线路选中集取链+头部后台先备好。
        (_state.value as? LoadState.Success<Vod>)?.data?.let { prefetchSelectedEpisode(it) }
    }

    /**
     * 详情页预载层：详情打开（或换线）后，后台预取当前选中集的
     * 取链与媒体头部，点播放直接起播。只无状态站源（CMS/T4/LIVE），
     * py/jar 绑播放槽位不碰；开关/网络/流量策略在协调器内门控。
     */
    private fun prefetchSelectedEpisode(vod: Vod) {
        val group = _groups.value.getOrNull(_selectedGroup.value) ?: return
        val episode = group.episodes.getOrNull(_selectedEpisode.value)
            ?.takeIf { it.url.isNotBlank() }
            ?: group.episodes.firstOrNull { it.url.isNotBlank() } ?: return
        val kind = repo.activeKind?.name ?: return
        // 优化23：extend 必须与点播放时同口径（站点 extend + 网盘凭据
        // 分发），否则取址缓存键指纹不同，预载进缓存的直链点播时不命中，
        // 预载白跑。旧版传 settings.sourceExtend（py 源的 extend），
        // 订阅站恒为空串，与播放路径不一致。
        val site = repo.selectedSite()
        val playExtend = dev.yingzhou.app.cloudpan.CloudPanCredentialDistributor
            .distributeForSite(site?.name.orEmpty(), site?.api.orEmpty(),
                site?.extend ?: AppGraph.settings.sourceExtend,
                dev.yingzhou.app.cloudpan.CloudPanStore(
                    AppGraph.settings.applicationContext))
        dev.yingzhou.app.player.PreloadCoordinator.prefetchDetailEpisode(
            context = AppGraph.settings.applicationContext,
            sourceId = loadedSourceId.ifBlank { library.currentSourceId() },
            extend = playExtend,
            flag = group.name,
            token = episode.url,
            site = site,
            kind = kind,
            vodId = vod.vodId,
        )
    }

    fun toggleFavorite() {
        val vod = (_state.value as? LoadState.Success<Vod>)?.data ?: return
        if (favoriteBusy) return

        favoriteBusy = true
        val sourceId = loadedSourceId.ifBlank { library.currentSourceId() }
        val keyAtStart = loadedKey
        val genAtStart = generation

        viewModelScope.launch {
            try {
                val favorite = withContext(Dispatchers.IO) {
                    if (library.isFavorite(sourceId, vod.vodId)) {
                        library.removeFavorite(sourceId, vod.vodId)
                    } else {
                        library.addFavorite(
                            LibraryStore.FavoriteEntry(
                                sourceId = sourceId,
                                vodId = vod.vodId,
                                vodName = vod.vodName,
                                vodPic = vod.vodPic,
                                vodRemarks = vod.vodRemarks,
                                typeName = vod.typeName,
                                vodTag = vod.vodTag,
                            ),
                        )
                    }
                    library.isFavorite(sourceId, vod.vodId)
                }

                if (loadedKey == keyAtStart &&
                    generation == genAtStart
                ) {
                    _isFavorite.value = favorite
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 写入失败时不提前反转收藏状态，并明说失败（22轮27）。
                if (loadedKey == keyAtStart && generation == genAtStart) {
                    _message.value = "收藏保存失败，请重试"
                }
            } finally {
                favoriteBusy = false
            }
        }
    }

    /** 更新影片资料，保留播放器准确保存的集号与进度。 */
    private fun recordHistory(vod: Vod, sourceId: String) {
        // 无痕模式：详情打开不记历史（已有历史原样保留）。
        if (IncognitoMode.isEnabled) return
        synchronized(library) {
            val old = library.findHistory(sourceId, vod.vodId)
            library.upsertHistory(
                (old ?: LibraryStore.HistoryEntry(
                    sourceId = sourceId,
                    vodId = vod.vodId,
                )).copy(
                    vodName = vod.vodName,
                    vodPic = vod.vodPic,
                    vodRemarks = vod.vodRemarks,
                    typeName = vod.typeName,
                    vodTag = vod.vodTag,
                ),
            )
        }
    }
}
