package dev.yingzhou.app.player

// 作者：无聊
import android.graphics.Color
import android.util.Xml
import kotlinx.coroutines.*
import kotlin.coroutines.resumeWithException
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.util.concurrent.TimeUnit

data class DanmakuComment(val timeMs: Long, val text: String, val color: Int = Color.WHITE, val mode: Int = 1)

/** Bilibili XML and common JSON timelines. All times are normalized to milliseconds. */
object DanmakuRepository {
    // 弹幕专用 client（31 回归修复）：不挂 SharedHttp 的 DoH/Hosts/Cookie 桥，
    // 本机 danmu-api-android（127.0.0.1/localhost 明文）直连系统解析，
    // 独立调度器不被海报/预载队列饿死，恢复旧版链路。
    private val client = okhttp3.OkHttpClient.Builder()
        .dns(okhttp3.Dns.SYSTEM)
        .dispatcher(okhttp3.Dispatcher().apply { maxRequests = 8; maxRequestsPerHost = 4 })
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true).build()
    private const val LIMIT = 4 * 1024 * 1024
    suspend fun load(
        url: String,
        headers: Map<String, String>,
        budgetMs: Long = DanmakuStabilityRules.SOURCE_BUDGET_MS,
    ): List<DanmakuComment> =
        // 整链预算：慢源弹幕超时即放弃（返回空），绝不拖住/挡住播放。
        // 自动加载传 AUTO_BUDGET_MS（18s/轮，失败另有三轮重试）；
        // 手动重载用默认全预算。父协程取消仍抛 CancellationException，
        // 不会被超时吞掉——换集/页面销毁/新搜索靠它作废旧重试链。
        withTimeoutOrNull(budgetMs) {
            parse(fetchText(url, headers))
        } ?: emptyList()

    /**
     * 弹幕 API 自动匹配：按片名+集名向用户配置的 danmu_api 服务要候选，
     * 取匹配分最高的一条拉弹幕。无服务/无候选/拉取为空都返回空表，不抛错挡播放。
     */
    data class ProbeResult(val ok: Boolean, val message: String, val latencyMs: Long = 0)

    /** 直连探活（不走插件沙箱的拒内网通道，本机 127.0.0.1 必须能探）。
     *  直链协议（xml/json 单集文件）直接拉取解析计数，不拿搜索接口探。 */
    suspend fun probe(base: String): ProbeResult {
        val input = DanmuApi.normalizeServiceInput(base)
        if (input.isNotBlank() && DanmuApi.detectProtocol(input) != DanmuApi.Protocol.DANMU_API) {
            val start = System.currentTimeMillis()
            return try {
                val body = withTimeoutOrNull(8_000) { fetchText(input, emptyMap()) }
                    ?: return ProbeResult(false, "连接超时：直链弹幕文件没拉到，检查地址")
                val count = runCatching { parse(body).size }.getOrDefault(0)
                if (count > 0) ProbeResult(true,
                    "直链弹幕识别成功 · ${count} 条 · ${System.currentTimeMillis() - start}ms（单集文件，不按片名匹配）",
                    System.currentTimeMillis() - start)
                else ProbeResult(false, "连上了但没解析出弹幕，检查直链是否为 xml/json 弹幕文件")
            } catch (e: Exception) {
                ProbeResult(false, "直链拉取失败：${e.message.orEmpty().ifBlank { e.javaClass.simpleName }}")
            }
        }
        val url = DanmuApi.searchAnimeUrl(base, "test")
        if (url.isBlank()) return ProbeResult(false, "地址不合法")
        val local = DanmuApi.normalizeBase(base).let {
            it.contains("127.0.0.1") || it.contains("localhost")
        }
        val start = System.currentTimeMillis()
        return try {
            // 探活走搜索接口会触发服务端现查上游，公网实例冷启动常超
            // 旧版 8 秒预算被误报超时；放宽到 20 秒（探活是用户手动
            // 动作，等得起），超时文案按本机/公网分开，不再拿本机
            // 端口话术误导公网地址。
            val body = withTimeoutOrNull(20_000) { fetchText(url, emptyMap()) }
                ?: return ProbeResult(false, if (local)
                    "连接超时：本机服务没启动或端口不对（默认 9321），先打开 danmu-api-android 点启动"
                else "连接超时：公网弹幕实例 20 秒无响应，可能已失效/被拦截/网络不通，可换本机服务")
            val count = DanmuApi.parseSearchAnime(body).size
            val looksJson = body.trimStart().startsWith("{")
            if (looksJson) ProbeResult(true, "连接成功 · ${System.currentTimeMillis()-start}ms · 搜索接口正常", System.currentTimeMillis()-start)
            else ProbeResult(false, "连上了但返回不是弹幕接口数据，检查地址/TOKEN")
        } catch (e: Exception) {
            val msg = e.message.orEmpty()
            ProbeResult(false, when {
                "HTTP 401" in msg -> "服务拒绝（401）：TOKEN 不对，地址后加 /你的TOKEN"
                "HTTP 403" in msg -> "服务拒绝（403）：TOKEN 不对，或站点拦截了请求（防爬/地区限制）"
                "HTTP 404" in msg -> "接口不存在（404）：地址多了或少了 TOKEN 路径"
                e is java.net.ConnectException && local -> "连接被拒绝：danmu-api-android 服务没启动，先打开它点启动"
                e is java.net.ConnectException -> "连接被拒绝：公网实例未监听或已失效，换一条或用本机服务"
                e is java.net.UnknownHostException -> "域名解析失败：实例域名可能已失效，换一条或用本机服务"
                e is java.net.SocketTimeoutException -> "连接超时：实例响应太慢，稍后再探或换本机服务"
                else -> DanmuApi.describeFailure(e, base)
            })
        }
    }

    /** 服务匹配结果：失败原因必须透传，旧链路全吞成空表，
     *  状态误报「未匹配到」，用户分不清服务没启动与真没弹幕。 */
    data class ServiceResult(
        val comments: List<DanmakuComment>,
        val failure: String? = null,
        val candidateCount: Int = 0,
    )

    suspend fun loadFromService(
        base: String,
        title: String,
        episode: String,
        budgetMs: Long = DanmakuStabilityRules.SERVICE_BUDGET_MS,
    ): List<DanmakuComment> = loadFromServiceResult(base, title, episode, budgetMs).comments

    suspend fun loadFromServiceResult(
        base: String,
        title: String,
        episode: String,
        budgetMs: Long = DanmakuStabilityRules.SERVICE_BUDGET_MS,
    ): ServiceResult {
        // 直链协议：用户填的是单集弹幕文件/接口，原样拉取，不做片名匹配
        // （换集仍是这份弹幕，探活文案已明示；解析 xml/json 自动识别）。
        val input = DanmuApi.normalizeServiceInput(base)
        if (input.isNotBlank() && DanmuApi.detectProtocol(input) != DanmuApi.Protocol.DANMU_API) {
            return try {
                val comments = load(input, emptyMap(), budgetMs)
                if (comments.isNotEmpty()) ServiceResult(comments)
                else ServiceResult(comments, "直链弹幕为空或解析不出弹幕，检查直链地址")
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { ServiceResult(emptyList(), DanmuApi.describeFailure(e, base)) }
        }
        if (DanmuApi.normalizeBase(base).isBlank() || title.isBlank())
            return ServiceResult(emptyList(), "弹幕服务地址不合法，请在设置里检查")
        // 候选查询 + 最多 3 条候选拉取共享一个总预算：旧逻辑每条各自
        // connect10s+read15s 串行，最坏 ~100 秒状态卡在「加载中」。
        // 自动加载传 AUTO_BUDGET_MS（18s/轮 + 3/8/20s 三轮重试，后轮
        // 命中上游缓存）；手动重载用默认 45s 全预算。
        // 失败不弹窗挡播放，但原因进功能面板状态+诊断日志，不再静默。
        return withTimeoutOrNull(budgetMs) {
            var lastError: String? = null
            var candidateCount = 0
            var candidateEmpty = false
            // 标题变体逐个查：短剧带季后缀时弹幕库索引写法不一，
            // 原题查不到再查「剧名 第N季」与剧名本体。
            for (variant in DanmakuMatcher.titleVariants(title)) {
                ensureActive()
                val candidates = try {
                    DanmuApi.parseCandidates(
                        fetchText(DanmuApi.fongmiUrl(base, variant, episode), emptyMap()),
                        title, episode)
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    lastError = DanmuApi.describeFailure(e, base)
                    // 连不上/被拒换标题变体也不会好，直接停查走失败透传。
                    if (e is java.net.ConnectException ||
                        e.message.orEmpty().let { "HTTP 401" in it || "HTTP 403" in it }) break
                    continue
                }
                if (candidates.isEmpty()) continue
                candidateCount = candidates.size
                for (candidate in candidates.take(3)) {
                    ensureActive()
                    val url = PlaybackChainRules.resolveCandidateUrl(base, candidate.url)
                    if (url.isBlank()) continue
                    val comments = try {
                        load(url, emptyMap(), budgetMs)
                    } catch (e: CancellationException) {
                        // 旧 runCatching 会吞取消：切集/超时后仍继续试下一条候选，
                        // 迟到结果可能串到新一集。取消必须原样上抛。
                        throw e
                    } catch (e: Exception) {
                        lastError = DanmuApi.describeFailure(e, base)
                        emptyList()
                    }
                    if (comments.isNotEmpty())
                        return@withTimeoutOrNull ServiceResult(comments, candidateCount = candidateCount)
                    candidateEmpty = true
                }
                break // 已按此标题写法匹配到候选，不再换变体重复查
            }
            // fongmi 无候选时走 dandan 链兜底：search -> bangumi -> comment。
            // 不用 runCatching：它会吞 CancellationException，换集/新搜索
            // 作废旧重试链时在途请求还会继续跑、迟到结果串台。
            if (candidateCount == 0 && lastError == null) try {
                for (variant in DanmakuMatcher.titleVariants(title)) {
                    ensureActive()
                    val animes = DanmuApi.parseSearchAnime(
                        fetchText(DanmuApi.searchAnimeUrl(base, variant), emptyMap()))
                    if (animes.isEmpty()) continue
                    for ((animeId, _) in animes.take(3)) {
                        val eps = DanmuApi.parseBangumiEpisodes(
                            fetchText(DanmuApi.bangumiUrl(base, animeId), emptyMap()))
                        // 只在正片组匹配：预告/花絮等非正片分集先剔除再按集号/
                        // 正片组序号挑集，防同集号预告顶替、组首预告令序号错位。
                        val ep = DanmakuMatcher.pickEpisode(eps, episode)
                        if (ep != null) {
                            candidateCount++
                            val comments = load(DanmuApi.commentUrl(base, ep.first), emptyMap(), budgetMs)
                            if (comments.isNotEmpty())
                                return@withTimeoutOrNull ServiceResult(comments, candidateCount = candidateCount)
                            candidateEmpty = true
                        }
                    }
                    break
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = DanmuApi.describeFailure(e, base)
            }
            ServiceResult(emptyList(), when {
                candidateEmpty -> "匹配到弹幕候选但本集无弹幕数据（或解析为空），可换集/稍后重载"
                lastError != null -> lastError
                else -> "弹幕服务未匹配到本集弹幕（片名/集数对不上或弹幕库暂无）"
            }, candidateCount)
        } ?: ServiceResult(emptyList(),
            "弹幕服务响应超时（${budgetMs / 1000} 秒）：本机服务首次匹配较慢，可点「重新加载弹幕」再试")
    }

    private suspend fun fetchText(url: String, headers: Map<String, String>): String = withContext(Dispatchers.IO) {
        require(url.startsWith("http://") || url.startsWith("https://")) { "弹幕地址应为 HTTP(S)" }
        val request = Request.Builder().url(url)
        // 公网弹幕实例多在 CDN/WAF 后，OkHttp 默认 UA（okhttp/x）
        // 易被拦截或拖慢到超时（真机探活公网实例超时、浏览器却正常
        // 的实证）；默认带浏览器 UA+Accept，来源自带头可覆盖。
        request.header("User-Agent", ExoKernel.USER_AGENT)
        request.header("Accept", "application/json, text/xml, */*")
        headers.forEach { (name, value) ->
            if (DanmakuStabilityRules.headerAllowed(name, value)) request.header(name, value)
        }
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
            // 脏时间（NaN 转出的 0、负数、天文数字）丢弃，不污染时间线。
            val validMs = DanmakuStabilityRules.validTimeMsValue(ms) ?: return
            if (content.isNotBlank() && comments.size < 20_000)
                comments.add(DanmakuComment(validMs, content.take(300), color or 0xff000000.toInt(), mode))
        }
        if (raw.startsWith("<")) {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(StringReader(raw))
            // 尾部损坏只丢尾部：已解析的弹幕保留，不整表失败。
            try {
                while (parser.eventType != XmlPullParser.END_DOCUMENT && comments.size < 20_000) {
                    if (parser.eventType == XmlPullParser.START_TAG && parser.name == "d") {
                        val p = parser.getAttributeValue(null, "p").orEmpty().split(',')
                        val ms = DanmakuStabilityRules.validTimeMs(
                            p.getOrNull(0)?.toDoubleOrNull() ?: -1.0) ?: -1L
                        val mode = p.getOrNull(1)?.toIntOrNull() ?: 1
                        val color = p.getOrNull(3)?.toIntOrNull() ?: 0xffffff
                        val value = parser.nextText()
                        add(ms, value, color, mode)
                    }
                    parser.next()
                }
            } catch (e: Exception) {
                // 保留已解析部分（见上）。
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
                        val ms = DanmakuStabilityRules.validTimeMs(value.optDouble(0, -1.0)) ?: -1L
                        add(ms, value.optString(4), value.optInt(2, 0xffffff), value.optInt(1, 1))
                    }
                    is JSONObject -> {
                        val content = value.optString("content", value.optString("text", value.optString("m")))
                        val progress = if (value.has("progress")) value.optLong("progress", -1)
                            else DanmakuStabilityRules.validTimeMs(
                                value.optDouble("time", value.optDouble("t", -1.0))) ?: -1L
                        val p = value.optString("p").split(',')
                        val time = if (progress >= 0) progress
                            else DanmakuStabilityRules.validTimeMs(
                                p.firstOrNull()?.toDoubleOrNull() ?: -1.0) ?: -1L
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
