package dev.yingzhou.app.reader

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import dev.yingzhou.app.data.getStringSafe
import dev.yingzhou.app.data.getStringSetSafe

/** Reading-only catalog preferences; never changes the homepage selected-source settings. */
data class ReadingSourceSettings(val disabled: Set<String> = emptySet(), val order: List<String> = emptyList(), val selectedId: String = "")
class ReadingSourcePreferences private constructor(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("reading_sources_v1", Context.MODE_PRIVATE)
    private val lock = Any()
    private val mutable = MutableStateFlow(ReadingSourceSettings(
        prefs.getStringSetSafe("disabled", mutableSetOf<String>()).orEmpty().toSet(),
        runCatching { val a = JSONArray(prefs.getStringSafe("order", "[]")); (0 until a.length()).map { a.getString(it) }.distinct() }.getOrDefault(emptyList()),
        prefs.getStringSafe("selected", "").orEmpty()))
    val state: StateFlow<ReadingSourceSettings> = mutable.asStateFlow()
    private suspend fun change(block: (ReadingSourceSettings) -> ReadingSourceSettings) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val next = block(mutable.value)
            check(prefs.edit().putStringSet("disabled", next.disabled).putString("order", JSONArray(next.order).toString())
                .putString("selected", next.selectedId).commit()) { "阅读书源设置保存失败" }
            mutable.value = next
        }
    }
    suspend fun enabled(id: String, enabled: Boolean) = change { it.copy(disabled = if (enabled) it.disabled - id else it.disabled + id) }
    suspend fun select(id: String) = change { it.copy(selectedId = id) }
    suspend fun setEnabled(ids: Collection<String>, enabled: Boolean) = change {
        it.copy(disabled = if (enabled) it.disabled - ids.toSet() else it.disabled + ids)
    }
    /** Persist a full drag-reordered catalog order. */
    suspend fun reorder(ids: List<String>) = change { it.copy(order = ids.distinct()) }
    /** Drop preference traces of deleted sources. */
    suspend fun forget(ids: Collection<String>) = change {
        it.copy(disabled = it.disabled - ids.toSet(), order = it.order - ids.toSet(),
            selectedId = if (it.selectedId in ids) "" else it.selectedId)
    }
    suspend fun move(id: String, direction: Int, catalog: List<String>) = change { old ->
        val ids = catalog.distinct().sortedBy { old.order.indexOf(it).takeIf { n -> n >= 0 } ?: Int.MAX_VALUE }.toMutableList()
        val from = ids.indexOf(id); val to = (from + direction).coerceIn(0, (ids.size - 1).coerceAtLeast(0))
        if (from >= 0 && from != to) ids.add(to, ids.removeAt(from))
        old.copy(order = ids)
    }
    companion object {
        @Volatile private var instance: ReadingSourcePreferences? = null
        fun get(context: Context): ReadingSourcePreferences = instance ?: synchronized(this) {
            instance ?: ReadingSourcePreferences(context).also { instance = it }
        }
    }
}
