package dev.yingzhou.app.data

import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 内置 CMS（MacCMS v10 风格 provide/vod）数据源。
 *
 * 只用公开的 `?ac=list|detail&...` 接口，不做任何站点特化、不绕过任何鉴权。
 * 首版把「手工导入 CMS API URL」这条路走通，与 Python 源互为兜底：
 * 没有导入 Python 源时用 CMS，导入后可在设置里切换。
 */
class CmsRepository(private val settings: SettingsStore) {

    private val client = dev.yingzhou.app.net.SharedHttp.builder()
        .addInterceptor(dev.yingzhou.app.diagnostics.RequestLogInterceptor("源调用"))
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val apiUrl: String get() = settings.cmsApiUrl

    fun isConfigured(): Boolean = settings.hasCms

    fun home(): HomeData {
        val json = request(mapOf("ac" to "list", "pg" to "1"))
        val classes = ArrayList<VodClass>()
        (json.optJSONArray("class") ?: json.optJSONArray("type"))?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                classes.add(
                    VodClass(
                        typeId = o.optString("type_id"),
                        typeName = o.optString("type_name"),
                        tag = o.optString("vod_tag").ifBlank { o.optString("vodTag") },
                    )
                )
            }
        }
        return HomeData(classes = classes, list = parseVodList(json))
    }

    fun category(typeId: String, page: Int): PageData {
        val json = request(mapOf("ac" to "list", "t" to typeId, "pg" to page.toString()))
        return PageData(
            list = parseVodList(json),
            page = json.optInt("page", page),
            pageCount = json.optInt("pagecount", 0),
            total = json.optInt("total", 0),
            limit = json.optInt("limit", 0),
        )
    }

    fun search(keyword: String, page: Int = 1): PageData {
        if (keyword.isBlank()) return PageData()
        val json = request(mapOf("ac" to "list", "wd" to keyword, "pg" to page.toString()))
        return PageData(
            list = parseVodList(json),
            page = json.optInt("page", page),
            pageCount = json.optInt("pagecount", 0),
            total = json.optInt("total", 0),
            limit = json.optInt("limit", 0),
        )
    }

    fun detail(vodId: String): Vod? {
        if (vodId.isBlank()) return null
        val json = request(mapOf("ac" to "detail", "ids" to vodId))
        return parseVodList(json).firstOrNull()
    }

    // ---------- 内部 ----------

    private fun buildUrl(params: Map<String, String>): String {
        val base = apiUrl.trim()
        if (base.isEmpty()) throw YingzhouException("尚未配置 CMS API 地址")
        val sep = if (base.contains("?")) "&" else "?"
        val query = params.entries.joinToString("&") { (k, v) ->
            "$k=" + java.net.URLEncoder.encode(v, "UTF-8")
        }
        return base + sep + query
    }

    private fun request(params: Map<String, String>): JSONObject {
        val url = buildUrl(params)
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json,text/plain,*/*")
            .build()
        val body = try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw YingzhouException(
                        "CMS 返回 HTTP ${resp.code}",
                        "请求：$url\n响应：${resp.message}"
                    )
                }
                resp.body.stringBounded(8 * 1024 * 1024)
            }
        } catch (e: IOException) {
            throw YingzhouException("无法连接 CMS 接口", "请求：$url\n错误：${e.message}")
        }
        if (body.isBlank()) {
            throw YingzhouException("CMS 返回空响应", "请求：$url")
        }
        // 真实 CMS 常带 BOM 或 JSONP 回调壳 callback({...});，不剥直接解析失败。
        val jsonText = body.trim().removePrefix("\uFEFF").trim().let { t ->
            val open = t.indexOf('{'); val close = t.lastIndexOf('}')
            if (open > 0 && close > open && t.take(open).all { it.isLetterOrDigit() || it in "_$.(" })
                t.substring(open, close + 1) else t
        }
        return try {
            JSONObject(jsonText)
        } catch (e: Exception) {
            throw YingzhouException(
                "CMS 返回的不是合法 JSON",
                "请求：$url\n响应前 300 字：${body.take(300)}"
            )
        }
    }

    private fun parseVodList(json: JSONObject): List<Vod> {
        val arr: JSONArray = json.optJSONArray("list") ?: json.optJSONArray("data") ?: return emptyList()
        val out = ArrayList<Vod>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(
                Vod(
                    vodId = o.optString("vod_id"),
                    vodName = o.optString("vod_name"),
                    vodPic = o.optString("vod_pic"),
                    vodRemarks = o.optString("vod_remarks"),
                    vodYear = o.optString("vod_year"),
                    vodArea = o.optString("vod_area"),
                    typeName = o.optString("type_name"),
                    vodContent = o.optString("vod_content"),
                    vodPlayFrom = o.optString("vod_play_from"),
                    vodPlayUrl = o.optString("vod_play_url"),
                    vodActor = o.optString("vod_actor"),
                    vodDirector = o.optString("vod_director"),
                    vodScore = o.optString("vod_score"),
                    vodDoubanScore = o.optString("vod_douban_score"),
                    vodBackdrop = o.optString("vod_pic_slide"),
                    vodLang = o.optString("vod_lang"),
                    vodDuration = o.optString("vod_duration"),
                    vodClass = o.optString("vod_class"),
                    vodPicHeaders = o.optString("vod_pic_headers"),
                    vodTag = o.optString("vod_tag").ifBlank { o.optString("vodTag") },
                )
            )
        }
        return out
    }

    companion object {
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    }
}
