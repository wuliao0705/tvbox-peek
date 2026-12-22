package dev.yingzhou.app.ui.imaging

import android.content.Context
import coil.request.CachePolicy
import coil.request.ImageRequest
import org.json.JSONObject

/**
 * UI-side cover reference handling. The runtime already absolutizes Legado
 * covers and ships per-cover headers separately, but CMS/TVBox/Python pics
 * reach the UI raw: protocol-relative, `&amp;`-escaped, quoted, srcset, or
 * carrying Legado's `url@headers:{...}` / `url,{"headers":{...}}` suffix.
 * Coil would fail every one of those shapes and leave a grey placeholder.
 */
internal object CoverUrl {
    data class Parsed(val url: String, val headers: Map<String, String>)

    /** 海报预取上限（P0-3 收敛值，单测锁定防回退到 18）。 */
    const val PREFETCH_LIMIT = 6

    @Volatile private var animationsOffCached: Boolean? = null

    // 优化17：正则预编译（同 CoverHiRes）。parse() 在组合/图片线程高频调用。
    private val HOST_REGEX = Regex("(?i)^https?://([^/?#]+)")
    private val OPTIONS_REGEX = Regex(",\\s*\\{")
    private val HEADER_NAME_REGEX = Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")
    private val ORIGIN_REGEX = Regex("^(https?://[^/]+)", RegexOption.IGNORE_CASE)
    private val PROTOCOL_RELATIVE_ORIGIN_REGEX = Regex("^//([^/]+)")
    private val BARE_HOST_REGEX = Regex("(?i)[a-z0-9.-]+\\.[a-z]{2,}(:\\d+)?(/.*)?")

