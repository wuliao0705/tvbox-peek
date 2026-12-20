package dev.yingzhou.app.gapfix

import dev.yingzhou.app.data.LibraryStore

/**
 * 收藏/历史合并（纯逻辑）：备份导入、未来多设备同步共用。
 *
 * 背景：现有导入若整表覆盖，换机恢复会冲掉本机更新的进度；
 * 若简单拼接，同一部片多条重复、进度倒退。规则：
 * - 键 = sourceId + vodId（与 LibraryStore 一致，不同源独立）。
 * - 历史冲突整条取 updatedAt 新者（集索引+位置是同一上下文，不能跨集拼最大位置）；
 *   时间相同保留本地，避免旧备份在平局时覆盖。
 * - 收藏冲突取 createdAt 早者（保留最初收藏时间，排序稳定）。
 * - 结果按时间倒序并钳制条数上限（历史默认 500/收藏 1000，与 LibraryStore 一致）。
 */
object LibraryMerge {

    fun mergeHistory(
        local: List<LibraryStore.HistoryEntry>,
        incoming: List<LibraryStore.HistoryEntry>,
        cap: Int = BackupGuard.MAX_HISTORY,
    ): List<LibraryStore.HistoryEntry> {
        val byKey = LinkedHashMap<Pair<String, String>, LibraryStore.HistoryEntry>()
        for (e in local + incoming) {
            if (e.vodId.isBlank()) continue
            val key = e.sourceId to e.vodId
            val old = byKey[key]
            byKey[key] = when {
                old == null -> e
                e.updatedAt > old.updatedAt -> e
                else -> old
            }
        }
        return byKey.values.sortedByDescending { it.updatedAt }.take(cap.coerceAtLeast(0))
    }

    fun mergeFavorites(
        local: List<LibraryStore.FavoriteEntry>,
        incoming: List<LibraryStore.FavoriteEntry>,
        cap: Int = BackupGuard.MAX_FAVORITES,
    ): List<LibraryStore.FavoriteEntry> {
        val byKey = LinkedHashMap<Pair<String, String>, LibraryStore.FavoriteEntry>()
        for (e in local + incoming) {
            if (e.vodId.isBlank()) continue
            val key = e.sourceId to e.vodId
            val old = byKey[key]
            byKey[key] = when {
                old == null -> e
                // createdAt 为 0 视为未知，优先保留有真实时间的
                old.createdAt == 0L && e.createdAt != 0L -> e
                e.createdAt != 0L && e.createdAt < old.createdAt -> e
                else -> old
            }
        }
        return byKey.values.sortedByDescending { it.createdAt }.take(cap.coerceAtLeast(0))
    }
}
