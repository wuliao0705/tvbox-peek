package dev.yingzhou.app.player

import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.PlayerData
import dev.yingzhou.app.data.YingzhouException
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** A separate Python source slot survives browsing, switching sources and extend changes. */
object PlaybackSource {
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO +
        kotlinx.coroutines.CoroutineExceptionHandler { _, _ -> cleanupLog("旧播放源回收任务异常", "ERROR") })
    private val pendingCleanup = java.util.concurrent.atomic.AtomicInteger()
    private fun cleanupLog(title: String, level: String = "INFO", detail: String = "") {
        runCatching { dev.yingzhou.app.diagnostics.AppLog.record("播放", title, level,
            "待回收 ${pendingCleanup.get()} 个" + if (detail.isBlank()) "" else " · $detail") }
    }
    fun newKey(kind: String = "PYTHON"): String =
        if (kind == "JAR") "jar:playback:${UUID.randomUUID()}" else "playback-${UUID.randomUUID()}"

    // 取址短缓存：只缓存无状态站源（CMS/T4/LIVE）的已还原直链，
    // 切集切回/下一集预取命中后跳过整段解析嗅探。py/jar 的地址绑
    // 播放槽位生命周期，缓存会拿到已回收槽位的死链，一律不缓存。
    private data class ResolveEntry(val data: PlayerData, val atMs: Long)
    private val resolveCache = object : LinkedHashMap<String, ResolveEntry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ResolveEntry>?) = size > 32
    }
    private const val RESOLVE_CACHE_TTL_MS = 5 * 60 * 1000L
    private val cacheableKinds = setOf("CMS", "T4", "LIVE")

    /**
     * 优化23：缓存键带配置指纹（extend + 站点 api/headers 的哈希）。
     * 旧键只有 sourceId/kind/flag/token：接口更新或网盘凭据分发变化后
     * 5 分钟内仍命中旧直链/旧头，表现为「更新了接口还是播不了」。
     * extend 可能含凭据，键里只存哈希不存原文。
     */
    internal fun resolveCacheKey(
        sourceId: String, kind: String, flag: String, token: String,
        extend: String = "", siteApi: String = "",
        siteHeaders: Map<String, String> = emptyMap(),
    ): String {
        val fingerprint = dev.yingzhou.app.subscription.SubscriptionParser.hash(
            extend + "|" + siteApi + "|" +
                siteHeaders.toSortedMap().entries.joinToString(",") { "${it.key}=${it.value}" },
        ).take(16)
        return listOf(sourceId, kind, flag, token, fingerprint).joinToString("|")
    }

    private fun cacheKeyOf(
        sourceId: String, kind: String, flag: String, token: String,
        extend: String, site: dev.yingzhou.app.subscription.SubscriptionSite?,
    ): String = resolveCacheKey(
        sourceId, kind, flag, token, extend,
        site?.api.orEmpty(), site?.headers.orEmpty(),
    )

    /** 优化56-路D：内存紧张时清取址短缓存（32 条直链+头），下次切集重解析。 */
    fun clearResolveCache() {
        synchronized(resolveCache) { resolveCache.clear() }
    }

    private fun cachedResolve(
        sourceId: String, kind: String, flag: String, token: String,
        extend: String, site: dev.yingzhou.app.subscription.SubscriptionSite?,
    ): PlayerData? {
        if (kind !in cacheableKinds) return null
        return synchronized(resolveCache) {
            resolveCache[cacheKeyOf(sourceId, kind, flag, token, extend, site)]
                ?.takeIf { System.currentTimeMillis() - it.atMs < RESOLVE_CACHE_TTL_MS }?.data
        }
    }

    private fun storeResolve(
        sourceId: String, kind: String, flag: String, token: String,
        extend: String, site: dev.yingzhou.app.subscription.SubscriptionSite?,
        data: PlayerData,
    ) {
        if (kind !in cacheableKinds || data.parse != 0 || !data.url.startsWith("http")) return
        synchronized(resolveCache) {
            resolveCache[cacheKeyOf(sourceId, kind, flag, token, extend, site)] =
                ResolveEntry(data, System.currentTimeMillis())
        }
    }

    suspend fun resolve(sourceId: String, extend: String, flag: String, token: String, key: String,
        pythonPath: String = sourceId.removePrefix("py:").takeIf { sourceId.startsWith("py:") }.orEmpty(),
        site: dev.yingzhou.app.subscription.SubscriptionSite? = null, kind: String = "CMS", vodId: String = ""): PlayerData {
        if (kind == "LEGADO") {
            // Preserve the original chapter token/session. Audio/video results continue through Exo;
            // novel:// and pics:// retain their existing reader route, irrespective of source name.
            return dev.yingzhou.app.reader.legado.ReadingMediaTypes.validateChapter(
                dev.yingzhou.app.reader.legado.BookRules.chapter(sourceId, vodId, token))
        }
        if (kind == "LOCAL") {
            // 本地书章节 token（local://<id>/<index>）只在本机书库解析，
            // 此前落入 else 抛「尚未配置可播放数据源」，详情能看、正文进不去。
            val text = kotlinx.coroutines.withContext(Dispatchers.IO) {
                dev.yingzhou.app.reader.local.LocalBookStore.chapterText(
                    dev.yingzhou.app.YingzhouApp.instance, token)
            }
            return PlayerData(url = "novel://" + org.json.JSONObject().put("content", text),
                contentType = "text")
        }
        if (kind == "PUSH") return dev.yingzhou.app.push.PushPlayback.resolveToken(sourceId, token)
        // HTML 专区切集同样先还原（页面 resolver/解析页嗅探/请求头/格式），
        // 不再把解析页地址直接交给 ExoPlayer。
        if (kind == "HTML") return dev.yingzhou.app.ui.htmlzone.HtmlPlayback.resolveToken(
            AppGraph.settings.applicationContext, token)
        if (kind == "TG") return dev.yingzhou.app.telegram.TgPlayback.resolveToken(sourceId, token)
        if (pythonPath.isBlank()) {
            cachedResolve(sourceId, kind, flag, token, extend, site)?.let { return it }
            val repo = AppGraph.content
            val data = when (kind) {
                "CMS", "LIVE" -> PlayerData(url = token, header = site?.headers.orEmpty())
                "JAR" -> PlaybackJarSource.player(site ?: throw YingzhouException("订阅站点已不存在"), flag, token, key, vodId)
                "T4" -> dev.yingzhou.app.subscription.HttpSourceRepository(repo.subscriptions)
                    .player(site ?: throw YingzhouException("订阅站点已不存在"), flag, token)
                "JS" -> dev.yingzhou.app.subscription.drpy.DrpySourceRepository()
                    .player(repo.jsScriptPath(site), extend, flag, token)
                "UNSUPPORTED" -> throw YingzhouException("该源类型暂不支持运行")
                else -> throw YingzhouException("尚未配置可播放数据源")
            }
            return finish(data, site, flag).also {
                storeResolve(sourceId, kind, flag, token, extend, site, it)
            }
        }
        val path = pythonPath
        val bridge = AppGraph.pythonBridge
        // 起播优化：多数 py 的 playerContent 自带完整 token 可直连，先直连取链；
        // 只有直连失败/空地址时才补跑 detailContent 重建上下文再重试。
        // 旧版每次串行先跑一遍详情（多一趟网络+解析），是短剧起播慢于 py 直连的主因。
        suspend fun playerCall() = bridge.call("playerContent", mapOf(
            "path" to path, "extend" to extend, "sourceKey" to key, "flag" to flag, "id" to token,
        ))
        val needsDetail = vodId.isNotBlank() && PlaybackPreparationPolicy.requiresDetail(path, token, vodId)
        val result = if (!needsDetail) playerCall() else try {
            val direct = playerCall()
            if (dev.yingzhou.app.subscription.PlayerResultRules.playUrl(direct).isBlank() &&
                !token.startsWith("http")) throw YingzhouException("源返回的播放地址为空")
            direct
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) {
            bridge.call("detailContent", mapOf(
                "path" to path, "extend" to extend, "sourceKey" to key, "ids" to listOf(vodId),
            ))
            playerCall()
        }
        // parse=true/"1"、url 数组、playUrl、headers 复数统一归一（PlayerResultRules）。
        val parse = dev.yingzhou.app.subscription.PlayerResultRules.parseFlag(result)
        val headers = dev.yingzhou.app.subscription.PlayerResultRules.headers(result)
        var url = dev.yingzhou.app.subscription.PlayerResultRules.playUrl(result)
        if (url.isBlank()) url = token.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            ?: throw YingzhouException("源返回的播放地址为空")
        // pipe 头须在中继决策前拆出，否则中继上下文拿不到 Referer/UA。
        val (pipeClean, pipeHeaders) = PlaybackChainRules.splitPipeHeaders(url)
        url = pipeClean
        val mergedHeaders = pipeHeaders + headers
        url = bridge.normalizeProxyUrl(url, key)
        // Keep the existing HLS/headers relay behavior, including localProxy normalization.
        // parse!=0 的网页不能先中继成本机地址，否则 finish 会误判直链跳过解析还原。
        if (parse == 0 && url.startsWith("http") &&
                (PlaybackChainRules.inferFormat(url,
                    dev.yingzhou.app.subscription.PlayerResultRules.format(result)) in setOf("m3u8", "mpd") ||
                mergedHeaders.isNotEmpty()))
            url = bridge.relayUrl(url, mergedHeaders,
                dev.yingzhou.app.subscription.PlayerResultRules.format(result))
        return finish(PlayerData(url = url, parse = parse, header = mergedHeaders,
            format = dev.yingzhou.app.subscription.PlayerResultRules.format(result),
            // subtitle 存在但为空串时 optString 默认值不生效，会丢掉合法 subt 备用字幕。
            subtitle = bridge.normalizeProxyUrl(
                dev.yingzhou.app.subscription.PlayerResultRules.subtitle(result), key),
            danmaku = bridge.normalizeProxyUrl(
                dev.yingzhou.app.subscription.PlayerResultRules.firstString(result, "danmaku", "danmu"), key)), site, flag)
    }

    /**
     * 所有站源（CMS/T4/JAR/PY）出口统一收尾，旧版 parse!=0 直接判死、
     * pipe 头不拆、无 Referer 裸请求，是「很多接口播放不了」的三处根因：
     * 1) pipe 头拆出并合并；2) parse!=0 但已是直链的直接播；
     * 3) parse!=0 / 分享网页走订阅 parses + 嗅探还原；4) 头归一补同源 Referer。
     */
    private suspend fun finish(data: PlayerData,
        site: dev.yingzhou.app.subscription.SubscriptionSite?, flag: String): PlayerData {
        val (cleanUrl, pipeHeaders) = PlaybackChainRules.splitPipeHeaders(data.url)
        var out = data.copy(url = cleanUrl.trim().trim('"', '\''),
            header = pipeHeaders + data.header)
        if (out.url.isBlank()) throw YingzhouException(
            if (site?.needsPanConfig == true)
                "网盘站未返回地址：先在网盘配置登录对应网盘，再回来播放"
            else "源返回的播放地址为空",
            "线路「$flag」playerContent 的 url 为空，可换一条线路或换站源。")
        val needsParse = out.parse != 0 || PlaybackChainRules.looksLikeWebPage(out.url)
        if (needsParse && !PlaybackChainRules.isDirectMediaUrl(out.url)) {
            if (!out.url.startsWith("http://", true) && !out.url.startsWith("https://", true))
                throw YingzhouException("该线路需解析但地址不是网页链接，无法还原",
                    "线路「$flag」parse=${out.parse}，可换一条直链线路。")
            val payload = try {
                dev.yingzhou.app.push.PushResolver(AppGraph.settings.applicationContext)
                    .resolveViaParses(out.url, out.header, flag)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                throw YingzhouException(e.message ?: "解析线还原失败",
                    "线路「$flag」是解析线（parse=${out.parse}）。")
            }
            out = out.copy(url = payload.url, parse = 0,
                header = out.header + payload.headers,
                format = out.format.ifBlank { payload.format },
                subtitle = out.subtitle.ifBlank { payload.subtitle })
        }
        return out.copy(parse = 0,
            header = PlaybackChainRules.normalizeHeaders(out.url, out.header),
            format = PlaybackChainRules.inferFormat(out.url, out.format))
    }

    /** Evict only this playback's slot. Never evict the browsing source or global gateway. */
    fun release(key: String) {
        if (dev.yingzhou.app.push.PushPlayback.release(key)) return
        if (key.isBlank()) return
        val request = dev.yingzhou.app.diagnostics.SessionDiagnostics.playbackId
        pendingCleanup.incrementAndGet()
        cleanupLog("提交旧播放源回收", detail = "播放上下文 #$request")
        cleanupScope.launch {
            val started = System.nanoTime()
            var error: Throwable? = null
            try {
                if (!PlaybackJarSource.release(key)) AppGraph.pythonBridge.call("source.evict", mapOf("sourceKey" to key))
            } catch (e: Throwable) { error = e }
            finally {
                pendingCleanup.decrementAndGet()
                cleanupLog(if (error == null) "旧播放源回收完成" else "旧播放源回收失败", if (error == null) "INFO" else "ERROR",
                    "播放上下文 #$request · ${(System.nanoTime() - started) / 1_000_000} ms" +
                        (error?.javaClass?.simpleName?.let { " · $it" } ?: ""))
            }
        }
    }
}
