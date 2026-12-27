package dev.yingzhou.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * py 小说/漫画独立书架（与阅读专区书架 ReadingShelfStore、片库收藏
 * LibraryStore.favorites 三者互不相通）：影视站源里的 py 小说/漫画
 * 条目走详情→目录（ReaderEntryScreen），此前只有「收藏」可点，
 * 收藏混在影片里、没有章节进度、也没有书架入口。本书架单独落
 * 一份 prefs（yingzhou_py_shelf），加入/移除/进度只动这一份，
 * 不写阅读书架、不写收藏、不写历史。
 *
 * 键 = sourceId + vodId（同名作品不同源是两条，token 不串源）。
 * 进度 = 最近打开的线路/章节下标与章名，继续阅读直达该章目录位。
 */
class PyShelfStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    data class Entry(
        val sourceId: String = "",
        val vodId: String = "",
        val title: String = "",
        val pic: String = "",
        val remarks: String = "",
        val typeName: String = "",
        /** novel / comic（PyShelfRules.KIND_*），未知按 novel 展示不丢条目。 */
        val kind: String = PyShelfRules.KIND_NOVEL,
        val groupIndex: Int = 0,
        val episodeIndex: Int = 0,
        val episodeName: String = "",
        val addedAt: Long = 0,
        val updatedAt: Long = 0,
    ) {
        val key: String get() = PyShelfRules.key(sourceId, vodId)
    }

    @Synchronized
    fun entries(): List<Entry> = readAll()

    @Synchronized
    fun find(sourceId: String, vodId: String): Entry? =
        readAll().firstOrNull { it.sourceId == sourceId && it.vodId == vodId }

    @Synchronized
    fun contains(sourceId: String, vodId: String): Boolean = find(sourceId, vodId) != null

    /** 加入或刷新元数据；已在架时保留原 addedAt 与章节进度（不被详情重开冲掉）。 */
    @Synchronized
    fun add(entry: Entry, nowMs: Long = System.currentTimeMillis()): Entry {
        val merged = PyShelfRules.upsert(readAll(), entry, nowMs)
        writeAll(merged)
        return merged.first { it.key == entry.key }
    }

    @Synchronized
    fun remove(sourceId: String, vodId: String): Boolean {
        val before = readAll()
        val after = PyShelfRules.remove(before, sourceId, vodId)
        if (after.size == before.size) return false
        writeAll(after)
        return true
    }

    /** 章节进度回写：不在架不写（试读不自动入架，与阅读书架同口径）。 */
    @Synchronized
    fun recordProgress(
        sourceId: String, vodId: String,
        groupIndex: Int, episodeIndex: Int, episodeName: String,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val after = PyShelfRules.recordProgress(
            readAll(), sourceId, vodId, groupIndex, episodeIndex, episodeName, nowMs)
            ?: return false
        writeAll(after)
        return true
    }

    private fun readAll(): List<Entry> {
        val raw = runCatching { prefs.getStringSafe(KEY_ENTRIES, null) }.getOrNull()
            ?: return emptyList()
        val arr = try { JSONArray(raw) } catch (_: Exception) {
            // 损坏原文隔离（同 LibraryStore 口径）：不让下一次加入覆盖掉可抢救数据。
            if (runCatching { prefs.getStringSafe("$KEY_ENTRIES.corrupt", null) }.getOrNull() != raw) {
                prefs.edit().putString("$KEY_ENTRIES.corrupt", raw)
                    .putLong("$KEY_ENTRIES.corruptAt", System.currentTimeMillis()).commit()
            }
            return emptyList()
        }
        val out = ArrayList<Entry>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            runCatching { out.add(parse(o)) }
        }
        return PyShelfRules.sorted(out)
    }

    private fun writeAll(entries: List<Entry>) {
        val arr = JSONArray()
        entries.forEach { arr.put(serialize(it)) }
        // 书架是用户明确动作，commit 同步落盘，进程被杀不丢加入结果。
        prefs.edit().putString(KEY_ENTRIES, arr.toString()).commit()
    }

    private fun parse(o: JSONObject): Entry = Entry(
        sourceId = o.optString("sourceId"),
        vodId = o.optString("vodId"),
        title = o.optString("title"),
        pic = o.optString("pic"),
        remarks = o.optString("remarks"),
        typeName = o.optString("typeName"),
        kind = PyShelfRules.normalizeKind(o.optString("kind")),
        groupIndex = o.optInt("groupIndex").coerceAtLeast(0),
        episodeIndex = o.optInt("episodeIndex").coerceAtLeast(0),
        episodeName = o.optString("episodeName"),
        addedAt = o.optLong("addedAt"),
        updatedAt = o.optLong("updatedAt"),
    )

    private fun serialize(e: Entry): JSONObject = JSONObject().apply {
        put("sourceId", e.sourceId); put("vodId", e.vodId)
        put("title", e.title); put("pic", e.pic)
        put("remarks", e.remarks); put("typeName", e.typeName)
        put("kind", e.kind)
        put("groupIndex", e.groupIndex); put("episodeIndex", e.episodeIndex)
        put("episodeName", e.episodeName)
        put("addedAt", e.addedAt); put("updatedAt", e.updatedAt)
    }

    companion object {
        private const val PREFS = "yingzhou_py_shelf"
        private const val KEY_ENTRIES = "entries_v1"

        @Volatile private var instance: PyShelfStore? = null
        fun get(context: Context): PyShelfStore =
            instance ?: synchronized(this) {
                instance ?: PyShelfStore(context.applicationContext).also { instance = it }
            }
    }
}

