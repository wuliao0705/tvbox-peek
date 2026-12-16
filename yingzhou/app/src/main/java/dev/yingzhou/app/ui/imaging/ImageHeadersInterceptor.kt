package dev.yingzhou.app.ui.imaging

import java.io.IOException
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response

/**
 * Poster hosts (豆瓣 doubanio 实测：无 Referer 返回 418，带同源/豆瓣 Referer 返回 200；
 * 许多 CMS 图片站同样按 Referer/UA 做防盗链）默认拒绝 OkHttp 的裸请求，
 * 表现为推荐/详情/搜索海报全是灰占位。统一补浏览器 UA 与同源 Referer：
 * 已有显式头不覆盖（书源封面带源站 Referer 时以它为准），签名 URL 不受影响。
 *
 * 防盗链策略两极：有的站要求源站 Referer，有的站拒绝任何外站 Referer。
 * 首试被 401/403/418 拒绝时换一种 Referer 策略重试一次；网络 IO 失败也重试一次。
 */
internal object ImageHeaders {
    const val BROWSER_UA =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"

    /** 需要补的头（不含已有头）。纯函数便于单测。 */
    fun additions(url: HttpUrl, userAgent: String?, referer: String?): Map<String, String> {
        val out = linkedMapOf<String, String>()
        if (userAgent.isNullOrBlank() || userAgent.startsWith("okhttp", ignoreCase = true)) {
            out["User-Agent"] = BROWSER_UA
        }
        // A relative/junk explicit Referer cannot pass anti-hotlink checks;
        // replace it with the derived one instead of sending it verbatim.
        if (referer.isNullOrBlank() ||
            CoverUrl.cleanReferer(referer, url.toString()) == null) {
            out["Referer"] = defaultReferer(url)
        }
        return out
    }

    fun defaultReferer(url: HttpUrl): String = when {
        url.host.endsWith("doubanio.com") || url.host.endsWith("douban.com") ->
            "https://movie.douban.com/"
        url.host == "lain.bgm.tv" || url.host.endsWith(".bgm.tv") -> "https://bgm.tv/"
        else -> "${url.scheme}://${url.host}/"
    }

    /**
     * Referer for the single retry after an anti-hotlink rejection:
     * an explicit foreign Referer falls back to the image origin, an
     * origin/default Referer is dropped entirely. Null = do not retry.
     */
    fun retryReferer(url: HttpUrl, currentReferer: String?, code: Int): String? {
        if (code !in setOf(401, 403, 418, 451)) return null
        val origin = "${url.scheme}://${url.host}/"
        val current = currentReferer?.trim().orEmpty()
        return if (current.isNotEmpty() && current != origin && current != defaultReferer(url)) origin
        else ""
    }
}

class ImageHeadersInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val additions = ImageHeaders.additions(
            original.url, original.header("User-Agent"), original.header("Referer"))
        val request = if (additions.isEmpty()) original else original.newBuilder().apply {
            additions.forEach { (name, value) -> header(name, value) }
        }.build()
        val response = try {
            chain.proceed(request)
        } catch (e: IOException) {
            if (request.method != "GET") throw e
            return chain.proceed(request)
        }
        val retryReferer = ImageHeaders.retryReferer(
            request.url, request.header("Referer"), response.code)
        if (retryReferer == null || request.method != "GET") return response
        response.close()
        val retry: Request = request.newBuilder().apply {
            removeHeader("Referer")
            if (retryReferer.isNotEmpty()) header("Referer", retryReferer)
            header("User-Agent", ImageHeaders.BROWSER_UA)
        }.build()
        return chain.proceed(retry)
    }
}
