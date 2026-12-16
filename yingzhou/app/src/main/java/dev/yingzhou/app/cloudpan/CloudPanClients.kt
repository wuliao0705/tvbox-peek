package dev.yingzhou.app.cloudpan

import dev.yingzhou.app.data.stringBounded

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.TimeUnit

/** 网盘解析失败，携带明确诊断供 UI 展示。 */
class CloudPanException(val diagnosis: CloudPanDiagnosis, detail: String = "") :
    Exception(if (detail.isBlank()) diagnosis.title else "${diagnosis.title}：$detail")

/**
 * AList / OpenList 客户端：对接用户自己部署的服务公开接口
 * （POST /api/fs/list、POST /api/fs/get，Authorization 令牌）。
 * 挂载在 AList 里的阿里/夸克/115/天翼/百度/UC/123 等网盘由此统一列目录、取直链。
 * 只借鉴公开 API 协议，不含 AList 代码（AGPL）。
 */
class AListClient(
    private val server: String,
    private val token: String,
    private val http: OkHttpClient = defaultClient(),
) {
    private val base = server.trim().trimEnd('/')

    suspend fun list(path: String): List<CloudPanFile> {
        val data = call("/api/fs/list", JSONObject()
            .put("path", normalizePath(path)).put("page", 1).put("per_page", 0).put("refresh", false))
        return parseList(data, normalizePath(path))
    }

    /** 取文件直链与所需请求头。 */
    suspend fun link(path: String): Pair<String, Map<String, String>> {
        val data = call("/api/fs/get", JSONObject().put("path", normalizePath(path)))
        return parseLink(data)
    }

    private suspend fun call(apiPath: String, body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(base + apiPath)
            .header("Authorization", token)
            .header("Content-Type", "application/json")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val text = try {
            http.newCall(request).execute().use { response ->
                val raw = response.body.stringBounded(4 * 1024 * 1024)
                if (response.code == 401 || response.code == 403)
                    throw CloudPanException(CloudPanDiagnosis.CONFIG_INVALID, "AList 令牌被拒绝（HTTP ${response.code}）")
                if (response.code == 429)
                    throw CloudPanException(CloudPanDiagnosis.RATE_LIMITED, "AList 服务限流")
                if (!response.isSuccessful)
                    throw CloudPanException(CloudPanDiagnosis.NETWORK, "AList 返回 HTTP ${response.code}")
                raw
            }
        } catch (e: IOException) {
            throw CloudPanException(CloudPanDiagnosis.NETWORK, e.message.orEmpty().take(80))
        }
        val root = runCatching { JSONObject(text) }.getOrNull()
            ?: throw CloudPanException(CloudPanDiagnosis.NETWORK, "AList 响应不是 JSON，请确认服务地址")
        val code = root.optInt("code", -1)
        if (code != 200) throw diagnose(root.optString("message"))
        root.optJSONObject("data") ?: JSONObject()
    }

    companion object {
        fun defaultClient(): OkHttpClient = dev.yingzhou.app.net.SharedHttp.builder()
            .connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS).build()

        fun normalizePath(path: String): String {
            var p = path.trim()
            // 支持粘贴 AList 网页链接：http://host/d/路径、/p/路径、/#/路径
            val marker = listOf("/d/", "/p/", "/#/").firstOrNull { it in p }
            if (p.startsWith("http") && marker != null) {
                p = "/" + p.substringAfter(marker).substringBefore('?').substringBefore('#')
                p = runCatching { java.net.URLDecoder.decode(p, "UTF-8") }.getOrDefault(p)
            }
            if (!p.startsWith("/")) p = "/$p"
            return p.replace(Regex("/{2,}"), "/")
        }

        fun parseList(data: JSONObject, parentPath: String): List<CloudPanFile> {
            val content: JSONArray = data.optJSONArray("content") ?: return emptyList()
            return (0 until content.length()).mapNotNull { i ->
                val item = content.optJSONObject(i) ?: return@mapNotNull null
                val name = item.optString("name")
                if (name.isBlank()) return@mapNotNull null
                CloudPanFile(
                    name = name,
                    path = normalizePath(parentPath.trimEnd('/') + "/" + name),
                    size = item.optLong("size"),
                    isDir = item.optBoolean("is_dir"),
                    modified = item.optString("modified"),
                )
            }
        }

        fun parseLink(data: JSONObject): Pair<String, Map<String, String>> {
            val rawUrl = data.optString("raw_url")
            if (rawUrl.isBlank()) throw CloudPanException(CloudPanDiagnosis.NO_MEDIA, "AList 未返回直链")
            val headers = linkedMapOf<String, String>()
            data.optJSONObject("header")?.let { obj ->
                obj.keys().forEach { key ->
                    val values = obj.optJSONArray(key)
                    val value = when {
                        values != null && values.length() > 0 -> values.optString(0)
                        else -> obj.optString(key)
                    }
                    if (value.isNotBlank()) headers[key] = value
                }
            }
            return rawUrl to headers
        }

        fun diagnose(message: String): CloudPanException {
            val m = message.lowercase()
            return CloudPanException(when {
                "token" in m || "unauthorized" in m || "401" in m || "403" in m -> CloudPanDiagnosis.CONFIG_INVALID
                "not found" in m || "404" in m || "不存在" in m -> CloudPanDiagnosis.SHARE_EXPIRED
                "rate" in m || "429" in m || "频繁" in m -> CloudPanDiagnosis.RATE_LIMITED
                "password" in m || "密码" in m -> CloudPanDiagnosis.NEED_EXTRACT_CODE
                else -> CloudPanDiagnosis.NETWORK
            }, message.take(120))
        }
    }
}

