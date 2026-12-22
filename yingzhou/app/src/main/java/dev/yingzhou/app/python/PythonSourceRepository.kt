package dev.yingzhou.app.python

import dev.yingzhou.app.data.Episode
import dev.yingzhou.app.data.FilterOption
import dev.yingzhou.app.data.VodFilter
import dev.yingzhou.app.data.HomeData
import dev.yingzhou.app.data.PageData
import dev.yingzhou.app.data.PlayGroup
import dev.yingzhou.app.data.PlayerData
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.data.VodClass
import dev.yingzhou.app.data.YingzhouException
import org.json.JSONObject

/**
 * Python 源（TVBox/CatVod 契约）在 Kotlin 侧的适配层。
 *
 * 只做「参数组装 + JSON 转领域模型 + 错误翻译」，不做任何解析/网络逻辑，
 * 保证与 PC 上 tools/test_bridge.py 测试的是同一套 Python 代码。
 */
class PythonSourceRepository(private val bridge: PythonBridge) {

    suspend fun info(path: String, extend: String): SourceInfo {
        val data = call("source.info", path, extend)
        return SourceInfo(
            name = data.optString("name"),
            path = data.optString("path"),
            style = data.optString("style"),
            methods = data.optJSONArray("methods")?.let { arr ->
                (0 until arr.length()).map { arr.optString(it) }
            } ?: emptyList(),
        )
    }

