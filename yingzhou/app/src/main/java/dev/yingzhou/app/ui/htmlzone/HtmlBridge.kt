package dev.yingzhou.app.ui.htmlzone

import android.content.Context
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.Toast
import dev.yingzhou.app.cloudpan.CloudPanDiagnosis
import dev.yingzhou.app.cloudpan.CloudPanException
import dev.yingzhou.app.cloudpan.CloudPanLinkParser
import dev.yingzhou.app.cloudpan.CloudPanLoginMetaStore
import dev.yingzhou.app.cloudpan.CloudPanProvider
import dev.yingzhou.app.cloudpan.CloudPanResolver
import dev.yingzhou.app.cloudpan.CloudPanStore
import dev.yingzhou.app.cloudpan.cacheKey
import dev.yingzhou.app.push.MagnetLink
import dev.yingzhou.app.data.Episode
import dev.yingzhou.app.data.PlayGroup
import dev.yingzhou.app.data.PlayerData
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.data.YingzhouException
import dev.yingzhou.app.net.SharedHttp
import dev.yingzhou.app.player.PlaybackChainRules
import dev.yingzhou.app.player.PlaybackConnection
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.player.PlaybackNavigation
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume

/**
 * fm 原生桥（WebHome 式，借鉴 WebHTV 的 WebHome + fm SDK 思路独立实现，未抄其代码）。
 *
 * 页面协议要点（内置 bilibili/youtube/panlian/pomo 四页实测口径）：
 * - fm.req(url, opt) 跨域请求，返回 {ok,status,url,headers,body,text,data,error}；
 *   传输层失败也 resolve（ok=false），页面统一按 r.ok 判错，不靠 reject。
 * - fm.play(url,title,opt) / fm.playVod(vod) / fm.vodInline(vod)：episodes 可带
 *   resolve:true + pageUrl，点哪集才回调页面注册的
 *   window.__fmWebHomeInlineResolver(episode) -> {url,format,headers} 还原真实地址；
 *   地址也可能是 data: 清单（自拼 MPD）、解析页/分享页，起播前必须先还原，
 *   不能把网页地址直接塞给 ExoPlayer（此前「地址返回的不是可播媒体」根因）。
 * - fm.pan.check(items) -> {results:[{state:ok|bad|uncertain|unsupported,...}]}；
 *   fm.pan.play({type,url,password,title}) 走网盘登录凭据/AList 还原；
 *   fm.pan.login()/status() 接已有网盘登录界面与凭据状态（不回显凭据）。
 * - fm.config() -> {driveCheck:true,...}，检测真跑才报 true。
 */

/** 页面给的一集：url 可能是直链、data: 清单、播放页或 resolver 占位（如 meep://0）。 */
data class HtmlEpisode(
    val name: String,
    val url: String,
    val pageUrl: String = "",
    val resolve: Boolean = false,
    val format: String = "",
    val headers: Map<String, String> = emptyMap(),
    val extJson: String = "",
)

/** 地址分类（纯规则，可单测）：决定起播前走哪条还原路。 */
object HtmlRestoreRules {
    enum class Kind { DATA_MEDIA, DIRECT, PAGE, PAN_SHARE, MAGNET, UNKNOWN_SCHEME, EMPTY }

    /**
     * @param declaredFormat 页面/resolver 声明的容器格式：油管单流是
     * googlevideo /videoplayback 无扩展名直链，只看 URL 会被判 PAGE
     * 送去网页嗅探必挂；声明了 video/* / dash / mpegurl 就按直链走。
     * 网盘分享链优先于声明格式（分享页声明什么都不能直播）。
     */
    fun kindOf(url: String, declaredFormat: String = ""): Kind {
        val raw = url.trim().substringBefore('|')
        if (raw.isBlank()) return Kind.EMPTY
        val lower = raw.lowercase()
        if (lower.startsWith("data:")) {
            val mime = lower.substringAfter("data:").substringBefore(';').substringBefore(',')
            return if (mime.startsWith("video/") || mime.startsWith("audio/") ||
                "dash+xml" in mime || "mpegurl" in mime) Kind.DATA_MEDIA else Kind.UNKNOWN_SCHEME
        }
        if (lower.startsWith("magnet:")) return Kind.MAGNET
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return if (PlaybackChainRules.isDirectMediaUrl(raw)) Kind.DIRECT else Kind.UNKNOWN_SCHEME
        }
        if (CloudPanLinkParser.parse(raw) != null) return Kind.PAN_SHARE
        if (PlaybackChainRules.isDirectMediaUrl(raw)) return Kind.DIRECT
        val fmt = declaredFormat.trim().lowercase()
        if (fmt.startsWith("video/") || fmt.startsWith("audio/") ||
            "dash+xml" in fmt || "mpegurl" in fmt ||
            fmt in setOf("mp4", "m3u8", "mpd", "hls", "dash")) return Kind.DIRECT
        return Kind.PAGE
    }

    /** data: 清单的容器格式（页面没声明 format 时靠 mime 定，Exo 不靠猜）。 */
    fun dataFormat(url: String, declared: String = ""): String {
        if (declared.isNotBlank()) return declared
        val mime = url.trim().lowercase().substringAfter("data:", "")
            .substringBefore(';').substringBefore(',')
        return when {
            "dash+xml" in mime -> "application/dash+xml"
            "mpegurl" in mime -> "application/x-mpegURL"
            mime.startsWith("video/") || mime.startsWith("audio/") -> mime
            else -> ""
        }
    }

    /** resolver 返回值是否可用：有 url 且不是又一个网页占位。 */
    fun resolverUsable(url: String): Boolean =
        kindOf(url) == Kind.DATA_MEDIA || kindOf(url) == Kind.DIRECT ||
            kindOf(url) == Kind.PAGE
}

/**
 * 选集 token 编解码：url + \u0001 + JSON 元数据（请求头/格式/resolve/pageUrl/ext/会话）。
 * 旧版 token（\u0001 后直接是请求头 JSON）继续可读，历史记录不失效。
 */
object HtmlTokenCodec {
    data class Decoded(val episode: HtmlEpisode, val session: String)

    fun encode(episode: HtmlEpisode, session: String): String {
        val meta = JSONObject()
            .put("v", 2)
            .put("name", episode.name)
            .put("pageUrl", episode.pageUrl)
            .put("resolve", episode.resolve)
            .put("format", episode.format)
            .put("session", session)
            .put("h", JSONObject(episode.headers as Map<*, *>))
        if (episode.extJson.isNotBlank()) meta.put("ext", episode.extJson)
        return episode.url + "\u0001" + meta.toString()
    }

    fun decode(token: String): Decoded {
        val parts = token.split("\u0001", limit = 2)
        val url = parts[0]
        if (parts.size < 2) return Decoded(HtmlEpisode("", url), "")
        val meta = runCatching { JSONObject(parts[1]) }.getOrNull()
            ?: return Decoded(HtmlEpisode("", url), "")
        if (meta.optInt("v") != 2) {
            // 旧版：整段就是请求头。
            val headers = buildMap { meta.keys().forEach { put(it, meta.optString(it)) } }
            return Decoded(HtmlEpisode("", url, headers = headers), "")
        }
        val headers = meta.optJSONObject("h")?.let { h ->
            buildMap { h.keys().forEach { put(it, h.optString(it)) } }
        }.orEmpty()
        return Decoded(
            HtmlEpisode(
                name = meta.optString("name"), url = url,
                pageUrl = meta.optString("pageUrl"),
                resolve = meta.optBoolean("resolve"),
                format = meta.optString("format"),
                headers = headers,
                extJson = meta.optString("ext"),
            ),
            meta.optString("session"),
        )
    }
}

