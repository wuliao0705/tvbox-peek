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

    fun parse(raw: String, headersJson: String = ""): Parsed {
        var value = raw.trim()
            .replace("&amp;", "&").replace("&#38;", "&")
            .replace("&quot;", "\"").replace("\\/", "/")
        while (value.length >= 2 &&
            ((value.startsWith("\"") && value.endsWith("\"")) ||
                (value.startsWith("'") && value.endsWith("'")))) {
            value = value.substring(1, value.length - 1).trim()
        }
        val headers = linkedMapOf<String, String>()
        headers.putAll(headerMap(headersJson))
        if (!value.startsWith("data:")) {
            val at = value.indexOf("@headers:")
            if (at > 0) {
                headers.putAll(headerMap(value.substring(at + "@headers:".length).trim()))
                value = value.substring(0, at).trim()
            } else {
                val optionsAt = Regex(",\\s*\\{").find(value)?.range?.first
                if (optionsAt != null) {
                    val options = runCatching { JSONObject(value.substring(optionsAt + 1).trim()) }.getOrNull()
                    val nested = options?.optJSONObject("headers") ?: options?.optJSONObject("header")
                    if (nested != null) {
                        headers.putAll(headerMap(nested.toString()))
                        value = value.substring(0, optionsAt).trim()
                    }
                }
            }
            // srcset first candidate: "a.jpg 400w, b.jpg 800w"
            Regex("^(\\S+)\\s+\\d+(?:\\.\\d+)?[wx](?:\\s*,.*)?$", RegexOption.DOT_MATCHES_ALL)
                .matchEntire(value)?.let { value = it.groupValues[1] }
            if (value.startsWith("//")) value = "https:$value"
            value = value.replace('\\', '/')
        }
        return Parsed(value, headers)
    }

    fun headerMap(json: String): Map<String, String> {
        val text = json.trim()
        if (!text.startsWith("{")) return emptyMap()
        val obj = runCatching { JSONObject(text) }.getOrNull() ?: return emptyMap()
        val out = linkedMapOf<String, String>()
        for (key in obj.keys()) {
            val value = obj.optString(key).trim()
            if (key.matches(Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")) && value.isNotEmpty() &&
                !value.contains('\r') && !value.contains('\n') &&
                !key.equals("Host", true) && !key.equals("Content-Length", true)) {
                out[key] = value
            }
        }
        return out
    }

    /**
     * Request for one cover attempt. Attempt 0 uses the parsed headers;
     * attempt 1 (after an error) drops Referer and bypasses cached reads,
     * covering hosts that reject the source Referer and stale failures.
     */
    fun request(context: Context, raw: String, headersJson: String = "", attempt: Int = 0,
        onError: (() -> Unit)? = null): ImageRequest {
        val parsed = parse(raw, headersJson)
        val builder = ImageRequest.Builder(context)
            .data(parsed.url)
            .crossfade(true)
        for ((name, value) in parsed.headers) {
            if (attempt > 0 && name.equals("Referer", true)) continue
            builder.setHeader(name, value)
        }
        if (attempt > 0) {
            builder.memoryCachePolicy(CachePolicy.WRITE_ONLY)
                .diskCachePolicy(CachePolicy.WRITE_ONLY)
        }
        if (onError != null) {
            builder.listener(onError = { _, _ -> onError() })
        }
        return builder.build()
    }
}
