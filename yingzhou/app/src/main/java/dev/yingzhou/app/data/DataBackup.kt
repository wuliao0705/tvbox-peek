package dev.yingzhou.app.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * 数据备份：历史/收藏/追剧进度导出为 JSON，可复制保存、粘贴恢复。
 * 不含任何凭据（网盘登录、账号 Cookie 均不导出）。
 */
object DataBackup {
    const val VERSION = 2

    data class Bundle(
        val history: List<LibraryStore.HistoryEntry>,
        val favorites: List<LibraryStore.FavoriteEntry>,
        val follows: List<dev.yingzhou.app.follow.FollowItem> = emptyList(),
    )

    fun export(history: List<LibraryStore.HistoryEntry>,
        favorites: List<LibraryStore.FavoriteEntry>, exportedAt: Long): String =
        export(history, favorites, emptyList(), exportedAt)

    fun export(history: List<LibraryStore.HistoryEntry>,
        favorites: List<LibraryStore.FavoriteEntry>,
        follows: List<dev.yingzhou.app.follow.FollowItem>, exportedAt: Long): String {
        val root = JSONObject()
        root.put("app", "yingzhou")
        root.put("backupVersion", VERSION)
        root.put("exportedAt", exportedAt)
        root.put("history", JSONArray().apply {
            history.forEach { e -> put(JSONObject().apply {
                put("sourceId", e.sourceId); put("vodId", e.vodId); put("vodName", e.vodName)
                put("vodPic", e.vodPic); put("vodRemarks", e.vodRemarks); put("typeName", e.typeName)
                put("groupIndex", e.groupIndex); put("episodeIndex", e.episodeIndex)
                put("episodeName", e.episodeName); put("episodeUrl", e.episodeUrl)
                put("positionMs", e.positionMs); put("durationMs", e.durationMs)
                put("updatedAt", e.updatedAt); put("vodTag", e.vodTag)
            }) }
        })
        root.put("favorites", JSONArray().apply {
            favorites.forEach { e -> put(JSONObject().apply {
                put("sourceId", e.sourceId); put("vodId", e.vodId); put("vodName", e.vodName)
                put("vodPic", e.vodPic); put("vodRemarks", e.vodRemarks); put("typeName", e.typeName)
                put("createdAt", e.createdAt); put("vodTag", e.vodTag)
            }) }
        })
        root.put("follows", JSONArray().apply {
            follows.forEach { e -> put(JSONObject().apply {
                put("key", e.key); put("title", e.title); put("cover", e.cover)
                put("sourceName", e.sourceName); put("latest", e.latestEpisode)
                put("watched", e.watchedEpisode); put("finished", e.finished)
                put("weekday", e.updateWeekday); put("checkedAt", e.lastCheckedAt)
                put("notified", e.lastNotifiedEpisode); put("addedAt", e.addedAt)
            }) }
        })
        return root.toString(2)
    }

