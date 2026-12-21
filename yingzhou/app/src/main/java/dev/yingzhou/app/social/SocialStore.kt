package dev.yingzhou.app.social

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import dev.yingzhou.app.data.getStringSafe

// 作者：无聊

/** UP主/作者订阅（普通偏好，无凭据）。 */
class SocialStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("social_subs_v1", Context.MODE_PRIVATE)

    @Synchronized
    fun list(): List<SocialSubscription> {
        val arr = runCatching { JSONArray(prefs.getStringSafe(KEY, "[]")) }
            .getOrDefault(JSONArray())
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val platform = runCatching {
                SocialPlatform.valueOf(o.optString("platform"))
            }.getOrNull() ?: return@mapNotNull null
            val ownerId = o.optString("ownerId")
            if (ownerId.isBlank()) null else SocialSubscription(
                platform, ownerId, o.optString("name"), o.optString("avatar"),
                o.optString("lastSeenId"), o.optLong("lastCheckedAt"), o.optLong("addedAt"),
            )
        }
    }

    @Synchronized
    fun upsert(sub: SocialSubscription) {
        val now = System.currentTimeMillis()
        val merged = listOf(
            sub.copy(addedAt = if (sub.addedAt > 0) sub.addedAt else now),
        ) + list().filterNot { it.key == sub.key }
        save(merged.take(MAX))
    }

    @Synchronized
    fun remove(key: String) = save(list().filterNot { it.key == key })

    @Synchronized
    fun markSeen(key: String, latestId: String) {
        save(list().map {
            if (it.key == key) it.copy(
                lastSeenId = latestId, lastCheckedAt = System.currentTimeMillis(),
            ) else it
        })
    }

    private fun save(items: List<SocialSubscription>) {
        val arr = JSONArray()
        items.forEach { s ->
            arr.put(
                JSONObject().put("platform", s.platform.name).put("ownerId", s.ownerId)
                    .put("name", s.name).put("avatar", s.avatar)
                    .put("lastSeenId", s.lastSeenId)
                    .put("lastCheckedAt", s.lastCheckedAt).put("addedAt", s.addedAt),
            )
        }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    private companion object { const val KEY = "subs"; const val MAX = 200 }
}
