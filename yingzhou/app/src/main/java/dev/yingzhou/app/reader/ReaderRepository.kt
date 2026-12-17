package dev.yingzhou.app.reader

import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.ContentKind
import dev.yingzhou.app.player.PlaybackItem
import org.json.JSONArray
import org.json.JSONObject

/** Source instances and proxy algorithms stay owned by the production bridge. */
class ReaderRepository(
    private val network: ReaderNetwork = ReaderNetwork(),
    private val normalize: (String, String) -> String = { url, key ->
        val bridge = AppGraph.pythonBridge
        bridge.normalizeProxyUrl(ReaderProxyUrls.sourceRoute(url, bridge.gatewayPort), key)
    },
) {
    /** Re-run the untouched original chapter token on this exact retained Python slot. */
    suspend fun refresh(item: PlaybackItem): PlaybackItem = ReaderLeaseRegistry.request(item.sourceKey) { refreshDocument(item) }
    private suspend fun refreshDocument(item: PlaybackItem): PlaybackItem {
        if (item.sourceKind == dev.yingzhou.app.reader.local.LocalBookStore.KIND) {
            val text = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                dev.yingzhou.app.reader.local.LocalBookStore.chapterText(
                    dev.yingzhou.app.YingzhouApp.instance, item.episodeToken)
            }
            return item.copy(data = item.data.copy(
                url = "novel://" + JSONObject().put("content", text), contentType = "text"))
        }
        if (item.sourceKind == "LEGADO") return item.copy(data = dev.yingzhou.app.reader.legado.BookRules.chapter(
            item.sourceId, item.vodId, item.episodeToken,
            item.groups.getOrNull(item.groupIndex)?.episodes?.getOrNull(item.episodeIndex + 1)?.url.orEmpty()))
        if (item.pythonPath.isBlank()) return item
        val result = AppGraph.pythonBridge.call("playerContent", mapOf("path" to item.pythonPath,
            "extend" to item.sourceExtend, "sourceKey" to item.sourceKey,
            "flag" to item.groups.getOrNull(item.groupIndex)?.name.orEmpty(), "id" to item.episodeToken))
        if (result.optInt("parse", 0) != 0) throw ReaderException("源返回网页解析，尚未提供可阅读内容")
        val url = result.optString("url")
        if (url.isBlank()) throw ReaderException("源没有返回章节内容")
        return item.copy(data = item.data.copy(url = url, header = ReaderProtocol.headerString(result.opt("header")),
            contentType = result.optString("contentType", item.data.contentType)))
    }
    suspend fun load(item: PlaybackItem): ResolvedDocument = ReaderLeaseRegistry.request(item.sourceKey) { loadDocument(item) }
    private suspend fun loadDocument(item: PlaybackItem): ResolvedDocument {
        val raw = item.data.url
        val title = item.episodeName.ifBlank { item.title }
        return when (ReaderProtocol.kind(item)) {
            ContentKind.TEXT -> {
                if (raw.startsWith("novel://", true) || !isNetwork(raw)) ReaderProtocol.text(raw, title)
                else ReaderProtocol.text(network.get(normalize(raw, item.sourceKey), item.data.header).text(), title)
            }
            ContentKind.IMAGES -> {
                val pages = when {
                    raw.startsWith("pics://", true) || raw.trimStart().startsWith("[") -> ReaderProtocol.images(raw)
                    raw.trimStart().startsWith("{") -> {
                        val obj = try { JSONObject(raw) } catch (_: Exception) { throw ReaderException("图片目录 JSON 无效") }
                        val images = obj.optJSONArray("images") ?: obj.optJSONArray("pics") ?: obj.optJSONArray("pages")
                            ?: throw ReaderException("图片目录缺少列表")
                        ReaderProtocol.images(images.toString())
                    }
                    Regex("(?i)\\.(jpg|jpeg|png|gif|webp|avif)(?:[?#]|$)").containsMatchIn(raw) || raw.startsWith("proxy://") -> listOf(raw)
                    else -> {
                        val payload = network.get(normalize(raw, item.sourceKey), item.data.header)
                        val text = payload.text().trimStart()
                        when {
                            text.startsWith("[") -> ReaderProtocol.images(text)
                            text.startsWith("{") -> {
                                val obj = try { JSONObject(text) } catch (_: Exception) { throw ReaderException("图片目录 JSON 无效") }
                                val a = obj.optJSONArray("images") ?: obj.optJSONArray("pics") ?: obj.optJSONArray("pages")
                                    ?: throw ReaderException("图片目录缺少列表")
                                ReaderProtocol.images(a.toString())
                            }
                            payload.mime.startsWith("image/") -> listOf(raw)
                            else -> ReaderHtml.images(text, raw)
                        }
                    }
                }
                ResolvedDocument.Images(title, pages)
            }
            ContentKind.VIDEO -> throw ReaderException("当前内容应由播放器打开")
        }
    }
    suspend fun imageBitmap(item: PlaybackItem, url: String, prefetch: Boolean = false): android.graphics.Bitmap =
        ReaderImageCache.get(item, url, foreground = !prefetch) { loadImage(item, url) }
    fun invalidateImage(item: PlaybackItem, url: String) = ReaderImageCache.invalidate(item, url)
    // Retained raw-image API for existing callers; UI uses imageBitmap to share download AND decode.
    suspend fun image(item: PlaybackItem, url: String): ByteArray = ReaderLeaseRegistry.request(item.sourceKey) { loadImage(item, url) }
    private suspend fun loadImage(item: PlaybackItem, url: String): ByteArray {
        // imageDecode 内嵌图本地解码，不走网络也不经代理规范化。
        if (ReaderProtocol.isEmbeddedImage(url)) {
            val bytes = try {
                java.util.Base64.getDecoder().decode(url.substringAfter("base64,"))
            } catch (_: Exception) { throw ReaderException("内嵌图片数据无效，请刷新本话") }
            if (!imageMagic(bytes)) throw ReaderException("内嵌内容不是可识别图片，请刷新本话")
            return bytes
        }
        val bytes = network.get(normalize(url, item.sourceKey), item.data.header, ReaderNetwork.MAX_IMAGE).bytes
        if (!imageMagic(bytes)) throw ReaderException("返回内容不是可识别图片，请重试")
        return bytes
    }
    private fun isNetwork(raw: String) = raw.startsWith("http://") || raw.startsWith("https://") || raw.startsWith("proxy://")
    companion object {
        fun imageMagic(b: ByteArray): Boolean {
            fun match(at: Int, vararg v: Int) = b.size >= at + v.size && v.indices.all { b[at + it].toInt() and 255 == v[it] }
            return match(0, 0xff, 0xd8, 0xff) || match(0, 137, 80, 78, 71, 13, 10, 26, 10) ||
                match(0, 71, 73, 70, 56) || (match(0, 82, 73, 70, 70) && match(8, 87, 69, 66, 80)) ||
                (match(4, 102, 116, 121, 112) && b.size >= 12 && String(b, 8, 4, Charsets.US_ASCII) in setOf("avif", "avis"))
        }
    }
}