    suspend fun listSources(dir: String): List<SourceInfo> {
        val data = call("source.list", mapOf("dir" to dir))
        val arr = data.optJSONArray("sources") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let {
                SourceInfo(
                    name = it.optString("name"),
                    path = it.optString("path"),
                    size = it.optLong("size"),
                    mtime = it.optLong("mtime"),
                )
            }
        }
    }

    suspend fun validateSource(path: String): JSONObject = try {
        bridge.call("source.validate", mapOf("path" to path))
    } catch (e: PythonCallException) {
        throw YingzhouException(translate(e), detailOf(e))
    }

    suspend fun importCopy(srcPath: String, destDir: String): String {
        val data = call("source.importCopy", mapOf("src" to srcPath, "destDir" to destDir))
        return data.optString("path")
    }

    suspend fun home(path: String, extend: String): HomeData {
        val data = call("homeContent", path, extend, extra = mapOf("filter" to true))
        val classes = data.optJSONArray("class")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let {
                    val (styleType, ratio) = dev.yingzhou.app.subscription.TvBoxJson.styleOf(it)
                    VodClass(it.optString("type_id"), it.optString("type_name"),
                        styleType = styleType, ratio = ratio,
                        tag = it.optString("vod_tag").ifBlank { it.optString("vodTag") })
                }
            }
        } ?: emptyList()
        val initial = parseList(data, path)
        val recommendations = if (initial.isNotEmpty()) initial else try { homeVideo(path, extend) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: YingzhouException) { emptyList() }
        return HomeData(classes = classes, list = recommendations, filters = parseFilters(data))
    }

    suspend fun homeVideo(path: String, extend: String): List<Vod> {
        val data = call("homeVideoContent", path, extend)
        return parseList(data, path)
    }

    suspend fun category(path: String, extend: String, tid: String, page: Int,
                         filters: Map<String, String> = emptyMap()): PageData {
        val data = call(
            "categoryContent", path, extend,
            extra = mapOf("tid" to tid, "pg" to page.toString(), "filter" to true, "filters" to filters)
        )
        return PageData(
            list = parseList(data, path),
            page = data.optInt("page", page),
            pageCount = data.optInt("pagecount", 0),
            total = data.optInt("total", 0),
            limit = data.optInt("limit", 0),
            filters = categoryFilters(data, tid),
            diagnostic = data.optString("msg"),
        )
    }

    suspend fun detail(path: String, extend: String, vodId: String): Vod? {
        val data = call("detailContent", path, extend, extra = mapOf("ids" to listOf(vodId)))
        return parseList(data, path).firstOrNull()
    }

    suspend fun search(path: String, extend: String, key: String, page: Int = 1): PageData {
        val data = call(
            "searchContent", path, extend,
            extra = mapOf("key" to key, "quick" to false, "pg" to page.toString())
        )
        return PageData(list = parseList(data, path), page = data.optInt("page", page),
            pageCount = data.optInt("pagecount", 0), total = data.optInt("total", 0), limit = data.optInt("limit", 0))
    }

    suspend fun player(path: String, extend: String, flag: String, id: String): PlayerData {
        val data = call(
            "playerContent", path, extend,
            extra = mapOf("flag" to flag, "id" to id)
        )
        // 与 jar/T4 同口径归一（PlayerResultRules）：parse=true/"1"/jx、
        // url 数组/playUrl、header+headers 双写、subtitle 数组此前在 py
        // 出口被 optString/optInt 丢弃，表现为「py 源播放不了/无字幕」。
        val rules = dev.yingzhou.app.subscription.PlayerResultRules
        val header = rules.headers(data)
        val sourceKey = PythonBridge.sourceKey(path)
        val normalized = bridge.normalizeProxyUrl(rules.playUrl(data), sourceKey)
        val format = rules.format(data)
        val mediaUrl = if (normalized.startsWith("http") && (normalized.substringBefore('?').endsWith(".m3u8", true) ||
                dev.yingzhou.app.player.PlaybackChainRules.isPhpHlsEndpoint(normalized) || header.isNotEmpty()))
            bridge.relayUrl(normalized, header, format) else normalized
        return PlayerData(
            url = mediaUrl,
            parse = rules.parseFlag(data),
            header = header,
            format = format,
            subtitle = bridge.normalizeProxyUrl(rules.subtitle(data), sourceKey),
            danmaku = bridge.normalizeProxyUrl(rules.firstString(data, "danmaku", "danmu"), sourceKey),
            contentType = rules.firstString(data, "contentType", "content_type"),
        )
    }

    suspend fun evict(path: String) {
        bridge.call("source.evict", mapOf("path" to path))
    }

    suspend fun ping(): String = bridge.probe()

    // ---------- 内部 ----------

    private suspend fun call(
        method: String,
        path: String,
        extend: String,
        extra: Map<String, Any?> = emptyMap(),
    ): JSONObject = call(method, mapOf("path" to path, "extend" to extend) + extra)

    private suspend fun call(method: String, args: Map<String, Any?>): JSONObject {
        return try {
            bridge.call(method, args)
        } catch (e: PythonCallException) {
            throw YingzhouException(translate(e), detailOf(e))
        } catch (e: PythonUnavailableException) {
            throw YingzhouException(e.message ?: "Python 不可用", "")
        }
    }

    private fun detailOf(e: PythonCallException): String {
        val head = "method error [${e.code}] ${e.message}"
        return if (e.detail.isBlank()) head else "$head\n\n${e.detail.take(2000)}"
    }

    /** 把 Python 错误码翻成用户能懂的话；未实现的 proxy 之类要明确说出来。 */
    private fun translate(e: PythonCallException): String = when (e.code) {
        "unsupported" -> (e.message ?: "源未实现此方法")
        "network" -> "网络请求失败：${e.message}"
        "bad_request" -> "源返回参数错误：${e.message}"
        "spider_error" -> "源执行出错：${e.message}"
        else -> "Python 调用失败：${e.message}"
    }

    private fun categoryFilters(data: JSONObject, typeId: String): List<VodFilter>? {
        val value = when {
            data.has("filters") -> data.opt("filters")
            data.has("list_filters") -> data.opt("list_filters")
            else -> return null
        }
        val wrapped = when (value) {
            is org.json.JSONArray -> JSONObject().put("filters", JSONObject().put(typeId, value))
            is JSONObject -> JSONObject().put("filters", value)
            else -> return null
        }
        return parseFilters(wrapped)[typeId]
    }

    private fun parseFilters(data: JSONObject): Map<String, List<VodFilter>> {
        val filters = data.optJSONObject("filters") ?: return emptyMap()
        return filters.keys().asSequence().associateWith { typeId ->
            val dimensions = filters.optJSONArray(typeId)
            if (dimensions == null) emptyList() else (0 until dimensions.length()).mapNotNull { index ->
                val dimension = dimensions.optJSONObject(index) ?: return@mapNotNull null
                val options = dimension.optJSONArray("value")
                VodFilter(key = dimension.optString("key"), name = dimension.optString("name"),
                    values = if (options == null) emptyList() else (0 until options.length()).mapNotNull { i ->
                        options.optJSONObject(i)?.let { FilterOption(it.optString("n"), it.optString("v")) }
                    }, init = dimension.optString("init"))
            }.filter { it.key.isNotEmpty() }
        }
    }

    private fun parseList(data: JSONObject, path: String): List<Vod> {
        val arr = data.optJSONArray("list") ?: return emptyList()
        val out = ArrayList<Vod>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(
                Vod(
                    vodId = o.optString("vod_id"),
                    vodName = o.optString("vod_name"),
                    vodPic = bridge.normalizeProxyUrl(o.optString("vod_pic"), PythonBridge.sourceKey(path)),
                    vodRemarks = o.optString("vod_remarks"),
                    vodYear = o.optString("vod_year"),
                    vodArea = o.optString("vod_area"),
                    typeName = o.optString("type_name"),
                    vodContent = o.optString("vod_content"),
                    vodPlayFrom = o.optString("vod_play_from"),
                    vodPlayUrl = o.optString("vod_play_url"),
                    contentType = o.optString("contentType", o.optString("content_type", o.optString("vod_type"))),
                    vodActor = o.optString("vod_actor"),
                    vodDirector = o.optString("vod_director"),
                    vodScore = o.optString("vod_score"),
                    vodDoubanScore = o.optString("vod_douban_score"),
                    vodBackdrop = bridge.normalizeProxyUrl(o.optString("vod_pic_slide"), PythonBridge.sourceKey(path)),
                    vodLang = o.optString("vod_lang"),
                    vodDuration = o.optString("vod_duration"),
                    vodClass = o.optString("vod_class"),
                    vodTag = o.optString("vod_tag").ifBlank { o.optString("vodTag") },
                )
            )
        }
        return out
    }

    companion object {
        /** 把解析出的线路展平成「可播放项」供 UI 与 playerContent 使用。 */
        fun episodeId(vodId: String, index: Int): String = "$vodId\$$index"

        fun episodesOf(vod: Vod): List<PlayGroup> =
            dev.yingzhou.app.data.PlayUrlParser.parse(vod.vodPlayFrom, vod.vodPlayUrl)

        fun firstEpisode(vod: Vod): Episode? =
            episodesOf(vod).firstOrNull()?.episodes?.firstOrNull()
    }
}

data class SourceInfo(
    val name: String = "",
    val path: String = "",
    val style: String = "",
    val methods: List<String> = emptyList(),
    val size: Long = 0,
    val mtime: Long = 0,
)
