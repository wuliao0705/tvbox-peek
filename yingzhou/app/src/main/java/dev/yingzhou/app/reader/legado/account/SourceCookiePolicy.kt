package dev.yingzhou.app.reader.legado.account

import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject

/** RFC cookie attributes survive serialization; bare WebView values never invent Domain or Path=/. */
internal object SourceCookiePolicy {
    fun origin(url: HttpUrl) = "${url.scheme}://${url.host}:${url.port}"
    private fun rows(root: JSONObject): List<JSONObject> {
        val array = root.optJSONArray("cookies") ?: return emptyList()
        return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    }
    private fun copy(c: Cookie, value: String = c.value, hostOnly: Boolean = c.hostOnly): Cookie = Cookie.Builder()
        .name(c.name).value(value).path(c.path).apply {
            if (hostOnly) hostOnlyDomain(c.domain) else domain(c.domain)
            if (c.persistent) expiresAt(c.expiresAt)
            if (c.secure) secure()
            if (c.httpOnly) httpOnly()
        }.build()
    private fun parse(row: JSONObject): Cookie? {
        val url = row.optString("origin").toHttpUrlOrNull() ?: return null
        val cookie = Cookie.parse(url, row.optString("cookie")) ?: return null
        // v1 already stored hostOnly cookies without Domain. New rows make that property explicit too.
        return if (row.has("hostOnly") && row.optBoolean("hostOnly"))
            copy(cookie, hostOnly = true) else cookie
    }
    private fun valid(row: JSONObject, now: Long) = row.optLong("expires", 0) > now
    private fun matches(row: JSONObject, target: HttpUrl): Boolean {
        val restricted = row.optString("scopeOrigin")
        return (restricted.isBlank() || restricted == origin(target)) && parse(row)?.matches(target) == true
    }
    private fun key(c: Cookie) = "${c.name}|${c.domain}|${c.path}"
    private fun row(c: Cookie, url: HttpUrl, restricted: Boolean = false) = JSONObject()
        .put("key", key(c)).put("cookie", c.toString()).put("expires", c.expiresAt)
        .put("hostOnly", c.hostOnly).put("persistent", c.persistent).put("origin", url.toString())
        .apply { if (restricted) put("scopeOrigin", origin(url)) }
    private fun write(root: JSONObject, next: List<JSONObject>) {
        root.put("cookies", JSONArray().apply { next.takeLast(200).forEach { put(it) } })
    }
    fun matching(root: JSONObject, url: HttpUrl): List<JSONObject> = rows(root)
        .filter { valid(it, System.currentTimeMillis()) && matches(it, url) }
        .sortedByDescending { parse(it)?.path?.length ?: 0 }
    fun header(root: JSONObject, url: HttpUrl) = matching(root, url).mapNotNull(::parse)
        .joinToString("; ") { "${it.name}=${it.value}" }
    fun hasCookies(root: JSONObject) = rows(root).any { valid(it, System.currentTimeMillis()) && parse(it) != null }
    fun importCookies(root: JSONObject, target: HttpUrl): List<Pair<String, String>> = rows(root)
        .filter { valid(it, System.currentTimeMillis()) }
        .mapNotNull { saved ->
            val c = parse(saved) ?: return@mapNotNull null
            // The isolated jar belongs to ONE source. Restore each cookie to its saved URL,
            // including an observed SSO host, so redirects can reuse the source's session.
            // Never inject it at the initial page's host or widen hostOnly/Domain/Path.
            val url = saved.optString("origin").toHttpUrlOrNull() ?: return@mapNotNull null
            val restriction = saved.optString("scopeOrigin")
            if (restriction.isNotBlank() && (restriction != origin(url) ||
                    (target.host == url.host && restriction != origin(target)))) return@mapNotNull null
            (url.newBuilder().encodedPath(c.path).query(null).fragment(null).build().toString()) to c.toString()
        }
    fun set(root: JSONObject, target: HttpUrl, value: String, restrictToOrigin: Boolean = false) {
        require(value.length <= 160_000) { "Cookie 超过保存上限" }
        val response = Regex("(?i)(?:^|;)\\s*(?:path|domain|expires|max-age|secure|httponly|samesite)(?:\\s*=|\\s*(?:;|$))").containsMatchIn(value)
        val parts = if (response || '\n' in value || Regex(",\\s*[^\\s=;,]+=").containsMatchIn(value))
            value.split(Regex("[\\r\\n]+|,(?=\\s*[!#$%&'*+.^_`|~0-9A-Za-z-]+=)"))
        else value.split(';')
        val cookies = parts.mapNotNull { Cookie.parse(target, it.trim()) }.take(100)
        val now = System.currentTimeMillis()
        val replaced = cookies.map(::key).toSet()
        val next = rows(root).filter { valid(it, now) && it.optString("key") !in replaced }.toMutableList()
        cookies.filter { it.expiresAt > now }.forEach { next += row(it, target, restricted = restrictToOrigin) }
        write(root, next)
    }
    /** getCookie has no attribute API. Preserve known scopes; new cookies get exact origin/path. */
    fun webViewSnapshot(root: JSONObject, target: HttpUrl, value: String) {
        require(value.length <= 160_000)
        val pairs = value.split(';').mapNotNull { part ->
            val p = part.trim(); val eq = p.indexOf('=')
            if (eq <= 0) null else p.substring(0, eq) to p.substring(eq + 1)
        }.take(100)
        val known = matching(root, target)
        val remaining = rows(root).filterNot { it in known }.filter { valid(it, System.currentTimeMillis()) }.toMutableList()
        val consumed = mutableSetOf<JSONObject>()
        pairs.forEach { (name, cookieValue) ->
            // Prefer the scope whose value was actually observed (e.g. the / probe).
            // A stale deeper row with the same name must not consume and delete that root row.
            val saved = known.firstOrNull { it !in consumed && parse(it)?.let { c -> c.name == name && c.value == cookieValue } == true }
                ?: known.firstOrNull { it !in consumed && parse(it)?.name == name }
            val savedCookie = saved?.let { parse(it) }
            val savedOrigin = saved?.optString("origin")?.toHttpUrlOrNull()
            if (saved != null && savedCookie != null && savedOrigin != null) {
                consumed += saved
                val updated = copy(savedCookie, value = cookieValue)
                remaining += row(updated, savedOrigin, saved.has("scopeOrigin"))
            } else {
                val c = runCatching { Cookie.Builder().name(name).value(cookieValue).hostOnlyDomain(target.host)
                    .path(target.encodedPath).apply { if (target.isHttps) secure() }.build() }.getOrNull()
                if (c != null) remaining += row(c, target, restricted = true)
            }
        }
        write(root, remaining)
    }
    fun remove(root: JSONObject, target: HttpUrl) {
        write(root, rows(root).filterNot { saved ->
            val c = parse(saved)
            c != null && (target.host == c.domain || (!c.hostOnly && target.host.endsWith(".${c.domain}")))
        })
    }
}