    private fun animationsOff(context: Context): Boolean =
        animationsOffCached ?: runCatching {
            android.provider.Settings.Global.getFloat(
                context.contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false).also { animationsOffCached = it }

    fun parse(raw: String, headersJson: String = "",
        targetWidthPx: Int = CoverHiRes.DEFAULT_TARGET, upgrade: Boolean = true,
        resolveSrcset: Boolean = true): Parsed {
        var value = raw.trim()
            .replace("&amp;", "&").replace("&#38;", "&")
            .replace("&quot;", "\"").replace("\\/", "/")
        while (value.length >= 2 &&
            ((value.startsWith("\"") && value.endsWith("\"")) ||
                (value.startsWith("'") && value.endsWith("'")))) {
            value = value.substring(1, value.length - 1).trim()
        }
        val headers = linkedMapOf<String, String>()
        // External headers are parsed AFTER the URL is normalized below:
        // a relative Referer can only be completed against the final
        // (protocol-completed) cover origin, and cleaning it against a
        // protocol-relative cover dropped it entirely.
        if (value.startsWith("data:") && !value.startsWith("data:image/", true)) value = ""
        if (!value.startsWith("data:")) {
            val at = value.indexOf("@headers:")
            if (at > 0) {
                headers.putAll(headerMap(value.substring(at + "@headers:".length).trim(), value.substring(0, at)))
                value = value.substring(0, at).trim()
            } else {
                val optionsAt = OPTIONS_REGEX.find(value)?.range?.first
                if (optionsAt != null) {
                    val options = runCatching { JSONObject(value.substring(optionsAt + 1).trim()) }.getOrNull()
                    val nested = options?.optJSONObject("headers") ?: options?.optJSONObject("header")
                    if (nested != null) {
                        headers.putAll(headerMap(nested.toString(), value.substring(0, optionsAt)))
                        value = value.substring(0, optionsAt).trim()
                    }
                }
            }
            // srcset 按目标宽度选够清的最小候选（旧逻辑无条件取最大，
            // 320px 小海报也下 2400w 原图）；request() 构建时尺寸未定，
            // 传 resolveSrcset=false 把候选串留给拦截器按布局尺寸选。
            if (resolveSrcset) value = selectSrcset(value, targetWidthPx)
            // Backslashes first: "\\/\\/cdn/a.jpg" is protocol-relative too.
            value = value.replace('\\', '/')
            if (value.startsWith("//")) value = "https:$value"
            if (value.equals("null", true) || value.equals("undefined", true) ||
                value.startsWith("javascript:", true)) value = ""
            // Now that the cover URL is absolute, relative Referers in the
            // external header map can be completed against its origin.
            // Embedded @headers already parsed above win on conflict.
            for ((name, headerValue) in headerMap(headersJson, value)) {
                if (name !in headers) headers[name] = headerValue
            }
            // 已知图床按目标宽度选档（失败由 CoverHiResInterceptor 回退原图）。
            // request() 构建时还不知道布局尺寸，传 upgrade=false 留给拦截器选档。
            if (upgrade) value = CoverHiRes.upgrade(value, targetWidthPx)
        }
        return Parsed(value, headers)
    }

    private val srcsetEntry = Regex("""^(\S+)\s+(\d+(?:\.\d+)?)([wx])$""")

    /** w 描述符选 >= 目标宽的最小候选（都没有则最大）；x 倍率与像素不可比，仍取最大倍率。 */
    internal fun selectSrcset(value: String, targetWidthPx: Int): String {
        val entries = value.split(',').map { part ->
            val match = srcsetEntry.matchEntire(part.trim()) ?: return value
            val weight = match.groupValues[2].toDoubleOrNull()
                ?.takeIf { it.isFinite() && it > 0.0 } ?: return value
            Triple(match.groupValues[1], weight, match.groupValues[3])
        }
        val units = entries.map { it.third }.distinct()
        if (units.size != 1) return value
        val largest = entries.maxByOrNull { it.second } ?: return value
        if (units.single() != "w") return largest.first
        val target = targetWidthPx.coerceAtLeast(1).toDouble()
        return (entries.filter { it.second >= target }.minByOrNull { it.second }
            ?: largest).first
    }

    /**
     * 预取下一屏海报：360×540 档入缓存，滚动到时直接命中。
     * 上限 6 张（2026-12-23 卡顿审计 P0-3：旧 18 张与首屏可见图抢
     * 并发与解码；调用方传多少都以此为顶，不必逐页改调用点）。
     */
    fun prefetch(context: Context, raws: List<String>) {
        val loader = coil.Coil.imageLoader(context)
        raws.asSequence().filter { it.isNotBlank() }.distinct()
            .take(PREFETCH_LIMIT).forEach { raw ->
            loader.enqueue(request(context, raw).newBuilder().size(360, 540).build())
        }
    }

    fun headerMap(json: String, coverUrl: String = ""): Map<String, String> {
        val text = json.trim()
        if (!text.startsWith("{")) return emptyMap()
        val obj = runCatching { JSONObject(text) }.getOrNull() ?: return emptyMap()
        val out = linkedMapOf<String, String>()
        for (key in obj.keys()) {
            var value = obj.optString(key).trim()
            if (!key.matches(HEADER_NAME_REGEX) || value.isEmpty() ||
                value.contains('\r') || value.contains('\n') ||
                key.equals("Host", true) || key.equals("Content-Length", true)) continue
            // Canonical Referer/UA keys (case duplicates race in Coil), and
            // complete a relative/protocol-relative/bare-host Referer
            // against the cover origin; an unusable Referer is dropped so
            // the image interceptor derives one instead of sending junk.
            val canonical = when {
                key.equals("Referer", true) || key.equals("Referrer", true) -> "Referer"
                key.equals("User-Agent", true) -> "User-Agent"
                else -> key
            }
            if (canonical == "Referer") {
                value = cleanReferer(value, coverUrl) ?: continue
            }
            out[canonical] = value
        }
        return out
    }

    /** Absolute http(s) Referer, or null when the value cannot be one. */
    fun cleanReferer(raw: String, coverUrl: String = ""): String? {
        var value = raw.trim().replace("&amp;", "&").replace("\\/", "/")
        while (value.length >= 2 &&
            ((value.startsWith("\"") && value.endsWith("\"")) ||
                (value.startsWith("'") && value.endsWith("'")))) {
            value = value.substring(1, value.length - 1).trim()
        }
        if (value.isEmpty() || value.any { it.isWhitespace() } ||
            value.startsWith("javascript:", true)) return null
        val cover = coverUrl.trim().replace('\\', '/')
        val origin = ORIGIN_REGEX
            .find(cover)?.groupValues?.get(1)
            ?: PROTOCOL_RELATIVE_ORIGIN_REGEX.find(cover)?.groupValues?.get(1)?.let { "https://$it" }
        return when {
            value.startsWith("//") -> "https:$value"
            value.startsWith("http://", true) || value.startsWith("https://", true) -> value
            value.startsWith("/") -> origin?.let { it + value }
            value.matches(BARE_HOST_REGEX) ->
                "https://$value"
            origin != null -> "$origin/$value"
            else -> null
        }
    }

    /**
     * Request for one cover attempt. Attempt 0 uses the parsed headers;
     * attempt 1 (after an error) drops Referer and bypasses cached reads,
     * covering hosts that reject the source Referer and stale failures.
     */
    fun request(context: Context, raw: String, headersJson: String = "", attempt: Int = 0,
        originalSize: Boolean = false,
        // 模糊氛围底专用：只解码小图（160px 足够，放大+blur 后与全尺寸
        // 无可见差别），省解码/内存/GC；同时关 crossfade，模糊层逐帧
        // 动画是滑动掉帧大头。0 = 按布局尺寸（原行为）。
        targetPx: Int = 0,
        // crossfade 默认关（P0-3：列表/网格海报墙逐张淡入是滚动掉帧源）；
        // 单图大图场景（详情头图等）显式传 true，查看器 originalSize 自动开。
        crossfade: Boolean = false,
        onError: (() -> Unit)? = null, onSuccess: (() -> Unit)? = null): ImageRequest {
        // 查看器要原图：直接预升最大档；普通请求留给拦截器按布局尺寸选档
        // （含 srcset 候选，构建时不提前选走最大图）。
        val parsed = if (originalSize) parse(raw, headersJson, targetWidthPx = 4096)
            else parse(raw, headersJson, upgrade = false, resolveSrcset = false)
        val builder = ImageRequest.Builder(context)
            .data(parsed.url)
            // 请求级 crossfade 覆盖全局（全局已关）：只显式要求或查看器
            // 原图时开；系统关动画时一律关。进程内只读一次系统设置。
            .crossfade((crossfade || originalSize) && targetPx <= 0 &&
                !animationsOff(context))
        // 查看器缩放要原图：不按布局尺寸降采样，避免放大后糊。
        if (originalSize) builder.size(coil.size.Size.ORIGINAL)
        if (targetPx > 0) builder.size(targetPx, targetPx)
        for ((name, value) in parsed.headers) {
            if (attempt > 0 && name.equals("Referer", true)) continue
            builder.setHeader(name, value)
        }
        if (attempt > 0) {
            builder.memoryCachePolicy(CachePolicy.WRITE_ONLY)
                .diskCachePolicy(CachePolicy.WRITE_ONLY)
        }
        if (onSuccess != null && onError == null) {
            builder.listener(onSuccess = { _, _ -> onSuccess() })
        }
        if (onError != null) {
            builder.listener(onSuccess = { _, _ -> onSuccess?.invoke() }, onError = { _, result ->
                // Keep the failure class + host in diagnostics: a wall of
                // grey placeholders with no recorded cause is undebuggable.
                val host = HOST_REGEX.find(parsed.url)
                    ?.groupValues?.get(1).orEmpty()
                dev.yingzhou.app.diagnostics.AppLog.record(
                    "封面", "封面加载失败", "WARN",
                    "attempt=$attempt host=$host error=${result.throwable.javaClass.simpleName}")
                onError()
            })
        }
        return builder.build()
    }
}