/** fm.req 重试/超时/默认头策略（纯规则，可单测）。 */
object HtmlReqPolicy {
    const val DEFAULT_UA =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    /** timeout 口径：页面传秒（20）；传毫秒的大数（>600）按毫秒折算；钳到 3–60 秒。 */
    fun timeoutSeconds(raw: Long): Long = when {
        raw <= 0L -> 20L
        raw > 600L -> (raw / 1000L).coerceIn(3L, 60L)
        else -> raw.coerceIn(3L, 60L)
    }

    /** 只重试幂等方法：POST 重放可能重复下单/重复登录，绝不自动重试。 */
    fun maxAttempts(method: String): Int =
        if (method.equals("GET", true) || method.equals("HEAD", true)) 3 else 1

    /** connection closed / reset / EOF 这类瞬时断连与网关 502/503/504 才重试。 */
    fun shouldRetry(method: String, attempt: Int, status: Int?, error: Throwable?): Boolean {
        if (attempt >= maxAttempts(method)) return false
        if (status != null) return status in setOf(502, 503, 504)
        return error is IOException
    }

    fun backoffMs(attempt: Int): Long = when (attempt) {
        1 -> 400L
        2 -> 900L
        else -> 1600L
    }

    /** 传输失败的人话原因（页面直接展示，不再裸抛 "connection closed"）。 */
    fun friendlyError(error: Throwable, attempts: Int): String {
        val raw = (error.message ?: error.javaClass.simpleName).take(80)
        val kind = when {
            "closed" in raw.lowercase() || "reset" in raw.lowercase() ||
                "eof" in raw.lowercase() || "broken pipe" in raw.lowercase() ->
                "连接被服务器中断"
            "timeout" in raw.lowercase() || "timed out" in raw.lowercase() -> "请求超时"
            "unable to resolve host" in raw.lowercase() -> "域名解析失败（网络或 DNS 问题）"
            else -> "网络请求失败"
        }
        return if (attempts > 1) "$kind（已重试 $attempts 次）：$raw" else "$kind：$raw"
    }
}

/** fm.pan.check 状态映射（纯规则，可单测）：只在确证失效时报 bad，避免误删可用资源。 */
object HtmlPanCheckRules {
    private val deadMarkers = listOf(
        "链接已失效", "分享已取消", "分享已过期", "文件不存在", "该分享不存在",
        "链接不存在", "已被删除", "share has expired", "link expired", "not found",
    )

    /**
     * @param providerKnown 是否识别为已知网盘分享
     * @param httpStatus 探测状态码，null=探测本身失败（网络问题，不判死）
     * @param bodySnippet 探测页前段文本
     * @param login 该网盘（或 AList）是否已登录/已配置
     */
    fun state(providerKnown: Boolean, httpStatus: Int?, bodySnippet: String): String = when {
        !providerKnown -> "unsupported"
        httpStatus == 404 || httpStatus == 410 -> "bad"
        bodySnippet.isNotBlank() && deadMarkers.any { it in bodySnippet.lowercase() } -> "bad"
        httpStatus != null && httpStatus in 200..399 -> "uncertain"
        else -> "uncertain"
    }

    /** 页面 type 字符串 -> 网盘供应商（与内置页口径对齐）。 */
    fun providerOfType(type: String): CloudPanProvider = when (type.trim().lowercase()) {
        "aliyun", "alipan", "ali" -> CloudPanProvider.ALIYUN
        "quark" -> CloudPanProvider.QUARK
        "uc" -> CloudPanProvider.UC
        "baidu", "baidupan" -> CloudPanProvider.BAIDU
        "tianyi", "189", "cloud189", "189cloud" -> CloudPanProvider.TIANYI
        "123", "pan123" -> CloudPanProvider.PAN123
        "xunlei" -> CloudPanProvider.XUNLEI
        "115", "pan115", "115pan" -> CloudPanProvider.PAN115
        "mobile", "139", "mobile139", "139yun", "caiyun" -> CloudPanProvider.MOBILE139
        "guangya", "guangyapan" -> CloudPanProvider.GUANGYA
        "alist", "openlist" -> CloudPanProvider.ALIST
        "webdav" -> CloudPanProvider.WEBDAV
        else -> CloudPanProvider.UNKNOWN
    }

    fun typeOfProvider(provider: CloudPanProvider): String = when (provider) {
        CloudPanProvider.ALIYUN -> "aliyun"
        CloudPanProvider.QUARK -> "quark"
        CloudPanProvider.UC -> "uc"
        CloudPanProvider.BAIDU -> "baidu"
        CloudPanProvider.TIANYI -> "tianyi"
        CloudPanProvider.PAN123 -> "123"
        CloudPanProvider.XUNLEI -> "xunlei"
        CloudPanProvider.PAN115 -> "115"
        CloudPanProvider.MOBILE139 -> "mobile"
        CloudPanProvider.GUANGYA -> "guangya"
        CloudPanProvider.ALIST -> "alist"
        CloudPanProvider.WEBDAV -> "webdav"
        CloudPanProvider.UNKNOWN -> "http"
    }
}

/**
 * 页面 resolver 注册表：进播放页后 HTML 专区退出组合，WebView 若随之销毁，
 * 切集时就没法再回调 __fmWebHomeInlineResolver。起播时把 WebView 交给这里保活
 * （只保最近一个会话），切集/下一集经它回调页面还原地址；新页面打开或用户
 * 在专区主动关闭页面时释放销毁。
 */
object HtmlResolverRegistry {
    private val lock = Any()
    private var session: String = ""
    private var webView: WebView? = null
    private val pending = ConcurrentHashMap<String, (String?) -> Unit>()

    /** 登记当前页面，返回会话 id；旧会话的 WebView 在此销毁。 */
    fun attach(view: WebView): String {
        val id = "html-" + UUID.randomUUID()
        synchronized(lock) {
            val old = webView
            session = id
            webView = view
            if (old != null && old !== view) old.post { runCatching { old.destroy() } }
        }
        // 旧会话的待解析请求立即结束，不让切集等满 35 秒超时。
        val stale = pending.values.toList(); pending.clear()
        stale.forEach { runCatching { it(null) } }
        return id
    }

    fun isAlive(id: String): Boolean = synchronized(lock) { id.isNotBlank() && id == session && webView != null }

    fun isRetained(view: WebView): Boolean = synchronized(lock) { webView === view }

    /** 用户在专区主动关闭页面：释放并销毁，不再为播放保活。 */
    fun release(view: WebView) {
        val mine = synchronized(lock) {
            if (webView === view) { webView = null; session = ""; true } else false
        }
        // 旧 View 的迟到释放不能清掉新会话的请求。
        if (mine) {
            val stale = pending.values.toList(); pending.clear()
            stale.forEach { runCatching { it(null) } }
        }
    }

    fun onResult(callId: String, payloadJson: String?) {
        pending.remove(callId)?.invoke(payloadJson)
    }

