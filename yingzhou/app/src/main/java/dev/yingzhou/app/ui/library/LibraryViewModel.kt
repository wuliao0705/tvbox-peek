package dev.yingzhou.app.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.LibraryStore
import dev.yingzhou.app.diagnostics.HumanError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 片库读取状态：首载 loading=true（首帧不闪空态冒充「还没有记录」）；
 * 历史/收藏各自的失败原因分开记（失败不冒充空列表，页面给原因+重试）；
 * quarantined=存在被隔离的损坏原文（LibraryStore.hasQuarantinedCorruption），
 * 页面横幅提示已隔离可抢救，不再零调用静默。
 */
data class LibraryLoadState(
    val loading: Boolean = true,
    val historyError: String? = null,
    val favoritesError: String? = null,
    val quarantined: Boolean = false,
)

/** 片库主体三态（纯函数便于单测）：有数据时刷新/失败都不遮列表，横幅另行提示。 */
internal enum class LibraryBodyState { LOADING, ERROR, LIST }

internal fun libraryBodyState(loading: Boolean, error: String?, count: Int): LibraryBodyState =
    when {
        count > 0 -> LibraryBodyState.LIST
        loading -> LibraryBodyState.LOADING
        error != null -> LibraryBodyState.ERROR
        else -> LibraryBodyState.LIST
    }

/** 历史 / 收藏列表 ViewModel（底栏两个页共用，再加「我的」入口信息）。 */
class LibraryViewModel : ViewModel() {

    private val library = AppGraph.library

    private val _history = MutableStateFlow<List<LibraryStore.HistoryEntry>>(emptyList())
    val history: StateFlow<List<LibraryStore.HistoryEntry>> = _history.asStateFlow()

    private val _favorites = MutableStateFlow<List<LibraryStore.FavoriteEntry>>(emptyList())
    val favorites: StateFlow<List<LibraryStore.FavoriteEntry>> = _favorites.asStateFlow()

    private val _loadState = MutableStateFlow(LibraryLoadState())
    val loadState: StateFlow<LibraryLoadState> = _loadState.asStateFlow()

    private var refreshGeneration = 0

    fun refresh() {
        val gen = ++refreshGeneration
        _loadState.update { it.copy(loading = true) }
        viewModelScope.launch {
            // 历史与收藏独立隔离：一边读取异常不阻断另一边、不崩页；
            // 代际校验防旧快照在删除后回写把已删条目复活。
            // 失败原因写入 loadState（旧版吞成 null，空列表冒充「还没有记录」）。
            try {
                val history = try {
                    withContext(Dispatchers.IO) { library.history() }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    if (gen == refreshGeneration) _loadState.update {
                        it.copy(historyError = HumanError.describe(e, "观看历史读取失败"))
                    }
                    null
                }
                if (gen == refreshGeneration && history != null) {
                    _history.value = history
                    _loadState.update { it.copy(historyError = null) }
                }
                val favorites = try {
                    withContext(Dispatchers.IO) { library.favorites() }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    if (gen == refreshGeneration) _loadState.update {
                        it.copy(favoritesError = HumanError.describe(e, "收藏读取失败"))
                    }
                    null
                }
                if (gen == refreshGeneration && favorites != null) {
                    _favorites.value = favorites
                    _loadState.update { it.copy(favoritesError = null) }
                }
                // 损坏隔离检测只读调用（LibraryStore 归组 A 改坐标逻辑，这里不碰）；
                // 读取本身会触发隔离落盘，读完再查才查得到本次新隔离的。
                val quarantined = try {
                    withContext(Dispatchers.IO) { library.hasQuarantinedCorruption() }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { null }
                if (gen == refreshGeneration && quarantined != null) {
                    _loadState.update { it.copy(quarantined = quarantined) }
                }
            } finally {
                if (gen == refreshGeneration) {
                    _loadState.update { it.copy(loading = false) }
                }
            }
        }
    }

    fun removeHistory(sourceId: String, vodId: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { library.removeHistory(sourceId, vodId) }
            refresh()
        }
    }

    fun removeFavorite(sourceId: String, vodId: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { library.removeFavorite(sourceId, vodId) }
            refresh()
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { library.clearHistory() }
            refresh()
        }
    }

    fun clearFavorites() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { library.clearFavorites() }
            refresh()
        }
    }
}