    /**
     * 解析备份；格式不对返回 null。条目缺关键字段的跳过。
     * 经 gapfix.BackupGuard 守卫：查版本、限大小/条数、钳负数与未来时间，
     * 防超大/篡改备份撑爆存储或用未来时间戳压过本地记录。
     */
    fun parse(text: String): Bundle? {
        val guard = dev.yingzhou.app.gapfix.BackupGuard
        if (text.length > dev.yingzhou.app.gapfix.BackupGuard.MAX_TEXT_CHARS) return null
        val root = runCatching { JSONObject(text.trim()) }.getOrNull() ?: return null
        if (root.optString("app") != "yingzhou") return null
        val version = root.optInt("backupVersion", 0)
        if (guard.checkText(text.length, version, VERSION)
                is dev.yingzhou.app.gapfix.BackupGuard.Verdict.Reject) return null
        // 已存在但类型错误的分区 = 损坏，禁止当空列表进入恢复（会误报恢复成功）。
        for (key in listOf("history", "favorites", "follows")) {
            if (root.has(key) && !root.isNull(key) && root.optJSONArray(key) == null) return null
        }
        if (root.optJSONArray("history") == null && root.optJSONArray("favorites") == null &&
            root.optJSONArray("follows") == null) return null
        val now = System.currentTimeMillis()
        val history = mutableListOf<LibraryStore.HistoryEntry>()
        root.optJSONArray("history")?.let { array ->
            // 先遍历全部（文本上限已守卫）、去重排序后再钳条数，上限后的有效记录不漏导。
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                if (o.optString("vodId").isBlank()) continue
                val duration = guard.duration(o.optLong("durationMs"))
                history += LibraryStore.HistoryEntry(
                    sourceId = guard.field(o.optString("sourceId")),
                    vodId = guard.field(o.optString("vodId")),
                    vodName = guard.field(o.optString("vodName")),
                    vodPic = guard.field(o.optString("vodPic"), url = true),
                    vodRemarks = guard.field(o.optString("vodRemarks")),
                    typeName = guard.field(o.optString("typeName")),
                    groupIndex = guard.index(o.optInt("groupIndex")),
                    episodeIndex = guard.index(o.optInt("episodeIndex")),
                    episodeName = guard.field(o.optString("episodeName")),
                    episodeUrl = guard.field(o.optString("episodeUrl"), url = true),
                    positionMs = guard.position(o.optLong("positionMs"), duration),
                    durationMs = duration,
                    updatedAt = guard.timestamp(o.optLong("updatedAt"), now),
                    vodTag = guard.field(o.optString("vodTag")))
            }
        }
        val favorites = mutableListOf<LibraryStore.FavoriteEntry>()
        root.optJSONArray("favorites")?.let { array ->
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                if (o.optString("vodId").isBlank()) continue
                favorites += LibraryStore.FavoriteEntry(
                    sourceId = guard.field(o.optString("sourceId")),
                    vodId = guard.field(o.optString("vodId")),
                    vodName = guard.field(o.optString("vodName")),
                    vodPic = guard.field(o.optString("vodPic"), url = true),
                    vodRemarks = guard.field(o.optString("vodRemarks")),
                    typeName = guard.field(o.optString("typeName")),
                    createdAt = guard.timestamp(o.optLong("createdAt"), now),
                    vodTag = guard.field(o.optString("vodTag")))
            }
        }
        val followsByKey = LinkedHashMap<String, dev.yingzhou.app.follow.FollowItem>()
        root.optJSONArray("follows")?.let { array ->
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val key = guard.field(o.optString("key"))
                val title = guard.field(o.optString("title"))
                if (key.isBlank() || title.isBlank()) continue
                val item = dev.yingzhou.app.follow.FollowItem(
                    key = key, title = title,
                    cover = guard.field(o.optString("cover"), url = true),
                    sourceName = guard.field(o.optString("sourceName")),
                    latestEpisode = guard.index(o.optInt("latest")),
                    watchedEpisode = guard.index(o.optInt("watched")),
                    finished = o.optBoolean("finished"),
                    updateWeekday = o.optInt("weekday").coerceIn(0, 7),
                    lastCheckedAt = guard.timestamp(o.optLong("checkedAt"), now),
                    lastNotifiedEpisode = guard.index(o.optInt("notified")),
                    addedAt = guard.timestamp(o.optLong("addedAt"), now))
                val old = followsByKey[key]
                followsByKey[key] = if (old == null) item else item.copy(
                    latestEpisode = maxOf(old.latestEpisode, item.latestEpisode),
                    watchedEpisode = maxOf(old.watchedEpisode, item.watchedEpisode),
                    addedAt = listOf(old.addedAt, item.addedAt).filter { it > 0 }.minOrNull() ?: 0)
            }
        }
        // 备份内重复 (sourceId,vodId) 去重，规则与合并导入一致。
        val merge = dev.yingzhou.app.gapfix.LibraryMerge
        return Bundle(merge.mergeHistory(emptyList(), history),
            merge.mergeFavorites(emptyList(), favorites),
            followsByKey.values.sortedByDescending { it.addedAt }.take(500))
    }
}