    /**
     * 回调页面 resolver 还原一集。返回 {url,format,headers} 或 null（页面没注册/
     * 返回空/会话已失效）；页面抛错时抛带页面原因的异常，调用方决定是否嗅探兜底。
     */
    suspend fun resolve(sessionId: String, episode: HtmlEpisode): JSONObject? {
        val view = synchronized(lock) {
            if (sessionId.isBlank() || sessionId != session) null else webView
        } ?: return null
        val callId = "rz-" + UUID.randomUUID()
        val ep = JSONObject()
            .put("name", episode.name).put("url", episode.url)
            .put("pageUrl", episode.pageUrl).put("resolve", episode.resolve)
        if (episode.extJson.isNotBlank()) {
            runCatching { ep.put("ext", JSONObject(episode.extJson)) }
        }
        val script = "(function(){var id=${JSONObject.quote(callId)};" +
            "function done(v){try{YingzhouHtml.resolverResult(id,v==null?'':JSON.stringify(v));}catch(e){}}" +
            "try{var fn=window.__fmWebHomeInlineResolver;" +
            "if(typeof fn!=='function'){done(null);return;}" +
            "Promise.resolve(fn($ep)).then(done,function(e){" +
            "done({error:String((e&&e.message)||e||'页面解析失败')});});" +
            "}catch(e){done({error:String((e&&e.message)||e)});}})();"
        val payload = try {
            withTimeout(35_000) {
                suspendCancellableCoroutine<String?> { cont ->
                    pending[callId] = { value -> if (cont.isActive) cont.resume(value) }
                    cont.invokeOnCancellation { pending.remove(callId) }
                    view.post {
                        if (!isAlive(sessionId)) { onResult(callId, null); return@post }
                        runCatching { view.evaluateJavascript(script, null) }
                            .onFailure { onResult(callId, null) }
                    }
                }
            }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            // 只是 resolver 超时（父协程还活着）：返回 null 走嗅探兜底，不误杀调用方。
            if (kotlinx.coroutines.currentCoroutineContext().isActive) null else throw e
        }
        if (payload.isNullOrBlank() || payload == "null") return null
        val obj = runCatching { JSONObject(payload) }.getOrNull() ?: return null
        val error = obj.optString("error")
        if (error.isNotBlank()) throw YingzhouException("页面解析失败：$error")
        return obj.takeIf { it.optString("url").isNotBlank() }
    }
}

/**
 * fm.vodInline / fm.playVod 载荷解析（纯规则，可单测）。
 * 旧口径：{vod_name, vod_play_from, mark, episodes:[{name,url,resolve,pageUrl,format,headers,ext}]}
 * 新口径加 groups:[{name, episodes:[...]}] 多线路：第一条主线、其余备用线
 * （B站 DASH 主线 + durl 整合流备用、油管 adaptive 主线 + HLS/单流备用），
 * 备用线与主线同集下标对齐，播放失败自动换线按同下标切过去。
 * groups 与 episodes 同时给时以 groups 为准；只给 episodes 时合成单组。
 */
object HtmlVodParser {
    data class Parsed(
        val title: String,
        val pic: String,
        val groupName: String,
        val mark: String,
        val groups: List<Pair<String, List<HtmlEpisode>>>,
    ) {
        val episodes: List<HtmlEpisode> get() = groups.firstOrNull()?.second.orEmpty()
    }

    fun headersOf(opt: JSONObject?): Map<String, String> {
        val out = linkedMapOf<String, String>()
        listOf("headers", "header").forEach { key ->
            opt?.optJSONObject(key)?.let { h -> h.keys().forEach { out[it] = h.optString(it) } }
        }
        opt?.optString("referer")?.takeIf { it.isNotBlank() }?.let { out["Referer"] = it }
        return out
    }

    private fun episodesOf(arr: org.json.JSONArray?, baseHeaders: Map<String, String>): List<HtmlEpisode> {
        if (arr == null) return emptyList()
        val out = mutableListOf<HtmlEpisode>()
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val url = e.optString("url")
            if (url.isBlank()) continue
            out += HtmlEpisode(
                name = e.optString("name", "第${i + 1}集"),
                url = url,
                pageUrl = e.optString("pageUrl"),
                resolve = e.optBoolean("resolve"),
                format = e.optString("format"),
                headers = baseHeaders + headersOf(e),
                extJson = e.optJSONObject("ext")?.toString().orEmpty(),
            )
        }
        return out
    }

    fun parse(v: JSONObject): Parsed {
        val title = v.optString("vod_name").ifBlank { v.optString("title", "HTML 播放") }
        val pic = v.optString("vod_pic").ifBlank { v.optString("pic") }
        val group = v.optString("vod_play_from").ifBlank { "HTML" }
        val baseHeaders = headersOf(v)
        val groups = mutableListOf<Pair<String, List<HtmlEpisode>>>()
        v.optJSONArray("groups")?.let { arr ->
            for (i in 0 until arr.length()) {
                val g = arr.optJSONObject(i) ?: continue
                val eps = episodesOf(g.optJSONArray("episodes"), baseHeaders + headersOf(g))
                if (eps.isEmpty()) continue
                val name = g.optString("name")
                    .ifBlank { g.optString("vod_play_from") }
                    .ifBlank { if (i == 0) group else "备用线路${i}" }
                groups += name to eps
            }
        }
        if (groups.isEmpty()) {
            var episodes = episodesOf(v.optJSONArray("episodes"), baseHeaders)
            if (episodes.isEmpty()) {
                val url = v.optString("url").ifBlank { v.optString("playUrl") }
                if (url.isNotBlank()) {
                    episodes = listOf(HtmlEpisode(
                        title, url, pageUrl = v.optString("pageUrl"),
                        resolve = v.optBoolean("resolve"),
                        format = v.optString("format"), headers = baseHeaders,
                        extJson = v.optJSONObject("ext")?.toString().orEmpty(),
                    ))
                }
            }
            if (episodes.isNotEmpty()) groups += group to episodes
        }
        return Parsed(title, pic, groups.firstOrNull()?.first ?: group, v.optString("mark"), groups)
    }
}

/** HTML 起播与切集还原：所有地址先还原成可播媒体再交给播放器。 */
object HtmlPlayback {

    /**
     * @param groups 多线路（线路名 to 该线集数）：第一条是主线，mark 在主线内选集；
     * 其余是备用线路（如 B站整合流/油管单流），与主线同集下标对齐，
     * 播放失败时自动换线逻辑按同 episodeIndex 切过去。为空时退回单组旧口径。
     * 此前单组单集无备用线路：主线一挂只能同址重试后放弃。
     */
    suspend fun play(
        context: Context, title: String, pic: String, groupName: String,
        episodes: List<HtmlEpisode>, mark: String = "", session: String = "",
        groups: List<Pair<String, List<HtmlEpisode>>> = emptyList(),
    ) {
        val allGroups = groups.filter { it.second.isNotEmpty() }
            .ifEmpty { listOf(groupName to episodes) }
        val primary = allGroups[0].second
        require(primary.isNotEmpty()) { "没有可播放的集数" }
        val index = primary.indexOfFirst { it.name == mark }
            .takeIf { it >= 0 } ?: primary.indexOfFirst { it.url.isNotBlank() }.coerceAtLeast(0)
        // 首集先还原（resolver/嗅探/格式/请求头），失败直接把原因抛回页面，
        // 不再把解析页地址塞进播放器等 Exo 报「不是可播媒体」。
        val data = restore(context, primary[index], session)
        val id = "html-" + UUID.randomUUID()
        fun encode(eps: List<HtmlEpisode>) = eps.map { ep ->
            Episode(ep.name.ifBlank { title }, HtmlTokenCodec.encode(ep, session))
        }
        val playGroups = allGroups.map { (name, eps) ->
            PlayGroup(name.ifBlank { "HTML" }, encode(eps))
        }
        val eps = playGroups[0].episodes
        val vod = Vod(
            vodId = id, vodName = title.ifBlank { "HTML 播放" }, vodPic = pic,
            vodRemarks = "HTML 专区", typeName = "HTML",
            vodPlayFrom = allGroups[0].first.ifBlank { groupName },
        )
        val item = PlaybackItem(
            vod.vodName, eps[index].name, data, "html:$id", id, 0, index,
            eps[index].url, 0, vod,
            playGroups, "",
            sourceKind = "HTML",
        )
        withContext(Dispatchers.Main.immediate) {
            val connection = PlaybackConnection(context)
            try {
                connection.bind()
                val service = withTimeout(8_000) { connection.service.filterNotNull().first() }
                service.accept(item)
                PlaybackNavigation.requestActive()
            } finally {
                connection.close()
            }
        }
    }

