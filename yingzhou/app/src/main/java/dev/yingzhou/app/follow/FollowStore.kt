package dev.yingzhou.app.follow

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import dev.yingzhou.app.data.getStringSafe

// 作者：无聊
// 追剧日历持久化：SharedPreferences JSON，无凭据。

class FollowStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("yingzhou_follow", Context.MODE_PRIVATE)

    /** 原始 JSON 损坏时为 true：list 返回空但普通写入被暂停，避免空表覆盖原数据。 */
    val corrupted: Boolean get() = synchronized(LOCK) { rawArrayLocked() == null }

    private fun rawArrayLocked(): JSONArray? {
        val raw = prefs.getStringSafe(KEY, null) ?: return JSONArray()
        return runCatching { JSONArray(raw) }.getOrElse {
            // 隔离保存损坏原文（只存一次），供恢复/排查，不静默丢弃。
            if (!prefs.contains(KEY_CORRUPT_BACKUP)) {
                prefs.edit().putString(KEY_CORRUPT_BACKUP, raw).apply()
            }
            null
        }
    }

    fun list(): List<FollowItem> = synchronized(LOCK) { listLocked() }

    private fun listLocked(): List<FollowItem> {
        val arr = rawArrayLocked() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            FollowItem(
                key = o.optString("key"), title = o.optString("title"),
                cover = o.optString("cover"), sourceName = o.optString("sourceName"),
                latestEpisode = o.optInt("latest"), watchedEpisode = o.optInt("watched"),
                finished = o.optBoolean("finished"), updateWeekday = o.optInt("weekday"),
                lastCheckedAt = o.optLong("checkedAt"), lastNotifiedEpisode = o.optInt("notified"),
                addedAt = o.optLong("addedAt"),
            ).takeIf { it.key.isNotBlank() && it.title.isNotBlank() }
        }
    }

    // 读改写全程持进程级锁：并发新增/删除不再从同一旧列表出发互相覆盖。
    fun upsert(item: FollowItem) = synchronized(LOCK) {
        if (rawArrayLocked() != null) saveLocked(listLocked().filterNot { it.key == item.key } + item)
    }

    /** 备份恢复合并：同 key 取最新/已看集数较大者、保留最早加入时间；损坏时不写。 */
    fun importAll(incoming: List<FollowItem>): Int = synchronized(LOCK) {
        if (rawArrayLocked() == null) return@synchronized 0
        val byKey = listLocked().associateBy { it.key }.toMutableMap()
        var changed = 0
        incoming.forEach { item ->
            if (item.key.isBlank() || item.title.isBlank()) return@forEach
            val old = byKey[item.key]
            byKey[item.key] = if (old == null) item else old.copy(
                title = item.title.ifBlank { old.title },
                cover = item.cover.ifBlank { old.cover },
                sourceName = item.sourceName.ifBlank { old.sourceName },
                latestEpisode = maxOf(old.latestEpisode, item.latestEpisode),
                watchedEpisode = maxOf(old.watchedEpisode, item.watchedEpisode),
                finished = old.finished || item.finished,
                updateWeekday = if (item.updateWeekday in 1..7) item.updateWeekday else old.updateWeekday,
                lastCheckedAt = maxOf(old.lastCheckedAt, item.lastCheckedAt),
                lastNotifiedEpisode = maxOf(old.lastNotifiedEpisode, item.lastNotifiedEpisode),
                addedAt = listOf(old.addedAt, item.addedAt).filter { it > 0 }.minOrNull() ?: 0)
            changed++
        }
        if (changed > 0) saveLocked(byKey.values.toList())
        changed
    }

    fun remove(key: String) = synchronized(LOCK) {
        if (rawArrayLocked() != null) saveLocked(listLocked().filterNot { it.key == key })
    }

    private fun saveLocked(items: List<FollowItem>) {
        val arr = JSONArray()
        items.take(500).forEach { item ->
            arr.put(JSONObject().put("key", item.key).put("title", item.title)
                .put("cover", item.cover).put("sourceName", item.sourceName)
                .put("latest", item.latestEpisode).put("watched", item.watchedEpisode)
                .put("finished", item.finished).put("weekday", item.updateWeekday)
                .put("checkedAt", item.lastCheckedAt).put("notified", item.lastNotifiedEpisode)
                .put("addedAt", item.addedAt))
        }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    private companion object {
        const val KEY = "items"
        const val KEY_CORRUPT_BACKUP = "items_corrupt_backup"
        // 多个 FollowStore 实例共用同一把锁（进程级）。
        val LOCK = Any()
    }
}
