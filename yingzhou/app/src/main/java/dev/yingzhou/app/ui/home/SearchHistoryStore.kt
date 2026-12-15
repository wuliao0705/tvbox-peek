package dev.yingzhou.app.ui.home

import android.content.SharedPreferences
import dev.yingzhou.app.AppGraph
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray

/** A private ordered keyword history, independent of source settings and playback identities. */
class SearchHistoryStore(private val prefs: SharedPreferences = AppGraph.settings.applicationContext
    .getSharedPreferences("yingzhou_search_history", 0)) {
    private val _entries = MutableStateFlow(read())
    val entries = _entries.asStateFlow()
    private fun read(): List<String> = runCatching {
        val array = JSONArray(prefs.getString("keywords", "[]"))
        (0 until array.length()).map { array.optString(it).trim().take(200) }.filter { it.isNotBlank() }.distinct().take(30)
    }.getOrDefault(emptyList())
    @Synchronized fun add(word: String) {
        val value = word.trim().take(200)
        if (value.isNotBlank()) save((listOf(value) + _entries.value).distinct().take(30))
    }
    @Synchronized fun remove(word: String) = save(_entries.value.filterNot { it == word })
    @Synchronized fun clear() = save(emptyList())
    private fun save(values: List<String>) {
        prefs.edit().putString("keywords", JSONArray(values).toString()).apply()
        _entries.value = values
    }
}
