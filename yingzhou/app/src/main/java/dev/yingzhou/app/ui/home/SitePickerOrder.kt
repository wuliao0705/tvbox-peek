package dev.yingzhou.app.ui.home

/** Replaces only visible slots, retaining every hidden record at its existing full-list position. */
internal fun sitePickerFullOrder(fullIds: List<String>, visibleIds: List<String>, reordered: List<String>): List<String> {
    require(fullIds.size == fullIds.toSet().size) { "站源列表身份重复，请重试" }
    require(visibleIds.size == visibleIds.toSet().size && fullIds.containsAll(visibleIds)) { "站源列表已变化，请重试" }
    require(reordered.size == visibleIds.size && reordered.toSet() == visibleIds.toSet()) { "排序列表不完整，请重试" }
    val visible = visibleIds.toSet()
    val next = reordered.iterator()
    return fullIds.map { if (it in visible) next.next() else it }
}

/** The store owns selection cleanup; only an actual active removal requires a home content refresh. */
internal suspend fun sitePickerRemove(
    id: String,
    activeId: () -> String,
    remove: suspend (String) -> Unit,
    onContentsChanged: () -> Unit,
) {
    val wasActive = id == activeId()
    remove(id)
    if (wasActive) onContentsChanged()
}
