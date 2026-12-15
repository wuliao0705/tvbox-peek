package dev.yingzhou.app.reader.bookshelf

import dev.yingzhou.app.subscription.AdapterKind
import dev.yingzhou.app.subscription.SubscriptionSite
import dev.yingzhou.app.ui.player.RecommendationSnapshot
import org.json.JSONObject
import java.util.Collections

/** Standalone, lossless snapshot codec; never consults or mutates the selected source. */
object SnapshotCodec {
    fun toJson(snapshot: RecommendationSnapshot): JSONObject = safely {
        JSONObject().put("sourceId", snapshot.sourceId).put("pythonPath", snapshot.pythonPath)
            .put("extend", snapshot.extend).put("kind", snapshot.kind)
            .put("site", snapshot.site?.let { site ->
                JSONObject().put("id", site.id).put("groupId", site.groupId).put("key", site.key)
                    .put("name", site.name).put("kind", site.kind.name).put("api", site.api)
                    .put("spider", site.spider).put("headers", JSONObject(site.headers))
                    .put("raw", JSONObject(site.raw.toString()))
            } ?: JSONObject.NULL)
    }

    fun fromJson(json: JSONObject): RecommendationSnapshot = safely {
        require(json.has("site"))
        val site = if (json.isNull("site")) null else json.getJSONObject("site").let { o ->
            val headers = o.getJSONObject("headers")
            SubscriptionSite(o.text("id"), o.text("groupId"), o.text("key"), o.text("name"),
                AdapterKind.valueOf(o.text("kind")), o.text("api"), o.text("spider"),
                Collections.unmodifiableMap(headers.keys().asSequence().associateWith { headers.text(it) }),
                JSONObject(o.getJSONObject("raw").toString()))
        }
        RecommendationSnapshot(json.text("sourceId"), json.text("pythonPath"), json.text("extend"),
            json.text("kind"), site)
    }

    /** JSONObject is mutable even inside a data class: detach at every ownership boundary. */
    fun copy(snapshot: RecommendationSnapshot): RecommendationSnapshot = fromJson(toJson(snapshot))

    private inline fun <T> safely(block: () -> T): T = try { block() }
        catch (_: Exception) { throw ReadingShelfException("书源快照数据无效") }
}

internal fun JSONObject.text(key: String): String = get(key).let { require(it is String); it }
internal fun JSONObject.stamp(key: String): Long = get(key).let {
    require(it is Long || it is Int); (it as Number).toLong().also { n -> require(n >= 0) }
}
internal fun JSONObject.index(key: String): Int = stamp(key).also { require(it <= Int.MAX_VALUE) }.toInt()
internal fun JSONObject.flag(key: String): Boolean = get(key).let { require(it is Boolean); it }