    /** 切集/续播还原（PlaybackSource 的 HTML 分支调用）。 */
    suspend fun resolveToken(context: Context, token: String): PlayerData {
        val decoded = HtmlTokenCodec.decode(token)
        return restore(context, decoded.episode, decoded.session)
    }

    /**
     * 单集还原管线：
     * 1) resolve:true 先回调页面 resolver（保活 WebView），拿到直链/data 清单；
     *    resolver 不可用时，pageUrl 是网页就走订阅解析+嗅探兜底；
     * 2) data: 清单按 mime 定格式；直链补请求头归一与格式推断；
     * 3) 解析页/分享页走 PushResolver.resolveViaParses（JSON 解析→网页嗅探 m3u8/mp4），
     *    请求头全程透传合并；
     * 4) 网盘分享链不假装能播：抛登录/转存引导；磁力与未知占位同理明说。
     */
    suspend fun restore(context: Context, episode: HtmlEpisode, session: String): PlayerData {
        var ep = episode
        if (ep.resolve) {
            val resolved = try {
                HtmlResolverRegistry.resolve(session, ep)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (ep.pageUrl.isBlank() && HtmlRestoreRules.kindOf(ep.url) != HtmlRestoreRules.Kind.PAGE) throw e
                null // 有网页地址可嗅探兜底时不直接判死
            }
            if (resolved != null) {
                val url = resolved.optString("url")
                if (HtmlRestoreRules.resolverUsable(url)) {
                    val headers = resolved.optJSONObject("headers")?.let { h ->
                        buildMap { h.keys().forEach { put(it, h.optString(it)) } }
                    }.orEmpty()
                    ep = ep.copy(
                        url = url, resolve = false,
                        format = resolved.optString("format").ifBlank { ep.format },
                        headers = ep.headers + headers,
                    )
                }
            } else if (HtmlRestoreRules.kindOf(ep.url) == HtmlRestoreRules.Kind.UNKNOWN_SCHEME &&
                ep.pageUrl.isBlank()
            ) {
                throw YingzhouException(
                    "这一集要靠页面现场解析，但 HTML 页面已关闭",
                    "回 HTML 专区重新打开该页面再点播；切集解析依赖页面保活。",
                )
            }
        }
        val (cleanUrl, pipeHeaders) = PlaybackChainRules.splitPipeHeaders(ep.url)
        val headers = pipeHeaders + ep.headers
        return when (HtmlRestoreRules.kindOf(cleanUrl, ep.format)) {
            HtmlRestoreRules.Kind.DATA_MEDIA -> PlayerData(
                url = cleanUrl, header = PlaybackChainRules.normalizeHeaders(cleanUrl, headers),
                format = HtmlRestoreRules.dataFormat(cleanUrl, ep.format),
            )
            HtmlRestoreRules.Kind.DIRECT -> PlayerData(
                url = cleanUrl,
                header = PlaybackChainRules.normalizeHeaders(cleanUrl, headers),
                format = PlaybackChainRules.inferFormat(cleanUrl, ep.format),
            )
            HtmlRestoreRules.Kind.PAGE -> {
                val target = cleanUrl
                val payload = try {
                    dev.yingzhou.app.push.PushResolver(context.applicationContext)
                        .resolveViaParses(target, headers)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    throw YingzhouException(
                        e.message ?: "解析页还原失败",
                        "地址是解析/分享网页，已试订阅解析与网页嗅探仍没拿到 m3u8/mp4 直链，可换一条线路。",
                    )
                }
                PlayerData(
                    url = payload.url,
                    header = PlaybackChainRules.normalizeHeaders(payload.url, headers + payload.headers),
                    format = PlaybackChainRules.inferFormat(
                        payload.url, ep.format.ifBlank { payload.format }),
                    subtitle = payload.subtitle,
                )
            }
            HtmlRestoreRules.Kind.PAN_SHARE -> {
                // 夸克/百度已登录时直连转存取链（与 fm.pan.play 同路），
                // 不再登录了还报不能播；多文件需选集时引导走网盘播放选文件。
                val store = CloudPanStore(context)
                val share = CloudPanLinkParser.parse(cleanUrl)
                if (share != null &&
                    (share.provider == CloudPanProvider.QUARK ||
                        share.provider == CloudPanProvider.BAIDU) &&
                    store.isConfigured(share.provider)) {
                    when (val result = CloudPanResolver.resolve(cleanUrl, store)) {
                        is CloudPanResolver.Result.Playable -> PlayerData(
                            url = result.payload.url,
                            header = PlaybackChainRules.normalizeHeaders(
                                result.payload.url, headers + result.payload.headers),
                            format = PlaybackChainRules.inferFormat(
                                result.payload.url, ep.format),
                            subtitle = result.payload.subtitle,
                        )
                        is CloudPanResolver.Result.FileList -> throw YingzhouException(
                            "分享里有 ${result.files.size} 个文件，需先选文件",
                            "在 HTML 页点该资源的「播放」走网盘选文件，或只分享单个视频文件。",
                        )
                    }
                } else {
                    throw YingzhouException(
                        "这是网盘分享链接，不能直接播放",
                        "先在 HTML 专区点「网盘登录」登录对应网盘（夸克/百度登录后自动转存播放），或配置 AList 后走网盘播放。",
                    )
                }
            }
            HtmlRestoreRules.Kind.MAGNET -> throw YingzhouException(
                "这是磁力链接，需先选文件",
                "回 HTML 页点该资源播放，会直接打开磁力选文件（与推送播放同一磁力引擎）。",
            )
            HtmlRestoreRules.Kind.EMPTY -> throw YingzhouException("播放地址为空")
            HtmlRestoreRules.Kind.UNKNOWN_SCHEME -> {
                // resolve 占位且页面已失效、但带 pageUrl 网页：嗅探兜底。
                if (ep.pageUrl.startsWith("http")) {
                    restore(context, ep.copy(url = ep.pageUrl, resolve = false), session)
                } else {
                    throw YingzhouException(
                        "页面给的地址不是可播媒体：${cleanUrl.take(60)}",
                        "回 HTML 专区重新点播，或换一条直链线路。",
                    )
                }
            }
        }
    }
}

/** fm.pan.play 命中网盘目录时交专区原生选文件（不再把用户赶去推送播放）。 */
data class PanFileRequest(
    val input: String,
    val title: String,
    val files: List<dev.yingzhou.app.cloudpan.CloudPanFile>,
    val parentPath: String,
    /** 分享隔离键：迟到结果与当前请求不一致时丢弃，防文件列表串台。 */
    val shareKey: String = "",
    /** 单调递增请求号：新点播/取消后旧异步结果一律作废。 */
    val requestId: Long = 0,
)

/** fm.pan.play type=magnet / fm.play 磁力时交专区原生磁力选文件。 */
data class MagnetRequest(
    val magnet: String,
    val title: String,
    val requestId: Long = 0,
)

