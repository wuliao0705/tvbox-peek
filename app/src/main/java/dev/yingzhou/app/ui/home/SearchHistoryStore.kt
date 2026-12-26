package dev.yingzhou.app.ui.home

import android.content.SharedPreferences
import dev.yingzhou.app.AppGraph
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import dev.yingzhou.app.data.getStringSafe

/** 历史词纯规则：归一化与合并可单测，存储层只负责读写。 */
internal object SearchHistoryRules {
    const val MAX_ENTRIES = 30

    /** 与表单同一输入边界：截断不留孤立代理对，换行/制表归一为空格。 */
    fun normalize(word: String): String =
        boundedSearchKeyword(word.trim()).replace(Regex("\\s+"), " ").trim()

    /** 读盘清洗：去空、大小写不敏感去重（保留先出现即较新的一条）、截断上限。 */
    fun sanitize(raw: List<String>): List<String> = raw
        .map(::normalize)
        .filter { it.isNotBlank() }
        .distinctBy { it.lowercase() }
        .take(MAX_ENTRIES)

    /** 新词置顶；同词（大小写不敏感）只保留最新一次的写法。 */
    fun merge(entries: List<String>, word: String): List<String> {
        val value = normalize(word)
        if (value.isBlank()) return entries
        return (listOf(value) + entries.filterNot { it.equals(value, ignoreCase = true) })
            .take(MAX_ENTRIES)
    }

    /**
     * 撤销清空：快照并回当前列表之后，不整表替换——清空后到点撤销前
     * 新搜的词更新、排在前面，不能被旧快照覆盖掉。
     */
    fun restoreMerge(current: List<String>, snapshot: List<String>): List<String> =
        sanitize(current + snapshot)
}

/** A private ordered keyword history, independent of source settings and playback identities. */
class SearchHistoryStore(private val prefs: SharedPreferences = AppGraph.settings.applicationContext
    .getSharedPreferences("yingzhou_search_history", 0)) {
    private val _entries = MutableStateFlow(read())
    val entries = _entries.asStateFlow()
    private fun read(): List<String> = runCatching {
        val array = JSONArray(prefs.getStringSafe("keywords", "[]"))
        SearchHistoryRules.sanitize((0 until array.length()).map { array.optString(it) })
    }.getOrDefault(emptyList())
    @Synchronized fun add(word: String) = save(SearchHistoryRules.merge(_entries.value, word))
    // 单删与去重同口径（大小写不敏感），删一条不留同词异写法的残条。
    @Synchronized fun remove(word: String) =
        save(_entries.value.filterNot { it.equals(word.trim(), ignoreCase = true) })
    @Synchronized fun clear() = save(emptyList())
    /** ChiTV 经验：清空带撤销；快照与当前新词合并恢复，不覆盖新记录。 */
    @Synchronized fun restore(snapshot: List<String>) =
        save(SearchHistoryRules.restoreMerge(_entries.value, snapshot))
    private fun save(values: List<String>) {
        // 无变化不写盘、不发新列表，避免无谓重组（重复提交同词、删不存在的词）。
        if (values == _entries.value) return
        prefs.edit().putString("keywords", JSONArray(values).toString()).apply()
        _entries.value = values
    }
}
