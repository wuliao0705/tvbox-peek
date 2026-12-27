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

    // 22轮24：档案损坏不再静默冒充「没导入」——损坏原因透传给 UI
    // 横幅（ReadingHub catalogError），成功读到即清。
    private val corruptionState = MutableStateFlow<String?>(null)
    val corruption: StateFlow<String?> = corruptionState.asStateFlow()

    private fun load(): Map<String, ImportRecord> {
        cache?.let { return it }
        return try {
            disk.load().also { cache = it; corruptionState.value = null }
        } catch (e: ImportArchiveException) {
            corruptionState.value = e.message ?: "本地 JSON 书源库异常"
            throw e
        }
    }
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
            // 导入时没指定分组（空）＝不改分组：已有源保留本地改过的分组，
            // 不被导入 JSON 的原分组冲掉；新源用其自带分组。指定了才覆盖。
            val effectiveGroup = group.trim().ifEmpty {
                all[id]?.group?.takeIf { it.isNotBlank() }
            }
            all[id] = row.modified(name, effectiveGroup)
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

    /**
     * 启用状态写回源 JSON 的 enabled 字段（单事务批量），导出即保留停用状态；
     * prefs disabled 只是同步镜像供现有消费方过滤，不再是唯一真相。
     * 返回实际改动的源数。
     */
    internal suspend fun setEnabled(ids: Collection<String>, enabled: Boolean): Int {
        var changed = 0
        change { all ->
            for (id in ids) {
                val row = all[id] ?: continue
                if (row.enabled == enabled) continue
                val obj = com.google.gson.JsonParser.parseString(row.json).asJsonObject
                obj.addProperty("enabled", enabled)
                all[id] = ImportRecord.from(obj)
                changed++
            }
        }
        return changed
    }

    /**
     * 批量校验测得的 respondTime 回写源 JSON（单事务），管理页排序与导出
     * 都能看到真实耗时。只写 1..600000ms 的测量值，返回改动数。
     */
    internal suspend fun setRespondTimes(times: Map<String, Int>): Int {
        var changed = 0
        change { all ->
            for ((id, ms) in times) {
                if (ms !in 1..600_000) continue
                val row = all[id] ?: continue
                if (row.respondTimeMs == ms) continue
                val obj = com.google.gson.JsonParser.parseString(row.json).asJsonObject
                obj.addProperty("respondTime", ms)
                all[id] = ImportRecord.from(obj)
                changed++
            }
        }
        return changed
    }

    internal suspend fun deleteMany(ids: Set<String>): Int {
        var removed = 0
        change { all -> ids.forEach { if (all.remove(it) != null) removed++ } }
        return removed
    }
}
