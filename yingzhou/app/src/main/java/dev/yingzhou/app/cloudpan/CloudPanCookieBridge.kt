package dev.yingzhou.app.cloudpan

import android.content.Context
import okhttp3.Interceptor
import okhttp3.Response

/**
 * 网盘登录态统一桥接：App 内已登录的各网盘 Cookie，按请求域名自动注入
 * SharedHttp 请求（接口 jar/py 经宿主 multiReq、网盘线取址都走这里），
 * 接口里不必再在配置中心重复登录。请求自带 Cookie 时不覆盖（源级优先）；
 * 只注入对应网盘官方域名，凭据不外泄到第三方主机。
 */
object CloudPanCookieBridge : Interceptor {

    @Volatile private var appContext: Context? = null
    @Volatile private var cache: Pair<Long, Map<String, String>> = 0L to emptyMap()

    fun init(context: Context) { appContext = context.applicationContext }

    /** 域名 -> 应注入的 Cookie（纯逻辑可单测）。 */
    fun cookieForHost(host: String, values: Map<String, String>): String? {
        val h = host.lowercase()
        for (provider in CloudPanProvider.entries) {
            if (provider.hosts.none { h == it || h.endsWith(".$it") }) continue
            val key = provider.credentialKeys.firstOrNull { it.endsWith("_cookie") } ?: continue
            return values[key]?.takeIf { it.isNotBlank() }
        }
        return null
    }

    private fun values(): Map<String, String> {
        val ctx = appContext ?: return emptyMap()
        val now = System.currentTimeMillis()
        val (at, cached) = cache
        if (now - at < 30_000) return cached
        val fresh = runCatching { CloudPanStore(ctx).allValues() }.getOrDefault(emptyMap())
        cache = now to fresh
        return fresh
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.header("Cookie") != null) return chain.proceed(request)
        val cookie = cookieForHost(request.url.host, values())
            ?: return chain.proceed(request)
        return chain.proceed(request.newBuilder().header("Cookie", cookie).build())
    }
}
