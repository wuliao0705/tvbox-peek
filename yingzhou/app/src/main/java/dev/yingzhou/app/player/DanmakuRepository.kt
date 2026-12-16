package dev.yingzhou.app.player

// 作者：无聊
import android.graphics.Color
import android.util.Xml
import kotlinx.coroutines.*
import kotlin.coroutines.resumeWithException
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.util.concurrent.TimeUnit

data class DanmakuComment(val timeMs: Long, val text: String, val color: Int = Color.WHITE, val mode: Int = 1)

/** Bilibili XML and common JSON timelines. All times are normalized to milliseconds. */
object DanmakuRepository {
    private val client = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
    private const val LIMIT = 4 * 1024 * 1024
    suspend fun load(url: String, headers: Map<String, String>): List<DanmakuComment> =
        parse(fetchText(url, headers))

    /**
     * 弹幕 API 自动匹配：按片名+集名向用户配置的 danmu_api 服务要候选，
     * 取匹配分最高的一条拉弹幕。无服务/无候选/拉取为空都返回空表，不抛错挡播放。
     */
    suspend fun loadFromService(base: String, title: String, episode: String): List<DanmakuComment> {
        val query = DanmuApi.fongmiUrl(base, DanmakuMatcher.cleanTitle(title).ifBlank { title }, episode)
        if (query.isBlank()) return emptyList()
        val candidates = DanmuApi.parseCandidates(fetchText(query, emptyMap()), title, episode)
        for (candidate in candidates.take(3)) {
            val url = PlaybackChainRules.resolveCandidateUrl(base, candidate.url)
            if (url.isBlank()) continue
            val comments = runCatching { load(url, emptyMap()) }.getOrDefault(emptyList())
            if (comments.isNotEmpty()) return comments
        }
        return emptyList()
    }

    private suspend fun fetchText(url: String, headers: Map<String, String>): String = withContext(Dispatchers.IO) {
        require(url.startsWith("http://") || url.startsWith("https://")) { "弹幕地址应为 HTTP(S)" }
        val request = Request.Builder().url(url)
        headers.forEach { (name, value) -> if ('\r' !in value && '\n' !in value) request.header(name, value) }
        val call = client.newCall(request.build())
        // Cancellation can occur after headers while the old source is still sending a body.
        // A child waiting for cancellation closes this exact call, not a later episode's call.
        coroutineScope {
            val closer = launch(start = CoroutineStart.UNDISPATCHED) {
                try { awaitCancellation() } finally { call.cancel() }
            }
            try {
                val response = suspendCancellableCoroutine<Response> { continuation ->
                    continuation.invokeOnCancellation { call.cancel() }
                    call.enqueue(object : Callback {
                        override fun onFailure(call: Call, e: java.io.IOException) {
                            if (continuation.isActive) continuation.resumeWithException(e)
                        }
                        override fun onResponse(call: Call, response: Response) {
                            continuation.resume(response) { _, value, _ -> value.close() }
                        }
                    })
                }
                response.use {
                    ensureActive()
                    require(it.isSuccessful) { "弹幕接口 HTTP ${it.code}" }
                    val body = it.body ?: return@coroutineScope ""
                    require(body.contentLength() <= LIMIT) { "弹幕文件超过 4 MiB" }
                    val buffer = java.io.ByteArrayOutputStream()
                    body.byteStream().use { input ->
                        val bytes = ByteArray(16 * 1024)
                        while (true) {
                            ensureActive()
                            val n = input.read(bytes)
                            if (n < 0) break
                            require(buffer.size() + n <= LIMIT) { "弹幕文件超过 4 MiB" }
                            buffer.write(bytes, 0, n)
                        }
                    }
                    ensureActive()
                    buffer.toString("UTF-8")
                }
            } finally { closer.cancel() }
        }
    }
    fun parse(text: String): List<DanmakuComment> {
        val raw = text.trim().removePrefix("\uFEFF")
        val comments = ArrayList<DanmakuComment>()
        fun add(ms: Long, content: String, color: Int, mode: Int) {
            if (ms >= 0 && content.isNotBlank() && comments.size < 20_000)
                comments.add(DanmakuComment(ms, content.take(300), color or 0xff000000.toInt(), mode))
        }
        if (raw.startsWith("<")) {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(StringReader(raw))
            while (parser.eventType != XmlPullParser.END_DOCUMENT && comments.size < 20_000) {
                if (parser.eventType == XmlPullParser.START_TAG && parser.name == "d") {
                    val p = parser.getAttributeValue(null, "p").orEmpty().split(',')
                    val ms = ((p.getOrNull(0)?.toDoubleOrNull() ?: -1.0) * 1000).toLong()
                    val mode = p.getOrNull(1)?.toIntOrNull() ?: 1
                    val color = p.getOrNull(3)?.toIntOrNull() ?: 0xffffff
                    val value = parser.nextText()
                    add(ms, value, color, mode)
                }
                parser.next()
            }
        } else {
            val arr = if (raw.startsWith("[")) JSONArray(raw) else {
                val obj = JSONObject(raw)
                obj.optJSONArray("danmuku") ?: obj.optJSONArray("danmaku") ?: obj.optJSONArray("comments")
                    ?: obj.optJSONArray("data") ?: obj.optJSONObject("data")?.optJSONArray("list")
                    ?: obj.optJSONArray("list") ?: JSONArray()
            }
            for (i in 0 until minOf(arr.length(), 20_000)) {
                val value = arr.opt(i)
                when (value) {
                    is JSONArray -> {
                        val seconds = value.optDouble(0, -1.0)
                        add((seconds * 1000).toLong(), value.optString(4), value.optInt(2, 0xffffff), value.optInt(1, 1))
                    }
                    is JSONObject -> {
                        val content = value.optString("content", value.optString("text", value.optString("m")))
                        val progress = if (value.has("progress")) value.optLong("progress", -1)
                            else ((value.optDouble("time", value.optDouble("t", -1.0))) * 1000).toLong()
                        val p = value.optString("p").split(',')
                        val time = if (progress >= 0) progress else ((p.firstOrNull()?.toDoubleOrNull() ?: -1.0) * 1000).toLong()
                        val colorRaw = value.optString("color", "16777215")
                        val color = if (colorRaw.startsWith("#")) colorRaw.removePrefix("#").toLongOrNull(16)?.toInt() ?: 0xffffff
                            else colorRaw.toIntOrNull() ?: 0xffffff
                        add(time, content, color, value.optInt("mode", p.getOrNull(1)?.toIntOrNull() ?: 1))
                    }
                }
            }
        }
        return comments.sortedBy { it.timeMs }
    }
}
