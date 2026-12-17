package dev.yingzhou.app.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.LibraryStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 历史 / 收藏列表 ViewModel（底栏两个页共用，再加「我的」入口信息）。 */
class LibraryViewModel : ViewModel() {

    private val library = AppGraph.library

    private val _history = MutableStateFlow<List<LibraryStore.HistoryEntry>>(emptyList())
    val history: StateFlow<List<LibraryStore.HistoryEntry>> = _history.asStateFlow()

    private val _favorites = MutableStateFlow<List<LibraryStore.FavoriteEntry>>(emptyList())
    val favorites: StateFlow<List<LibraryStore.FavoriteEntry>> = _favorites.asStateFlow()

    private var refreshGeneration = 0

    fun refresh() {
        val gen = ++refreshGeneration
        viewModelScope.launch {
            // 历史与收藏独立隔离：一边读取异常不阻断另一边、不崩页；
            // 代际校验防旧快照在删除后回写把已删条目复活。
            val history = try {
                withContext(Dispatchers.IO) { library.history() }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { null }
            if (gen == refreshGeneration && history != null) _history.value = history
            val favorites = try {
                withContext(Dispatchers.IO) { library.favorites() }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { null }
            if (gen == refreshGeneration && favorites != null) _favorites.value = favorites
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
