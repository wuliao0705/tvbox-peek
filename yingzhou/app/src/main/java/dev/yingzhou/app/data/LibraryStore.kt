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
        /** TVBox vod_tag 快照：folder 条目从历史点开仍进文件夹列表。末尾字段兼容旧数据。 */
        val vodTag: String = "",
    ) {
        /**
         * 仅详情元数据、从未真正播放：打开详情时 recordHistory 写的就是这种
         * （集地址/集名空、进度与时长均为 0，线路/集号是默认值 0/0）。
         * 这类记录的 groupIndex/episodeIndex 不是用户选的坐标，恢复续播/
         * 自动起播时不得采用，否则会抢占默认最优线路、跳到第 0 线第 0 集。
         * 旧数据同为 0/0+空字段，一并兼容；真播放过的记录必有集地址或
         * 集名或进度/时长其一，不会被误判。
         */
        val isMetadataOnly: Boolean
            get() = episodeUrl.isBlank() && episodeName.isBlank() &&
                positionMs <= 0L && durationMs <= 0L
    }

    /** 收藏记录。 */
    data class FavoriteEntry(
        val sourceId: String = "",
        val vodId: String = "",
        val vodName: String = "",
        val vodPic: String = "",
        val vodRemarks: String = "",
        val typeName: String = "",
        val createdAt: Long = 0,
        /** TVBox vod_tag 快照：收藏的主播/播单点开仍进文件夹列表。末尾字段兼容旧数据。 */
        val vodTag: String = "",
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

    // 解析后内存缓存：旧版每次 history()/favorites() 都在调用线程
    // 全量 JSON 解析（历史上限默认 500、收藏 1000 条），起播链路上
    // accept/bindPane/resumeFor 连续多次命中、且多在主线程。
    // 本类是 AppGraph 单例且所有读写 @Synchronized，缓存与落盘
    // 同步更新；返回的是不可变副本，调用方改不动缓存本体。
    private var historyCache: List<HistoryEntry>? = null
    private var favoritesCache: List<FavoriteEntry>? = null

    // ---------- 历史 ----------

    @Synchronized
    fun history(): List<HistoryEntry> =
        historyCache ?: readList(KEY_HISTORY, ::parseHistory).toList().also { historyCache = it }

    @Synchronized
    fun upsertHistory(entry: HistoryEntry) {
        val list = history().toMutableList()
        val existing = list.firstOrNull { it.sourceId == entry.sourceId && it.vodId == entry.vodId }
        // 备份导入带真实 updatedAt：旧备份不得覆盖本机更新的进度；
        // 播放/详情路径 updatedAt=0，始终以当前时间为准。
        if (entry.updatedAt > 0 && existing != null && existing.updatedAt > entry.updatedAt) return
        list.removeAll { it.sourceId == entry.sourceId && it.vodId == entry.vodId }
        val stamped = if (entry.updatedAt > 0) entry
            else entry.copy(updatedAt = System.currentTimeMillis())
        list.add(0, stamped)
        list.sortByDescending { it.updatedAt }
        trimHistory(list)
        writeList(KEY_HISTORY, list, ::serializeHistory)
    }

    /**
     * 备份批量合并导入：一次读、一次写（旧逐条 upsert 是 O(n²) 且刷时间戳）。
     * 合并规则见 gapfix.LibraryMerge；commit 同步落盘，进程被杀不丢恢复结果。
     */
    /** 两键同一 Editor 一次 commit：中途失败不形成半恢复；返回是否落盘成功。 */
    @Synchronized
    fun mergeImport(
        incomingHistory: List<HistoryEntry>,
        incomingFavorites: List<FavoriteEntry>,
    ): Boolean {
        // 合并上限跟随用户选的历史条数（200/300/500），不被备份默认上限盖过。
        val mergedHistory = dev.yingzhou.app.gapfix.LibraryMerge.mergeHistory(history(), incomingHistory, historyCap())
        val mergedFavorites = dev.yingzhou.app.gapfix.LibraryMerge.mergeFavorites(favorites(), incomingFavorites)
        fun <T> json(list: List<T>, serialize: (T) -> JSONObject): String =
            JSONArray().apply { list.forEach { put(serialize(it)) } }.toString()
        val committed = prefs.edit()
            .putString(KEY_HISTORY, json(mergedHistory, ::serializeHistory))
            .putString(KEY_FAVORITES, json(mergedFavorites, ::serializeFavorite))
            .commit()
        // 落盘成功才换缓存；失败清缓存，下次读以盘上原文为准。
        if (committed) {
            historyCache = mergedHistory.toList()
            favoritesCache = mergedFavorites.toList()
        } else {
            historyCache = null
            favoritesCache = null
        }
        return committed
    }

    fun updateProgress(sourceId: String, vodId: String, positionMs: Long, durationMs: Long) =
        updateProgress(sourceId, vodId, positionMs, durationMs, null, null)

    /** 带预期线路/集号的进度写入：旧集延迟回调不得改写已切到新集的记录。 */
    @Synchronized
    fun updateProgress(
        sourceId: String,
        vodId: String,
        positionMs: Long,
        durationMs: Long,
        expectedGroupIndex: Int?,
        expectedEpisodeIndex: Int?,
    ) {
        val list = history().toMutableList()
        val idx = list.indexOfFirst { it.sourceId == sourceId && it.vodId == vodId }
        if (idx >= 0 && (expectedGroupIndex == null || list[idx].groupIndex == expectedGroupIndex) &&
            (expectedEpisodeIndex == null || list[idx].episodeIndex == expectedEpisodeIndex)) {
            val guard = dev.yingzhou.app.gapfix.BackupGuard
            val duration = guard.duration(durationMs)
            val updated = list.removeAt(idx).copy(
                positionMs = guard.position(positionMs, duration),
                durationMs = duration,
                updatedAt = System.currentTimeMillis(),
            )
            // 继续播放的老片回到历史首位，与「按时间倒序」口径一致。
            list.add(0, updated)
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

    /**
     * 观看历史上限（GoodBoy 学习：100→500）：默认 500，设置可选 200/300/500。
     * 存本库 prefs；改小当场裁掉最旧的（与写入裁剪同口径），改大不回补已裁记录。
     */
    @Synchronized
    fun historyCap(): Int =
        normalizeHistoryCap(runCatching { prefs.getIntSafe(KEY_HISTORY_CAP, DEFAULT_HISTORY_CAP) }
            .getOrDefault(DEFAULT_HISTORY_CAP))

    @Synchronized
    fun setHistoryCap(cap: Int) {
        val normalized = normalizeHistoryCap(cap)
        prefs.edit().putInt(KEY_HISTORY_CAP, normalized).apply()
        val list = history().toMutableList()
        if (list.size > normalized) {
            trimHistory(list)
            writeList(KEY_HISTORY, list, ::serializeHistory)
        }
    }

    // ---------- 收藏 ----------

    @Synchronized
    fun favorites(): List<FavoriteEntry> =
        favoritesCache ?: readList(KEY_FAVORITES, ::parseFavorite).toList().also { favoritesCache = it }

    @Synchronized
    fun isFavorite(sourceId: String, vodId: String): Boolean =
        favorites().any { it.sourceId == sourceId && it.vodId == vodId }

    @Synchronized
    fun addFavorite(entry: FavoriteEntry) {
        val list = favorites().toMutableList()
        val existing = list.firstOrNull { it.sourceId == entry.sourceId && it.vodId == entry.vodId }
        list.removeAll { it.sourceId == entry.sourceId && it.vodId == entry.vodId }
        // 保留最早收藏时间：备份恢复不把收藏时间全刷成恢复时刻。
        val createdAt = listOf(existing?.createdAt ?: 0, entry.createdAt)
            .filter { it > 0 }.minOrNull() ?: System.currentTimeMillis()
        list.add(0, entry.copy(createdAt = createdAt))
        list.sortByDescending { it.createdAt }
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
        val cap = historyCap()
        while (list.size > cap) list.removeAt(list.size - 1)
    }

    private fun trimFavorites(list: MutableList<FavoriteEntry>) {
        while (list.size > FAVORITES_CAP) list.removeAt(list.size - 1)
    }

    private fun <T> readList(key: String, parse: (JSONObject) -> T): List<T> {
        val raw = runCatching { prefs.getStringSafe(key, null) }.getOrNull() ?: return emptyList()
        val arr = try {
            JSONArray(raw)
        } catch (e: Exception) {
            // P0 防护：整体损坏时先隔离保存原文再返回空，
            // 否则下一次正常收藏/进度写入会把损坏数据永久覆盖、无法挽回。
            quarantineCorrupt(key, raw)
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

    /** 损坏原文隔离：每键只保留最近一份，避免无限增长；commit 防进程被杀丢失。 */
    private fun quarantineCorrupt(key: String, raw: String) {
        val corruptKey = "$key.corrupt"
        if (runCatching { prefs.getStringSafe(corruptKey, null) }.getOrNull() != raw) {
            prefs.edit().putString(corruptKey, raw)
                .putLong("$key.corruptAt", System.currentTimeMillis()).commit()
        }
    }

    /** 是否存在被隔离的损坏片库数据（供设置页提示/导出抢救）。 */
    fun hasQuarantinedCorruption(): Boolean =
        prefs.contains("$KEY_HISTORY.corrupt") || prefs.contains("$KEY_FAVORITES.corrupt")

    private fun <T> writeList(
        key: String, list: List<T>, serialize: (T) -> JSONObject, commit: Boolean = false,
    ) {
        val arr = JSONArray()
        for (item in list) arr.put(serialize(item))
        // apply() 内存值即时可见，缓存与 prefs 内存口径同步换新。
        when (key) {
            KEY_HISTORY -> @Suppress("UNCHECKED_CAST") historyCache = (list as List<HistoryEntry>).toList()
            KEY_FAVORITES -> @Suppress("UNCHECKED_CAST") favoritesCache = (list as List<FavoriteEntry>).toList()
        }
        val editor = prefs.edit().putString(key, arr.toString())
        // 常规进度写入走 apply 省电；备份恢复等一次性关键写入 commit 防进程被杀丢失。
        if (commit) editor.commit() else editor.apply()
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
        vodTag = o.optString("vodTag"),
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
        put("vodTag", e.vodTag)
    }

    private fun parseFavorite(o: JSONObject): FavoriteEntry = FavoriteEntry(
        sourceId = o.optString("sourceId"),
        vodId = o.optString("vodId"),
        vodName = o.optString("vodName"),
        vodPic = o.optString("vodPic"),
        vodRemarks = o.optString("vodRemarks"),
        typeName = o.optString("typeName"),
        createdAt = o.optLong("createdAt"),
        vodTag = o.optString("vodTag"),
    )

    private fun serializeFavorite(e: FavoriteEntry): JSONObject = JSONObject().apply {
        put("sourceId", e.sourceId)
        put("vodId", e.vodId)
        put("vodName", e.vodName)
        put("vodPic", e.vodPic)
        put("vodRemarks", e.vodRemarks)
        put("typeName", e.typeName)
        put("createdAt", e.createdAt)
        put("vodTag", e.vodTag)
    }

    companion object {
        private const val KEY_HISTORY = "history"
        private const val KEY_FAVORITES = "favorites"
        private const val KEY_HISTORY_CAP = "history_cap"
        private const val FAVORITES_CAP = 1000

        /** 历史上限可选项与默认值（设置页与单测共用，勿在 UI 另抄一份）。 */
        val HISTORY_CAP_OPTIONS = listOf(200, 300, 500)
        const val DEFAULT_HISTORY_CAP = 500

        /** 非法/旧值一律落到最近的可选项下限档：宁可多留，不静默丢历史。 */
        fun normalizeHistoryCap(cap: Int): Int = when {
            cap >= 500 -> 500
            cap >= 300 -> 300
            cap >= 200 -> 200
            else -> DEFAULT_HISTORY_CAP
        }
    }
}
