package dev.yingzhou.app.follow

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

// 作者：无聊
// 追剧日历持久化：SharedPreferences JSON，无凭据。

class FollowStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("yingzhou_follow", Context.MODE_PRIVATE)

    fun list(): List<FollowItem> {
        val arr = runCatching { JSONArray(prefs.getString(KEY, "[]") ?: "[]") }
            .getOrNull() ?: return emptyList()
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

    fun upsert(item: FollowItem) = save(list().filterNot { it.key == item.key } + item)
    fun remove(key: String) = save(list().filterNot { it.key == key })

    private fun save(items: List<FollowItem>) {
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

    private companion object { const val KEY = "items" }
}
