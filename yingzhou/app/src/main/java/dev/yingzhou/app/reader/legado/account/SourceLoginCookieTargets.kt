package dev.yingzhou.app.reader.legado.account

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** CookieManager cannot enumerate its jar. Probe only observed HTTP(S) hosts and path ancestors.
 * No query, fragment, userinfo or cookie value is retained in this collection.
 * WebView request callbacks can run off the UI thread.
 */
internal class SourceLoginCookieTargets {
    private val targets = linkedSetOf<String>()
    private val hosts = linkedSetOf<String>()
    @Synchronized fun observe(value: String) {
        val url = value.toHttpUrlOrNull() ?: return
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return
        val origin = SourceCookiePolicy.origin(url)
        if (origin !in hosts && hosts.size >= 24) return
        hosts += origin
        val clean = url.newBuilder().query(null).fragment(null)
        // Broadest verified scope first; /login cookies must never be invented at /.
        val paths = linkedSetOf("/")
        val path = url.encodedPath
        for (index in path.indices) if (index > 0 && path[index] == '/') paths += path.substring(0, index + 1)
        paths += path
        paths.take(12).forEach { if (targets.size < 384) targets += clean.encodedPath(it).build().toString() }
    }
    @Synchronized fun snapshot(): List<String> = targets.toList()
}
