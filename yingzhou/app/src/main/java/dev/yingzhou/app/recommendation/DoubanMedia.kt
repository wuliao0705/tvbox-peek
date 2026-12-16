package dev.yingzhou.app.recommendation

import okhttp3.Interceptor

/**
 * 豆瓣媒体（*.doubanio.com 图片 / 预告 mp4）防盗链请求头。
 *
 * 2026-12-16 实测（img3/img9/vt3.doubanio.com）：
 * - 无 Referer 一律 418（演员头像、剧照、预告封面、短评头像、预告 mp4 全中招）；
 * - 带 Referer 但 UA 是 okhttp 默认串时 img3 仍 403，换浏览器 UA 后 200。
 * Coil 默认请求恰好两者都缺，所以详情页图片全是灰占位。统一在此补齐：
 * 图片走全局 ImageLoader 拦截器，预告片走播放器 DataSource 请求头。
 */
object DoubanMedia {

    const val REFERER = "https://movie.douban.com/"

    /** 浏览器 UA：doubanio 对 okhttp 等非浏览器 UA 返回 403。 */
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/126.0.0.0 Mobile Safari/537.36"

    fun isDoubanMediaHost(host: String): Boolean {
        val normalized = host.lowercase()
        return normalized == "doubanio.com" || normalized.endsWith(".doubanio.com")
    }

    /** 目标 URL 需要补的请求头；非豆瓣媒体返回空表，不污染站点海报请求。 */
    fun headersFor(url: String): Map<String, String> {
        val host = runCatching { java.net.URI(url).host }.getOrNull().orEmpty()
        if (!isDoubanMediaHost(host)) return emptyMap()
        return mapOf("Referer" to REFERER, "User-Agent" to USER_AGENT)
    }

    /** Coil 图片拦截器：仅对 doubanio 主机补 Referer/UA，已有同名头不覆盖。 */
    val imageInterceptor = Interceptor { chain ->
        val request = chain.request()
        if (!isDoubanMediaHost(request.url.host)) {
            chain.proceed(request)
        } else {
            val builder = request.newBuilder()
            if (request.header("Referer") == null) builder.header("Referer", REFERER)
            // Coil/OkHttp 默认 UA 会被 doubanio 403，必须换成浏览器 UA（覆盖而非追加）。
            builder.header("User-Agent", USER_AGENT)
            chain.proceed(builder.build())
        }
    }
}