/** 书阁纯规则（可单测，不碰 Android/JSON）：合并、排序、封顶、进度。 */
object PyShelfRules {
    const val KIND_NOVEL = "novel"
    const val KIND_COMIC = "comic"
    const val MAX_ENTRIES = 1000

    fun key(sourceId: String, vodId: String): String = "$sourceId\u0000$vodId"

    fun normalizeKind(kind: String): String =
        if (kind.equals(KIND_COMIC, true) || kind.equals("pics", true) ||
            kind.equals("images", true)) KIND_COMIC else KIND_NOVEL

    /** 最近读/加入在前；时间相同按标题稳定排序，避免列表跳动。 */
    fun sorted(entries: List<PyShelfStore.Entry>): List<PyShelfStore.Entry> =
        entries.filter { it.sourceId.isNotBlank() && it.vodId.isNotBlank() }
            .distinctBy { it.key }
            .sortedWith(compareByDescending<PyShelfStore.Entry> {
                maxOf(it.updatedAt, it.addedAt)
            }.thenBy { it.title })

    /**
     * 加入/刷新：新条目 addedAt=now；已在架保留 addedAt 与章节进度，
     * 只刷新元数据（封面/备注可能更新），updatedAt 不因重开详情而刷
     * 到最前——只有真读了新章（recordProgress）才置顶。
     */
    fun upsert(
        entries: List<PyShelfStore.Entry>,
        incoming: PyShelfStore.Entry,
        nowMs: Long,
    ): List<PyShelfStore.Entry> {
        require(incoming.sourceId.isNotBlank() && incoming.vodId.isNotBlank()) {
            "书架条目缺少来源标识"
        }
        val existing = entries.firstOrNull { it.key == incoming.key }
        val merged = if (existing == null) {
            incoming.copy(
                kind = normalizeKind(incoming.kind),
                groupIndex = incoming.groupIndex.coerceAtLeast(0),
                episodeIndex = incoming.episodeIndex.coerceAtLeast(0),
                addedAt = if (incoming.addedAt > 0) incoming.addedAt else nowMs,
                updatedAt = if (incoming.updatedAt > 0) incoming.updatedAt else nowMs,
            )
        } else {
            existing.copy(
                title = incoming.title.ifBlank { existing.title },
                pic = incoming.pic.ifBlank { existing.pic },
                remarks = incoming.remarks.ifBlank { existing.remarks },
                typeName = incoming.typeName.ifBlank { existing.typeName },
                kind = normalizeKind(incoming.kind),
            )
        }
        return sorted(entries.filterNot { it.key == incoming.key } + merged)
            .take(MAX_ENTRIES)
    }

    fun remove(
        entries: List<PyShelfStore.Entry>, sourceId: String, vodId: String,
    ): List<PyShelfStore.Entry> =
        entries.filterNot { it.sourceId == sourceId && it.vodId == vodId }

    /** 不在架返回 null（调用方不落盘）；在架更新进度并置顶。 */
    fun recordProgress(
        entries: List<PyShelfStore.Entry>,
        sourceId: String, vodId: String,
        groupIndex: Int, episodeIndex: Int, episodeName: String,
        nowMs: Long,
    ): List<PyShelfStore.Entry>? {
        val existing = entries.firstOrNull {
            it.sourceId == sourceId && it.vodId == vodId
        } ?: return null
        val updated = existing.copy(
            groupIndex = groupIndex.coerceAtLeast(0),
            episodeIndex = episodeIndex.coerceAtLeast(0),
            episodeName = episodeName.ifBlank { existing.episodeName },
            updatedAt = nowMs,
        )
        return sorted(entries.filterNot { it.key == existing.key } + updated)
    }

    /** 继续阅读落点文案：有章名报章名，否则报第几章/话（真实进度，不编）。 */
    fun continueLabel(entry: PyShelfStore.Entry): String = when {
        entry.episodeName.isNotBlank() -> "继续 · ${entry.episodeName}"
        entry.episodeIndex > 0 ->
            "继续 · 第 ${entry.episodeIndex + 1} ${if (entry.kind == KIND_COMIC) "话" else "章"}"
        else -> if (entry.kind == KIND_COMIC) "开始看" else "开始阅读"
    }

    fun kindLabel(kind: String): String =
        if (normalizeKind(kind) == KIND_COMIC) "漫画" else "小说"

    /** 书阁两区块：小说区只放小说、漫画区只放漫画，未知 kind 归小说不丢条目。 */
    fun section(entries: List<PyShelfStore.Entry>, kind: String): List<PyShelfStore.Entry> =
        entries.filter { normalizeKind(it.kind) == normalizeKind(kind) }
}
