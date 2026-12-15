package dev.yingzhou.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 本地片库：历史 / 收藏 / 续播进度，纯 SharedPreferences + JSON，无新增依赖。
 *
 * 键：sourceId + vodId（同一部片在不同源里是独立记录，避免源切换后 token 串用）。
 * 每类记录独立一份 JSON 数组，按时间倒序。写入都在调用线程完成（数据量小，
 * ViewModel 侧再切 IO 由调用方决定），本类只保证线程安全（synchronized）。
 */
class LibraryStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("yingzhou_library", Context.MODE_PRIVATE)

    /** 历史记录（含续播进度）。 */
    data class HistoryEntry(
        val sourceId: String = "",
        val vodId: String = "",
        val vodName: String = "",
        val vodPic: String = "",
        val vodRemarks: String = "",
        val typeName: String = "",
        val groupIndex: Int = 0,
        val episodeIndex: Int = 0,
        val episodeName: String = "",
        val episodeUrl: String = "",
        val positionMs: Long = 0,
        val durationMs: Long = 0,
        val updatedAt: Long = 0,
    )

    /** 收藏记录。 */
    data class FavoriteEntry(
        val sourceId: String = "",
        val vodId: String = "",
        val vodName: String = "",
        val vodPic: String = "",
        val vodRemarks: String = "",
        val typeName: String = "",
        val createdAt: Long = 0,
    )

    /** 依据当前源配置计算 sourceId（Python 源优先，其次 CMS，否则 "none"）。 */
    fun currentSourceId(): String {
        val settings = dev.yingzhou.app.AppGraph.settings
        return when {
            settings.activeSubscriptionSiteId.isNotBlank() -> settings.activeSubscriptionSiteId
            settings.activeSourcePath.isNotBlank() -> "py:${settings.activeSourcePath}"
            settings.activeCustomSourceId.isNotBlank() -> settings.activeCustomSourceId
            settings.cmsApiUrl.isNotBlank() -> "cms:${settings.cmsApiUrl}"
            else -> "none"
        }
    }

    // ---------- 历史 ----------

    @Synchronized
    fun history(): List<HistoryEntry> = readList(KEY_HISTORY, ::parseHistory)

    @Synchronized
    fun upsertHistory(entry: HistoryEntry) {
        val list = history().toMutableList()
        list.removeAll { it.sourceId == entry.sourceId && it.vodId == entry.vodId }
        list.add(0, entry.copy(updatedAt = System.currentTimeMillis()))
        trimHistory(list)
        writeList(KEY_HISTORY, list, ::serializeHistory)
    }

    @Synchronized
    fun updateProgress(
        sourceId: String,
        vodId: String,
        positionMs: Long,
        durationMs: Long,
    ) {
        val list = history().toMutableList()
        val idx = list.indexOfFirst { it.sourceId == sourceId && it.vodId == vodId }
        if (idx >= 0) {
            list[idx] = list[idx].copy(
                positionMs = positionMs,
                durationMs = durationMs,
                updatedAt = System.currentTimeMillis(),
            )
            writeList(KEY_HISTORY, list, ::serializeHistory)
        }
    }

    @Synchronized
    fun findHistory(sourceId: String, vodId: String): HistoryEntry? =
        history().firstOrNull { it.sourceId == sourceId && it.vodId == vodId }

    @Synchronized
    fun removeHistory(sourceId: String, vodId: String) {
        val list = history().filterNot { it.sourceId == sourceId && it.vodId == vodId }
        writeList(KEY_HISTORY, list, ::serializeHistory)
    }

    @Synchronized
    fun clearHistory() {
        writeList(KEY_HISTORY, emptyList(), ::serializeHistory)
    }

    // ---------- 收藏 ----------

    @Synchronized
    fun favorites(): List<FavoriteEntry> = readList(KEY_FAVORITES, ::parseFavorite)

    @Synchronized
    fun isFavorite(sourceId: String, vodId: String): Boolean =
        favorites().any { it.sourceId == sourceId && it.vodId == vodId }

    @Synchronized
    fun addFavorite(entry: FavoriteEntry) {
        val list = favorites().toMutableList()
        list.removeAll { it.sourceId == entry.sourceId && it.vodId == entry.vodId }
        list.add(0, entry.copy(createdAt = System.currentTimeMillis()))
        trimFavorites(list)
        writeList(KEY_FAVORITES, list, ::serializeFavorite)
    }

    @Synchronized
    fun removeFavorite(sourceId: String, vodId: String) {
        val list = favorites().filterNot { it.sourceId == sourceId && it.vodId == vodId }
        writeList(KEY_FAVORITES, list, ::serializeFavorite)
    }

    @Synchronized
    fun clearFavorites() {
        writeList(KEY_FAVORITES, emptyList(), ::serializeFavorite)
    }

    // ---------- 内部 ----------

    private fun trimHistory(list: MutableList<HistoryEntry>) {
        while (list.size > HISTORY_CAP) list.removeAt(list.size - 1)
    }

    private fun trimFavorites(list: MutableList<FavoriteEntry>) {
        while (list.size > FAVORITES_CAP) list.removeAt(list.size - 1)
    }

    private fun <T> readList(key: String, parse: (JSONObject) -> T): List<T> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        val arr = try {
            JSONArray(raw)
        } catch (e: Exception) {
            return emptyList()
        }
        val out = ArrayList<T>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            try {
                out.add(parse(o))
            } catch (_: Exception) {
                // 跳过损坏的单项
            }
        }
        return out
    }

    private fun <T> writeList(key: String, list: List<T>, serialize: (T) -> JSONObject) {
        val arr = JSONArray()
        for (item in list) arr.put(serialize(item))
        prefs.edit().putString(key, arr.toString()).apply()
    }

    private fun parseHistory(o: JSONObject): HistoryEntry = HistoryEntry(
        sourceId = o.optString("sourceId"),
        vodId = o.optString("vodId"),
        vodName = o.optString("vodName"),
        vodPic = o.optString("vodPic"),
        vodRemarks = o.optString("vodRemarks"),
        typeName = o.optString("typeName"),
        groupIndex = o.optInt("groupIndex"),
        episodeIndex = o.optInt("episodeIndex"),
        episodeName = o.optString("episodeName"),
        episodeUrl = o.optString("episodeUrl"),
        positionMs = o.optLong("positionMs"),
        durationMs = o.optLong("durationMs"),
        updatedAt = o.optLong("updatedAt"),
    )

    private fun serializeHistory(e: HistoryEntry): JSONObject = JSONObject().apply {
        put("sourceId", e.sourceId)
        put("vodId", e.vodId)
        put("vodName", e.vodName)
        put("vodPic", e.vodPic)
        put("vodRemarks", e.vodRemarks)
        put("typeName", e.typeName)
        put("groupIndex", e.groupIndex)
        put("episodeIndex", e.episodeIndex)
        put("episodeName", e.episodeName)
        put("episodeUrl", e.episodeUrl)
        put("positionMs", e.positionMs)
        put("durationMs", e.durationMs)
        put("updatedAt", e.updatedAt)
    }

    private fun parseFavorite(o: JSONObject): FavoriteEntry = FavoriteEntry(
        sourceId = o.optString("sourceId"),
        vodId = o.optString("vodId"),
        vodName = o.optString("vodName"),
        vodPic = o.optString("vodPic"),
        vodRemarks = o.optString("vodRemarks"),
        typeName = o.optString("typeName"),
        createdAt = o.optLong("createdAt"),
    )

    private fun serializeFavorite(e: FavoriteEntry): JSONObject = JSONObject().apply {
        put("sourceId", e.sourceId)
        put("vodId", e.vodId)
        put("vodName", e.vodName)
        put("vodPic", e.vodPic)
        put("vodRemarks", e.vodRemarks)
        put("typeName", e.typeName)
        put("createdAt", e.createdAt)
    }

    companion object {
        private const val KEY_HISTORY = "history"
        private const val KEY_FAVORITES = "favorites"
        private const val HISTORY_CAP = 300
        private const val FAVORITES_CAP = 1000
    }
}