/**
 * WebDAV 直链构造：用户配置的 WebDAV（AList/坚果云/NAS）文件路径
 * 转为带 Basic 鉴权头的播放地址。纯逻辑，可单测。
 */
object WebDavLink {
    fun build(server: String, username: String, password: String, path: String): Pair<String, Map<String, String>> {
        val base = server.trim().trimEnd('/')
        require(base.startsWith("http://") || base.startsWith("https://")) { "WebDAV 服务地址须为 HTTP(S)" }
        val cleanPath = AListClient.normalizePath(path)
        val encoded = cleanPath.split('/').joinToString("/") { segment ->
            if (segment.isEmpty()) segment
            else URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
        }
        val headers = if (username.isNotBlank()) {
            val credential = Base64.getEncoder().encodeToString("$username:$password".toByteArray(Charsets.UTF_8))
            mapOf("Authorization" to "Basic $credential")
        } else emptyMap()
        return (base + encoded) to headers
    }
}

/** 字幕匹配：在同目录文件里为视频挑最合适的字幕（同名优先、集数匹配、语言偏好）。 */
object SubtitleMatcher {
    private val episodeRegex = Regex("""(?i)(?:s\d{1,2}e|ep?|第)\s*0*(\d{1,4})""")

    fun match(videoName: String, files: List<CloudPanFile>, preferChinese: Boolean = true): CloudPanFile? {
        val subtitles = files.filter { it.isSubtitle }
        if (subtitles.isEmpty()) return null
        val videoBase = videoName.substringBeforeLast('.').lowercase()
        val videoEpisode = episodeRegex.find(videoName)?.groupValues?.get(1)?.toIntOrNull()
        return subtitles.maxByOrNull { sub ->
            val subBase = sub.name.substringBeforeLast('.').lowercase()
            var score = 0
            if (subBase == videoBase) score += 100
            else if (subBase.startsWith(videoBase) || videoBase.startsWith(subBase)) score += 60
            val subEpisode = episodeRegex.find(sub.name)?.groupValues?.get(1)?.toIntOrNull()
            if (videoEpisode != null && subEpisode == videoEpisode) score += 40
            if (preferChinese && listOf("chs", "cht", "zh", "中文", "简", "繁").any { it in subBase }) score += 10
            if (sub.name.endsWith(".ass", true) || sub.name.endsWith(".ssa", true)) score += 2
            score
        }?.takeIf { candidate ->
            val subBase = candidate.name.substringBeforeLast('.').lowercase()
            val subEpisode = episodeRegex.find(candidate.name)?.groupValues?.get(1)?.toIntOrNull()
            subBase == videoBase || subBase.startsWith(videoBase) || videoBase.startsWith(subBase) ||
                (videoEpisode != null && subEpisode == videoEpisode)
        }
    }
}
