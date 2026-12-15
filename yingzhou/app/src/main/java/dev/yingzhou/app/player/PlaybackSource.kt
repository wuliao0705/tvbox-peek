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

    suspend fun resolve(sourceId: String, extend: String, flag: String, token: String, key: String,
        pythonPath: String = sourceId.removePrefix("py:").takeIf { sourceId.startsWith("py:") }.orEmpty(),
        site: dev.yingzhou.app.subscription.SubscriptionSite? = null, kind: String = "CMS", vodId: String = ""): PlayerData {
        if (kind == "LEGADO") {
            // Preserve the original chapter token/session. Audio/video results continue through Exo;
            // novel:// and pics:// retain their existing reader route, irrespective of source name.
            return dev.yingzhou.app.reader.legado.ReadingMediaTypes.validateChapter(
                dev.yingzhou.app.reader.legado.BookRules.chapter(sourceId, vodId, token))
        }
        if (kind == "PUSH") return dev.yingzhou.app.push.PushPlayback.resolveToken(sourceId, token)
        if (kind == "TG") return dev.yingzhou.app.telegram.TgPlayback.resolveToken(sourceId, token)
        if (pythonPath.isBlank()) {
            val repo = AppGraph.content
            val data = when (kind) {
                "CMS", "LIVE" -> PlayerData(url = token, header = site?.headers.orEmpty())
                "JAR" -> PlaybackJarSource.player(site ?: throw YingzhouException("订阅站点已不存在"), flag, token, key, vodId)
                "T4" -> dev.yingzhou.app.subscription.HttpSourceRepository(repo.subscriptions)
                    .player(site ?: throw YingzhouException("订阅站点已不存在"), flag, token)
                "UNSUPPORTED" -> throw YingzhouException("该源类型暂不支持运行")
                else -> throw YingzhouException("尚未配置可播放数据源")
            }
            if (data.parse != 0) throw YingzhouException("该线路需要网页解析（parse=${data.parse}）")
            if (data.url.isBlank()) throw YingzhouException("源返回的播放地址为空")
            return data
        }
        val path = pythonPath
        val bridge = AppGraph.pythonBridge
        // Playback owns a separate instance from browsing. Rebuild detail context
        // unless this exact audited revision and complete token prove it unnecessary.
        if (vodId.isNotBlank() && PlaybackPreparationPolicy.requiresDetail(path, token, vodId)) bridge.call("detailContent", mapOf(
            "path" to path, "extend" to extend, "sourceKey" to key, "ids" to listOf(vodId),
        ))
        val result = bridge.call("playerContent", mapOf(
            "path" to path, "extend" to extend, "sourceKey" to key, "flag" to flag, "id" to token,
        ))
        val parse = result.optInt("parse", 0)
        if (parse != 0) throw YingzhouException("该线路需要网页解析（parse=$parse）", "请选择直链线路。")
        val headers = buildMap<String, String> {
            result.optJSONObject("header")?.let { obj -> obj.keys().forEach { put(it, obj.optString(it)) } }
        }
        var url = result.optString("url")
        if (url.isBlank()) url = token.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            ?: throw YingzhouException("源返回的播放地址为空")
        url = bridge.normalizeProxyUrl(url, key)
        // Keep the existing HLS/headers relay behavior, including localProxy normalization.
        if (url.startsWith("http") && (url.substringBefore('?').endsWith(".m3u8", true) || headers.isNotEmpty()))
            url = bridge.relayUrl(url, headers)
        return PlayerData(url = url, parse = parse, header = headers, format = result.optString("format"),
            subtitle = bridge.normalizeProxyUrl(result.optString("subtitle", result.optString("subt")), key),
            danmaku = bridge.normalizeProxyUrl(result.optString("danmaku"), key))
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
