package dev.yingzhou.app.reader.legado

import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.ui.player.SearchSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Rules never travel in a snapshot. Enabled/order/selection belong to ReadingSourcePreferences. */
object LegadoStore {
    private val disk by lazy { ImportArchive(File(AppGraph.sourcesDir.parentFile, "legado_v1")) }
    private val mutex = Mutex()
    private val changes = MutableStateFlow(0L)
    val revision: StateFlow<Long> = changes.asStateFlow()
    private var cache: Map<String, ImportRecord>? = null

    private fun load() = cache ?: disk.load().also { cache = it }
    private suspend fun <T> locked(block: suspend () -> T) = withContext(Dispatchers.IO) {
        mutex.withLock { block() }
    }

    // A broken private archive must not take down PY discovery or be replaced by an empty list.
    suspend fun catalog(): List<SearchSource> = locked {
        try { load().values.map { it.source } } catch (_: ImportArchiveException) { emptyList() }
    }

    suspend fun read(id: String): String = locked {
        load()[id]?.json ?: error("书源已移除，请刷新列表")
    }

    internal suspend fun entries(): Map<String, SearchSource> = locked { load().mapValues { it.value.source } }

    private suspend fun change(update: (MutableMap<String, ImportRecord>) -> Unit) = locked {
        val old = load()
        val next = old.toMutableMap()
        update(next)
        if (next != old) {
            currentCoroutineContext().ensureActive()
            disk.replace(old, next)
            cache = next
            changes.value++
        }
    }

    internal suspend fun merge(selected: List<ImportRecord>, group: String, keepNames: Boolean) = change { all ->
        require(selected.isNotEmpty()) { "请先勾选书源" }
        for (row in selected) {
            val id = row.source.id
            val name = if (keepNames) all[id]?.source?.name else null
            all[id] = row.modified(name, group.trim().ifEmpty { null })
        }
    }

    internal suspend fun edit(source: SearchSource, name: String, group: String) = change { all ->
        val row = all[source.id]
        check(row != null && row.source.snapshot.extend == source.snapshot.extend) { "书源已变更，请重新打开" }
        all[source.id] = row.modified(name.trim(), group.trim())
    }

    internal suspend fun delete(source: SearchSource) = change { all ->
        check(all[source.id]?.source?.snapshot?.extend == source.snapshot.extend) { "书源已变更，请刷新列表" }
        all.remove(source.id)
    }

    internal suspend fun records(): Map<String, ImportRecord> = locked {
        try { load() } catch (_: ImportArchiveException) { emptyMap() }
    }

    /**
     * Replace one source with edited JSON. Changing bookSourceUrl changes the
     * local id; the old entry is removed only when the new identity is free.
     */
    internal suspend fun replace(source: SearchSource, json: String): SearchSource {
        val row = parseReadingJson(json).rows.single()
        change { all ->
            check(all[source.id]?.source?.snapshot?.extend == source.snapshot.extend) { "书源已变更，请重新打开" }
            check(row.source.id == source.id || row.source.id !in all) {
                "已有同地址书源「${all[row.source.id]?.source?.name}」，请改地址或先删除它"
            }
            all.remove(source.id)
            all[row.source.id] = row
        }
        return row.source
    }

    internal suspend fun addCopy(source: SearchSource): SearchSource {
        var created: SearchSource? = null
        change { all ->
            val old = all[source.id] ?: error("书源已移除，请刷新列表")
            val row = parseReadingJson(SourceEditModel.duplicate(
                old.json, all.values.map { it.url }.toSet(),
                all.values.map { it.source.name }.toSet())).rows.single()
            all[row.source.id] = row
            created = row.source
        }
        return created!!
    }

    internal suspend fun deleteMany(ids: Set<String>): Int {
        var removed = 0
        change { all -> ids.forEach { if (all.remove(it) != null) removed++ } }
        return removed
    }
}
