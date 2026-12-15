package dev.yingzhou.app.ui.home

import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.yingzhou.app.data.LocalSource

/** A local drag preview; only a completed gesture commits a full permutation to the store. */
internal class SitePickerDragState {
    var id by mutableStateOf<String?>(null)
        private set
    var ids by mutableStateOf<List<String>>(emptyList())
        private set
    var pointerY by mutableFloatStateOf(0f)
    var originalEntries: List<LocalSource> = emptyList()
        private set
    private var grabOffset = 0f

    fun start(sourceId: String, entries: List<LocalSource>, visibleIds: List<String>, info: LazyListLayoutInfo, y: Float) {
        val item = info.visibleItemsInfo.firstOrNull { it.key == sourceId } ?: return
        if (sourceId !in visibleIds) return
        originalEntries = entries.toList()
        ids = visibleIds.toList()
        pointerY = y
        grabOffset = y - item.offset
        id = sourceId
    }

    fun translation(info: LazyListLayoutInfo): Float {
        val item = info.visibleItemsInfo.firstOrNull { it.key == id } ?: return 0f
        return pointerY - grabOffset - item.offset
    }

    fun hitTest(info: LazyListLayoutInfo) {
        val sourceId = id ?: return
        if (info.viewportEndOffset <= info.viewportStartOffset) return
        val y = pointerY.coerceIn(info.viewportStartOffset.toFloat(), info.viewportEndOffset - 1f)
        val hit = info.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size } ?: return
        val hitId = hit.key as? String ?: return
        val from = ids.indexOf(sourceId)
        val to = ids.indexOf(hitId)
        if (from < 0 || to < 0 || from == to) return
        val middle = hit.offset + hit.size / 2f
        if ((to > from && y >= middle) || (to < from && y <= middle)) {
            ids = ids.toMutableList().apply { add(to, removeAt(from)) }
        }
    }

    fun cancel() { id = null; ids = emptyList(); originalEntries = emptyList() }
}