/** 磁力入口归一（纯规则，可单测）：magnet 直达、thunder 解内层、其余 null。 */
object HtmlMagnetRules {
    fun normalize(url: String, declaredType: String = ""): String? {
        val raw = url.trim()
        val candidate = when {
            raw.startsWith("magnet:", true) -> raw
            raw.startsWith("thunder://", true) -> MagnetLink.decodeThunder(raw) ?: return null
            declaredType.equals("magnet", true) -> MagnetLink.extract(raw) ?: return null
            else -> return null
        }
        return candidate.takeIf { MagnetLink.isValid(it) }
    }
}

/**
 * 链接型 HTML 页首屏桥注入：先用 OkHttp 预取 HTML、注入 fm 桥再
 * loadDataWithBaseURL，页面首屏脚本运行时 window.fm 已存在（此前
 * loadUrl + onPageFinished 补注入，首屏查 fm 的页面会降级）。
 * 预取失败/非 HTML/超限时调用方回退 loadUrl + onPageStarted 补注入，
 * 不假装 document-start（工程未引 androidx.webkit）。
 */
object HtmlLinkLoader {
    data class Loaded(val finalUrl: String, val html: String, val setCookies: List<String>)

    fun shouldPrefetch(url: String): Boolean =
        url.startsWith("http://") || url.startsWith("https://")

    fun isHtmlContentType(contentType: String?): Boolean {
        val mime = contentType.orEmpty().substringBefore(';').trim().lowercase()
        return mime.isEmpty() || mime == "text/html"
    }

    suspend fun fetch(url: String, cookie: String?): Loaded? =
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            runCatching {
                val builder = Request.Builder().url(url)
                    .header("User-Agent", HtmlReqPolicy.DEFAULT_UA)
                    .header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
                if (!cookie.isNullOrBlank()) builder.header("Cookie", cookie)
                // 预取封顶 20 秒：再慢就回退 loadUrl 渐进渲染（桥靠
                // onPageStarted/onPageFinished 补注入），不让用户白等半分钟
                // 以为打不开。ARCHIVE 17 子站 2026-12-18 实测单页 18–838KB。
                val client = SharedHttp.builder()
                    .connectTimeout(10, TimeUnit.SECONDS)
                    .readTimeout(15, TimeUnit.SECONDS)
                    .callTimeout(20, TimeUnit.SECONDS)
                    .build()
                client.newCall(builder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    if (!isHtmlContentType(resp.header("Content-Type"))) return@use null
                    // CSP 等响应头语义 loadData 无法重放：回退原生 loadUrl，不假装等价。
                    if (resp.header("Content-Security-Policy") != null) return@use null
                    val body = resp.body ?: return@use null
                    if (body.contentLength() > 8L * 1024 * 1024) return@use null
                    val charset = body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
                    // 内层 use 超限回 null（bytes 为 ByteArray?），须在此判空回退外层，
                    // 否则 String(bytes, charset) 类型不匹配（ByteArray? vs ByteArray）。
                    val bytes: ByteArray? = body.byteStream().use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            if (out.size() > 8 * 1024 * 1024) return@use null
                        }
                        out.toByteArray()
                    }
                    if (bytes == null) return@use null
                    val html = String(bytes, charset)
                    Loaded(resp.request.url.toString(), html, resp.headers("Set-Cookie"))
                }
            }.getOrNull()
        }
}

/** fm 桥注入脚本：页面脚本运行前装好 window.fm / fongmiClient。 */
object HtmlBridgeScript {
    fun inject(html: String, pageId: String = ""): String {
        val script = "<script>window.__yzPageId=" + JSONObject.quote(pageId) + ";" + JS + "</script>"
        val head = Regex("(?i)<head[^>]*>").find(html)
        if (head != null) {
            return html.replaceRange(head.range.last + 1, head.range.last + 1, script)
        }
        // 无 head：插到 DOCTYPE/html 标签之后，不把脚本放到 DOCTYPE 前改变解析模式。
        val anchor = Regex("(?is)<!doctype[^>]*>|<html[^>]*>").find(html)
        return if (anchor != null) {
            html.replaceRange(anchor.range.last + 1, anchor.range.last + 1, script)
        } else {
            script + html
        }
    }

    // 注意：不用 $ 模板字面量，避免 Kotlin 字符串插值问题。
    val JS = """
(function(){
 if(window.fm&&window.fm.__yingzhou)return;
 var seq=0,pending={};
 window.__yzCb=function(id,ok,payload){var p=pending[id];if(!p)return;delete pending[id];
   if(ok)p.resolve(payload);else p.reject(new Error(payload&&payload.message||'请求失败'));};
 function call(method,args){return new Promise(function(resolve,reject){
   var id='r'+(++seq);pending[id]={resolve:resolve,reject:reject};
   try{YingzhouHtml.call(id,method,JSON.stringify(args||{}));}
   catch(e){delete pending[id];reject(e);}});}
 function cacheKey(k,ns){return 'yz:'+(window.__yzPageId||'')+':'+(ns||'')+':'+k;}
 function cacheGet(k,ns){try{var v=localStorage.getItem(cacheKey(k,ns));
   if(v==null)v=localStorage.getItem('yz:'+(ns||'')+':'+k);
   return Promise.resolve(v==null?null:JSON.parse(v));}catch(e){return Promise.resolve(null);}}
 function cacheSet(k,v,ns){try{localStorage.setItem(cacheKey(k,ns),JSON.stringify(v));}catch(e){}
   return Promise.resolve(true);}
 function playArgs(url,title,opt){
   if(url&&typeof url==='object'){opt=url;title=opt.title||opt.name||'';url=opt.url||opt.playUrl||'';}
   return {url:url||'',title:title||'',opt:opt||{}};}
 var fm={__yingzhou:true,
  req:function(url,opt){return call('req',{url:url,opt:opt||{}});},
  play:function(url,title,opt){return call('play',playArgs(url,title,opt));},
  playUrl:function(url,title,opt){return call('play',playArgs(url,title,opt));},
  playVod:function(vod){return call('vod',{vod:vod||{}});},
  vodInline:function(vod){return call('vod',{vod:vod||{}});},
  search:function(kw,opt){return call('search',{kw:kw,opt:opt||{}});},
  config:function(){return call('config',{});},
  cache:{get:cacheGet,set:cacheSet,
    remove:function(k,ns){try{localStorage.removeItem(cacheKey(k,ns));localStorage.removeItem('yz:'+(ns||'')+':'+k);}catch(e){}return Promise.resolve(true);}},
  ui:{setChrome:function(opt){var m=(opt&&opt.mode)||'';window.__yzChromeMode=m;return call('setChrome',{opt:opt||{}});},
      getViewport:function(){return Promise.resolve({chromeMode:window.__yzChromeMode||'edge',width:window.innerWidth,height:window.innerHeight,devicePixelRatio:window.devicePixelRatio||1,safeArea:{top:0,bottom:0,left:0,right:0}});},
      toast:function(m){try{YingzhouHtml.toast(String(m||''));}catch(e){}return Promise.resolve(true);}},
  pan:{check:function(items){return call('panCheck',{items:items||[]});},
       play:function(p){return call('panPlay',{payload:p||{}});},
       login:function(type){if(type&&typeof type==='object')type=type.type||type.provider||'';return call('panLogin',{type:type||''});},
       status:function(){return call('panStatus',{});}},
  ext:{log:function(tag,data){return call('extLog',{tag:String(tag||''),data:data==null?'':(typeof data==='string'?data:JSON.stringify(data))});}},
  res:function(url,opt){try{return YingzhouHtml.res(String(url||''),JSON.stringify(opt||{}));}catch(e){return url;}},
  preloadArtwork:function(url,wall){return call('preloadArtwork',{url:String(url||''),wall:String(wall||'')});},
  ctrl:function(action){return call('ctrl',{action:String(action||'')});}};
 fm.video={play:function(v){return fm.playVod(v);}};
 fm.player={play:function(v){return fm.playVod(v);}};
 window.fm=fm;window.fongmiBridge=fm;window.fongmi=fm;
 window.fongmiClient={isLeanback:false,isMobile:true,app:'yingzhou'};
 try{window.dispatchEvent(new Event('fmsdk'));}catch(e){}
 try{window.dispatchEvent(new CustomEvent('fmviewport',{detail:{chromeMode:'edge'}}));}catch(e){}
})();
""".trimIndent()
}

