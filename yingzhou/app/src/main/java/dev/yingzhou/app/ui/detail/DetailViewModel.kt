package dev.yingzhou.app.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.LibraryStore
import dev.yingzhou.app.data.LoadState
import dev.yingzhou.app.data.PlayGroup
import dev.yingzhou.app.data.PlayUrlParser
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.data.YingzhouException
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

    /** 历史续播集（无历史为 0）；「继续播放」与选集高亮都跟它走。 */
    private val _selectedEpisode = MutableStateFlow(0)
    val selectedEpisode: StateFlow<Int> = _selectedEpisode.asStateFlow()

    /** 详情实际所属源（跨源搜索/推荐时不是当前源），收藏与历史按它记。 */
    private var loadedSourceId: String = ""

    private val _isFavorite = MutableStateFlow(false)
    val isFavorite: StateFlow<Boolean> = _isFavorite.asStateFlow()

    /** 豆瓣/TMDB 补齐后的详情资料；先站点数据、补齐到达后替换，失败保持站点数据。 */
    private val _detail = MutableStateFlow<dev.yingzhou.app.recommendation.EnrichedTitleDetail?>(null)
    val detail: StateFlow<dev.yingzhou.app.recommendation.EnrichedTitleDetail?> = _detail.asStateFlow()

    /** 上次加载的「源指纹 + vodId」组合键；跨源/跨片时强制重新加载。 */
    private var loadedKey: String = ""

    /** 加载代际计数器：旧响应不覆盖新状态。 */
    private var generation = 0
    private var loadJob: Job? = null

    fun load(vodId: String, force: Boolean = false, searchTarget: SourceSearchResult? = null) {
        // 跨源搜索/推荐带来的条目按其原源取详情，不能拿当前源的同 id 条目顶替。
        val sourceId = searchTarget?.origin?.sourceId ?: library.currentSourceId()
        val key = "$sourceId\u0000$vodId"
        if (!force && loadedKey == key && _state.value is LoadState.Success<*>) return
        loadedKey = key
        generation++
        val gen = generation
        loadJob?.cancel()
        _state.value = LoadState.Loading
        // 重开详情不提前清空 groups/selectedGroup：保持上一片可续播信息，
        // 失败时也不会丢；成功后再覆盖。
        loadJob = viewModelScope.launch {
            try {
                val vod = if (searchTarget != null) {
                    val resolver = SourceSearchResolver()
                    try {
                        resolver.detail(searchTarget)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // 搜索结果本身已带选集时详情接口失败不挡路，用结果条目展示。
                        if (searchTarget.vod.vodPlayUrl.isNotBlank()) searchTarget.vod else throw e
                    } finally {
                        resolver.close()
                    }
                } else repo.detail(vodId)
                if (vod == null) {
                    if (gen == generation) {
                        _state.value = LoadState.Failure(
                            "没有取到详情",
                            "数据源对 id=$vodId 返回了空列表。",
                        )
                    }
                    return@launch
                }
                val groups = PlayUrlParser.parse(vod.vodPlayFrom, vod.vodPlayUrl)
                val lastLine = AppGraph.settings.lastPlayLine
                val idx = groups.indexOfFirst { it.name == lastLine }
                if (gen != generation) return@launch
                if (searchTarget == null && sourceId != library.currentSourceId()) return@launch
                loadedSourceId = sourceId
                _groups.value = groups
                val previous = library.findHistory(sourceId, vod.vodId)
                _selectedGroup.value = previous?.groupIndex?.takeIf { it in groups.indices } ?: if (idx >= 0) idx else 0
                val episodeCount = groups.getOrNull(_selectedGroup.value)?.episodes?.size ?: 0
                _selectedEpisode.value = if (previous != null && _selectedGroup.value == previous.groupIndex)
                    previous.episodeIndex.takeIf { it in 0 until episodeCount } ?: 0 else 0
                _state.value = LoadState.Success(vod)
                _isFavorite.value = library.isFavorite(sourceId, vod.vodId)
                recordHistory(vod, sourceId)
                _detail.value = dev.yingzhou.app.recommendation.TitleDetailRules.merge(vod, null, null)
                // 外部补齐与详情展示并行，失败静默降级，不影响播放按钮与选集。
                launch {
                    val enriched = dev.yingzhou.app.recommendation.TitleDetailRepository(
                        AppGraph.settings.applicationContext
                    ).enrich(vod)
                    if (gen == generation) _detail.value = enriched
                }
            } catch (e: CancellationException) {
                throw e // 必须重抛，协程取消不能被吞
            } catch (e: YingzhouException) {
                if (gen == generation) {
                    _state.value = LoadState.Failure(e.message ?: "详情加载失败", e.detail)
                }
            } catch (e: Exception) {
                if (gen == generation) {
                    _state.value = LoadState.Failure(
                        "详情加载失败：${e.javaClass.simpleName}",
                        e.message ?: "",
                    )
                }
            }
        }
    }

    fun selectGroup(index: Int) {
        _selectedGroup.value = index
        val count = _groups.value.getOrNull(index)?.episodes?.size ?: 0
        if (_selectedEpisode.value !in 0 until count) _selectedEpisode.value = 0
        _groups.value.getOrNull(index)?.let { AppGraph.settings.lastPlayLine = it.name }
    }

    fun toggleFavorite() {
        val vod = (_state.value as? LoadState.Success<Vod>)?.data ?: return
        val sourceId = loadedSourceId.ifBlank { library.currentSourceId() }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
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
                        )
                    )
                }
            }
            _isFavorite.value = library.isFavorite(sourceId, vod.vodId)
        }
    }

    private fun refreshFavorite(vod: Vod) {
        val sourceId = library.currentSourceId()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                _isFavorite.value = library.isFavorite(sourceId, vod.vodId)
            }
        }
    }

    /** Update metadata while preserving the exact saved episode and playback progress. */
    private fun recordHistory(vod: Vod, sourceId: String) {
        synchronized(library) {
            val old = library.findHistory(sourceId, vod.vodId)
            library.upsertHistory((old ?: LibraryStore.HistoryEntry(sourceId = sourceId, vodId = vod.vodId)).copy(
                vodName = vod.vodName, vodPic = vod.vodPic,
                vodRemarks = vod.vodRemarks, typeName = vod.typeName,
            ))
        }
    }
}