internal class HtmlBridge(
    private val context: Context,
    private val webView: () -> WebView?,
    private val session: () -> String,
    private val onSearch: (String) -> Unit,
    private val onPanLogin: (String) -> Unit,
    private val onPanFiles: (PanFileRequest) -> Unit = {},
    private val onChrome: (String) -> Unit = {},
    private val onMagnet: (MagnetRequest) -> Unit = {},
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val requestSeq = java.util.concurrent.atomic.AtomicLong(0)

    private fun reply(id: String, ok: Boolean, payload: String) {
        webView()?.post {
            webView()?.evaluateJavascript(
                "window.__yzCb&&__yzCb(${JSONObject.quote(id)},$ok,$payload)", null,
            )
        }
    }

    @JavascriptInterface
    fun toast(message: String) {
        webView()?.post { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
    }

    /**
     * fm.res 同步返回 /webResource 回环地址（headers 服务端绑定在网关）：
     * 带 Referer/UA 的封面与 data: 清单分片靠它过防盗链与拖动 Range。
     * 非 http(s)（data:/blob:）原样返回；网关不可用回退原地址，不假装代理。
     */
    @JavascriptInterface
    fun res(url: String, optJson: String): String {
        val target = url.trim()
        if (!target.startsWith("http://", true) && !target.startsWith("https://", true)) return url
        val opt = runCatching { JSONObject(optJson) }.getOrNull() ?: JSONObject()
        val headers = headersOf(opt).filterValues { it.isNotBlank() }
        return runCatching {
            dev.yingzhou.app.AppGraph.pythonBridge
                .webResourceUrl(target, headers, opt.optString("format"))
        }.getOrDefault(url)
    }

    @JavascriptInterface
    fun resolverResult(callId: String, payloadJson: String) {
        HtmlResolverRegistry.onResult(callId, payloadJson)
    }

    @JavascriptInterface
    fun call(id: String, method: String, argsJson: String) {
        scope.launch {
            try {
                val args = JSONObject(argsJson)
                val result: String = when (method) {
                    "req" -> req(args)
                    "play" -> { play(args); "true" }
                    "vod" -> { vod(args.optJSONObject("vod") ?: JSONObject()); "true" }
                    "panPlay" -> panPlay(args.optJSONObject("payload") ?: JSONObject())
                    "panCheck" -> panCheck(args.optJSONArray("items") ?: JSONArray())
                    "panLogin" -> {
                        val type = args.optString("type")
                        val provider = HtmlPanCheckRules.providerOfType(type)
                        withContext(Dispatchers.Main) { onPanLogin(type) }
                        JSONObject()
                            .put("ok", provider != CloudPanProvider.UNKNOWN || type.isBlank())
                            .put("type", HtmlPanCheckRules.typeOfProvider(provider))
                            .put("label", provider.label)
                            .put("login", provider != CloudPanProvider.UNKNOWN &&
                                CloudPanStore(context).isConfigured(provider))
                            .put("message", when {
                                type.isBlank() -> "已打开网盘登录列表"
                                provider == CloudPanProvider.UNKNOWN ->
                                    "未识别网盘类型「$type」，已打开登录列表请手动选择"
                                else -> "已打开${provider.label}登录"
                            }).toString()
                    }
                    "setChrome" -> {
                        val mode = args.optJSONObject("opt")?.optString("mode").orEmpty()
                        withContext(Dispatchers.Main) { onChrome(mode) }
                        JSONObject().put("ok", true).put("mode", mode)
                            .put("applied", mode == "edge" || mode == "immersive" || mode == "normal")
                            .toString()
                    }
                    "ctrl" -> {
                        val action = args.optString("action")
                        if (action == "stop" || action == "pause") {
                            withContext(Dispatchers.Main) {
                                webView()?.evaluateJavascript(
                                    "document.querySelectorAll('video,audio')" +
                                        ".forEach(function(m){try{m.pause();}catch(e){}});",
                                    null,
                                )
                            }
                        }
                        JSONObject().put("ok", action == "stop" || action == "pause")
                            .put("action", action).toString()
                    }
                    "extLog" -> {
                        // 页面诊断日志真落 AppLog（此前空转，YouTube 页排障信息全丢）。
                        dev.yingzhou.app.diagnostics.AppLog.record(
                            "接口", "HTML " + args.optString("tag").take(60),
                            detail = args.optString("data").take(500))
                        "true"
                    }
                    "preloadArtwork" -> preloadArtwork(args).toString()
                    "panStatus" -> panStatusJson().toString()
                    "config" -> JSONObject()
                        .put("driveCheck", true).put("app", "yingzhou")
                        .put("panLogin", true).put("panFileSelect", true)
                        .put("magnetFileSelect", true)
                        .put("res", "webResource").put("webDavBrowse", true)
                        .put("vodGroups", true)
                        .put("linkBridge", "prefetch")
                        .put("pan", panStatusJson()).toString()
                    "search" -> {
                        val kw = args.optString("kw")
                        withContext(Dispatchers.Main) { onSearch(kw) }
                        "true"
                    }
                    else -> throw YingzhouException("映舟暂不支持页面能力：$method")
                }
                reply(id, true, result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // 播放类失败原生明示原因：页面 toast 在 WebView 底部，
                // 此前被根底栏挡住，用户只知道播不了、不知道为什么。
                if (method == "panPlay" || method == "play" || method == "vod") {
                    val message = e.message ?: "播放失败"
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                    }
                }
                reply(
                    id, false,
                    JSONObject().put("message", e.message ?: "操作失败").toString(),
                )
            }
        }
    }

    /**
     * fm.preloadArtwork：真预取封面（走 /webResource 同款 headers 语义的
     * 直连 GET，限 2MiB 丢弃 body，暖 DNS/TLS/HTTP 缓存）；此前空转回 true。
     * 失败回 ok=false 不抛，页面本就 catch 后继续。
     */
    private suspend fun preloadArtwork(args: JSONObject): JSONObject {
        val urls = listOf(args.optString("url"), args.optString("wall"))
            .map { it.trim() }.filter { it.startsWith("http://", true) || it.startsWith("https://", true) }
            .distinct().take(2)
        if (urls.isEmpty()) return JSONObject().put("ok", false).put("count", 0)
        var okCount = 0
        for (target in urls) {
            val ok = runCatching {
                val client = SharedHttp.builder()
                    .connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS)
                    .callTimeout(12, TimeUnit.SECONDS).build()
                client.newCall(Request.Builder().url(target)
                    .header("User-Agent", HtmlReqPolicy.DEFAULT_UA).build())
                    .execute().use { resp ->
                        if (!resp.isSuccessful) return@use false
                        val stream = resp.body?.byteStream() ?: return@use false
                        val buf = ByteArray(8192); var total = 0
                        while (total <= 2 * 1024 * 1024) {
                            val n = stream.read(buf); if (n < 0) break; total += n
                        }
                        true
                    }
            }.getOrDefault(false)
            if (ok) okCount++
        }
        return JSONObject().put("ok", okCount > 0).put("count", okCount)
    }

    // ---------- fm.req：重试/超时/UA/Cookie 持久化 ----------

    private suspend fun req(args: JSONObject): String {
        val url = args.getString("url")
        require(url.startsWith("http://") || url.startsWith("https://")) { "只支持 http/https 请求" }
        val opt = args.optJSONObject("opt") ?: JSONObject()
        val method = opt.optString("method", "GET").uppercase()
        val timeout = HtmlReqPolicy.timeoutSeconds(opt.optLong("timeout", 20))
        val pageHeaders = linkedMapOf<String, String>()
        opt.optJSONObject("headers")?.let { h ->
            h.keys().forEach { k -> pageHeaders[k] = h.optString(k) }
        }
        if (pageHeaders.keys.none { it.equals("User-Agent", true) }) {
            pageHeaders["User-Agent"] = HtmlReqPolicy.DEFAULT_UA
        }
        if (pageHeaders.keys.none { it.equals("Accept", true) }) {
            pageHeaders["Accept"] = "*/*"
        }
        if (pageHeaders.keys.none { it.equals("Accept-Language", true) }) {
            pageHeaders["Accept-Language"] = "zh-CN,zh;q=0.9,en;q=0.8"
        }
        // credentials:include 时带上 WebView CookieManager 里该站的 Cookie，
        // 页面没显式给 Cookie 才补（显式给的以页面为准）。
        if (opt.optString("credentials") == "include" &&
            pageHeaders.keys.none { it.equals("Cookie", true) }
        ) {
            runCatching { CookieManager.getInstance().getCookie(url) }
                .getOrNull()?.takeIf { it.isNotBlank() }
                ?.let { pageHeaders["Cookie"] = it }
        }
        val bodyText = when (val raw = opt.opt("body")) {
            is JSONObject, is JSONArray -> raw.toString()
            null -> ""
            else -> raw.toString()
        }
        val maxAttempts = HtmlReqPolicy.maxAttempts(method)
        var attempt = 0
        while (true) {
            attempt++
            try {
                val builder = Request.Builder().url(url)
                pageHeaders.forEach { (k, v) ->
                    if (v.isNotBlank()) runCatching { builder.header(k, v) }
                }
                if (method != "GET" && method != "HEAD") {
                    val type = pageHeaders.entries
                        .firstOrNull { it.key.equals("Content-Type", true) }?.value
                        ?.toMediaTypeOrNull()
                        ?: "application/json; charset=utf-8".toMediaTypeOrNull()
                    builder.method(method, bodyText.toRequestBody(type))
                } else if (method == "HEAD") {
                    builder.head()
                }
                val client = SharedHttp.builder()
                    .connectTimeout(timeout, TimeUnit.SECONDS)
                    .readTimeout(timeout, TimeUnit.SECONDS)
                    .writeTimeout(timeout, TimeUnit.SECONDS)
                    .callTimeout(timeout + 5, TimeUnit.SECONDS)
                    .build()
                // use 块显式回 Boolean（true=重试）：块内成功路径是非局部 return，
                // 若靠 return@use null + ?: continue 推断 R，类型推断脆弱易报推断失败。
                val retry = client.newCall(builder.build()).execute().use { resp ->
                    // Set-Cookie 持久化进 CookieManager，后续 fm.req 与页面 fetch 共用登录态。
                    val setCookies = resp.headers("Set-Cookie")
                    if (setCookies.isNotEmpty()) {
                        runCatching {
                            val cm = CookieManager.getInstance()
                            setCookies.forEach { cm.setCookie(url, it) }
                            cm.flush()
                        }
                    }
                    if (HtmlReqPolicy.shouldRetry(method, attempt, resp.code, null) &&
                        attempt < maxAttempts
                    ) {
                        delay(HtmlReqPolicy.backoffMs(attempt))
                        return@use true
                    }
                    val text = resp.body?.string().orEmpty().take(8 * 1024 * 1024)
                    val bodyValue: Any = if (opt.optString("responseType") == "json") {
                        runCatching { JSONObject(text) as Any }
                            .getOrElse {
                                runCatching { JSONArray(text) as Any }.getOrDefault(text)
                            }
                    } else {
                        text
                    }
                    val headers = JSONObject()
                    resp.headers.forEach { (k, v) -> headers.put(k, v) }
                    if (setCookies.isNotEmpty()) {
                        // 页面 mergeCookie 按 ", " 切分；同时给小写键，读得到才续得上登录。
                        headers.put("set-cookie", setCookies.joinToString(", "))
                    }
                    return JSONObject().put("ok", resp.isSuccessful).put("status", resp.code)
                        .put("url", resp.request.url.toString()).put("headers", headers)
                        .put("body", bodyValue).put("text", text).put("data", bodyValue)
                        .put("error", if (resp.isSuccessful) "" else "HTTP ${resp.code}")
                        .toString()
                }
                if (retry) continue
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                if (HtmlReqPolicy.shouldRetry(method, attempt, null, e) && attempt < maxAttempts) {
                    delay(HtmlReqPolicy.backoffMs(attempt))
                    continue
                }
                // 传输失败也 resolve（ok=false）：页面统一按 r.ok 判错并展示 error。
                return JSONObject().put("ok", false).put("status", 0).put("url", url)
                    .put("headers", JSONObject()).put("body", "").put("text", "")
                    .put("data", "").put("error", HtmlReqPolicy.friendlyError(e, attempt))
                    .toString()
            }
        }
    }

    // ---------- fm.play / fm.playVod ----------

    private fun headersOf(opt: JSONObject?): Map<String, String> = HtmlVodParser.headersOf(opt)

    private suspend fun play(args: JSONObject) {
        val url = args.optString("url")
        require(url.isNotBlank()) { "播放地址为空" }
        val opt = args.optJSONObject("opt")
        val title = args.optString("title").ifBlank { "HTML 播放" }
        // fm.play 磁力直达原生磁力选文件（与推送播放同一引擎），不再报错赶人。
        HtmlMagnetRules.normalize(url, opt?.optString("type").orEmpty())?.let { magnet ->
            withContext(Dispatchers.Main) {
                onMagnet(MagnetRequest(magnet, title, requestSeq.incrementAndGet()))
            }
            return
        }
        val episode = HtmlEpisode(
            name = title, url = url,
            pageUrl = opt?.optString("pageUrl").orEmpty(),
            resolve = opt?.optBoolean("resolve") ?: false,
            format = opt?.optString("format").orEmpty(),
            headers = headersOf(opt),
        )
        HtmlPlayback.play(
            context, title, opt?.optString("pic").orEmpty(), "HTML",
            listOf(episode), session = session(),
        )
    }

    private suspend fun vod(v: JSONObject) {
        val parsed = HtmlVodParser.parse(v)
        val episodes = parsed.episodes
        require(episodes.isNotEmpty()) { "页面没有给出可播放地址" }
        if (episodes.size == 1 && parsed.groups.size == 1) {
            HtmlMagnetRules.normalize(episodes.first().url)?.let { magnet ->
                withContext(Dispatchers.Main) {
                    onMagnet(MagnetRequest(
                        magnet, episodes.first().name.ifBlank { parsed.title },
                        requestSeq.incrementAndGet()))
                }
                return
            }
        }
        HtmlPlayback.play(
            context, parsed.title, parsed.pic, parsed.groupName, episodes,
            parsed.mark, session(), groups = parsed.groups,
        )
    }

    // ---------- fm.pan.*：登录状态/检测/播放 ----------

    /** 各网盘登录状态（只报状态与标签，绝不回显凭据）。 */
    private fun panStatusJson(): JSONObject {
        val store = CloudPanStore(context)
        val states = CloudPanLoginMetaStore(context).states(store)
        val out = JSONObject()
        states.forEach { state ->
            out.put(
                HtmlPanCheckRules.typeOfProvider(state.provider),
                JSONObject()
                    .put("label", state.provider.label)
                    .put("login", store.isConfigured(state.provider))
                    .put("status", state.status.name)
                    .put("statusLabel", state.status.label),
            )
        }
        return out
    }

    private fun loginOf(provider: CloudPanProvider, store: CloudPanStore): Boolean =
        store.isConfigured(provider) || store.isConfigured(CloudPanProvider.ALIST)

    /**
     * 网盘有效性检测：识别供应商 + 轻量探测分享页（确证 404/失效文案才报 bad，
     * 探测不通/页面活着都报 uncertain 并附登录状态，不误删可用资源、不冒充已验证可播）。
     */
    private suspend fun panCheck(items: JSONArray): String {
        val store = CloudPanStore(context)
        val gate = Semaphore(4)
        val results = coroutineScope {
            (0 until minOf(items.length(), 30)).map { i ->
                async(Dispatchers.IO) {
                    val item = items.optJSONObject(i) ?: JSONObject()
                    val url = item.optString("url")
                    val type = item.optString("type")
                    val share = CloudPanLinkParser.parse(
                        if (item.optString("password").isNotBlank()) {
                            "$url 提取码 ${item.optString("password")}"
                        } else {
                            url
                        },
                    )
                    val provider = share?.provider
                        ?: HtmlPanCheckRules.providerOfType(type)
                    val known = provider != CloudPanProvider.UNKNOWN && share != null
                    var status: Int? = null
                    var snippet = ""
                    if (known && url.startsWith("http")) {
                        gate.withPermit {
                            runCatching {
                                val client = SharedHttp.builder()
                                    .connectTimeout(6, TimeUnit.SECONDS)
                                    .readTimeout(8, TimeUnit.SECONDS)
                                    .callTimeout(10, TimeUnit.SECONDS)
                                    .build()
                                val request = Request.Builder().url(url)
                                    .header("User-Agent", HtmlReqPolicy.DEFAULT_UA)
                                    .build()
                                client.newCall(request).execute().use { resp ->
                                    status = resp.code
                                    snippet = resp.body?.byteStream()?.use { input ->
                                        val buf = ByteArray(64 * 1024)
                                        var filled = 0
                                        while (filled < buf.size) {
                                            val n = input.read(buf, filled, buf.size - filled)
                                            if (n < 0) break
                                            filled += n
                                        }
                                        String(buf, 0, filled, Charsets.UTF_8)
                                    }.orEmpty()
                                }
                            }
                        }
                    }
                    val login = loginOf(provider, store)
                    JSONObject()
                        .put("url", url)
                        .put("type", type.ifBlank { HtmlPanCheckRules.typeOfProvider(provider) })
                        .put("state", HtmlPanCheckRules.state(known, status, snippet))
                        .put("provider", provider.label)
                        .put("login", login)
                        .put("needLogin", known && !login)
                        .put(
                            "message", when {
                                !known -> "未识别为已知网盘分享"
                                !login -> "未登录${provider.label}，播放前需先登录/转存"
                                else -> "已登录${provider.label}（分享有效性未联网确证）"
                            },
                        )
                }
            }.awaitAll()
        }
        val arr = JSONArray()
        results.forEach { arr.put(it) }
        return JSONObject().put("results", arr).toString()
    }

    /**
     * 网盘播放：直链直接播；AList/WebDAV 路径经已有凭据取直链；
     * 各家分享链走 CloudPanResolver 诊断——未登录时打开已有网盘登录界面并
     * 把引导抛回页面，不再把分享页地址塞进播放器假装能播。
     */
    private suspend fun panPlay(p: JSONObject): String {
        val url = p.optString("url").trim()
        val declaredType = p.optString("type").ifBlank { p.optString("provider") }
        val declaredProvider = HtmlPanCheckRules.providerOfType(declaredType)
        // 只给 path+type（如 type=webdav 的目录）也成立，不再报链接为空。
        require(url.isNotBlank() || p.optString("path").isNotBlank() ||
            p.optString("selectedPath").isNotBlank()) { "网盘链接为空" }
        val title = p.optString("title").ifBlank { "网盘播放" }
        val password = p.optString("password")
        // 磁力一键直达原生磁力选文件（fm.pan.play type=magnet 或磁力地址），
        // 走与推送播放相同的 TorrentLease 引擎，不再只提示去推送播放。
        HtmlMagnetRules.normalize(url.ifBlank { p.optString("path") }, declaredType)?.let { magnet ->
            withContext(Dispatchers.Main) {
                onMagnet(MagnetRequest(magnet, title, requestSeq.incrementAndGet()))
            }
            return JSONObject().put("ok", true).put("needSelect", true)
                .put("kind", "magnet").toString()
        }
        if (declaredType.equals("magnet", true)) throw YingzhouException(
            "磁力链接无效：没有可识别的 info-hash，请换一条磁力链接")
        when (HtmlRestoreRules.kindOf(url)) {
            HtmlRestoreRules.Kind.DIRECT, HtmlRestoreRules.Kind.DATA_MEDIA -> {
                HtmlPlayback.play(
                    context, title, p.optString("pic"), "网盘",
                    listOf(HtmlEpisode(title, url, headers = headersOf(p))),
                    session = session(),
                )
                return JSONObject().put("ok", true).put("playing", true).toString()
            }
            else -> Unit
        }
        val input = if (password.isNotBlank() && "pwd=" !in url && "提取码" !in url) {
            "$url 提取码 $password"
        } else {
            url
        }
        val store = CloudPanStore(context)
        try {
            val selectedPath = p.optString("path").ifBlank { p.optString("selectedPath") }
            when (val result = CloudPanResolver.resolve(
                input.ifBlank { selectedPath }, store, selectedPath,
                prefer = declaredProvider.takeIf { it != CloudPanProvider.UNKNOWN })) {
                is CloudPanResolver.Result.Playable -> {
                    val payload = result.payload
                    dev.yingzhou.app.push.PushPlayback.play(
                        context,
                        payload.copy(title = payload.title.ifBlank { title }),
                        url, dev.yingzhou.app.push.PushMode.CLOUD,
                    )
                    return JSONObject().put("ok", true).put("playing", true).toString()
                }
                is CloudPanResolver.Result.FileList -> {
                    val requestId = requestSeq.incrementAndGet()
                    withContext(Dispatchers.Main) {
                        onPanFiles(PanFileRequest(
                            input, title, result.files, result.parentPath,
                            shareKey = result.shareKey.ifBlank {
                                CloudPanLinkParser.parse(input)?.cacheKey().orEmpty()
                            },
                            requestId = requestId,
                        ))
                    }
                    return JSONObject().put("ok", true).put("needSelect", true)
                        .put("count", result.files.size)
                        .put("parentPath", result.parentPath).toString()
                }
            }
        } catch (e: CloudPanException) {
            if (e.diagnosis == CloudPanDiagnosis.NEED_CONFIG) {
                val provider = CloudPanLinkParser.parse(input)?.provider
                withContext(Dispatchers.Main) {
                    // 明示 type 优先打开对应配置（如 webdav），不再固定 alist。
                    onPanLogin(when {
                        declaredProvider != CloudPanProvider.UNKNOWN -> declaredType
                        provider != null -> HtmlPanCheckRules.typeOfProvider(provider)
                        else -> "alist"
                    })
                }
            }
            throw e
        }
    }
}

