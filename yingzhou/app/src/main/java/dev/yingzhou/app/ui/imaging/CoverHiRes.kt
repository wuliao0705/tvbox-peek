package dev.yingzhou.app.ui.imaging

import coil.intercept.Interceptor
import coil.request.ErrorResult
import coil.request.ImageResult

/**
 * 封面清晰度：源站常给小图（豆瓣 s_ratio_poster、TMDB w342、Bangumi /s/、
 * imageView2 h/120），全宽 Hero/详情头图拉伸后必糊。已知图床的尺寸段可安全
 * 换大档；未知站不动 URL（签名参数不猜）。换档失败时拦截器回退原图，
 * 不会因为追求高清把能显示的封面弄没。
 */
internal object CoverHiRes {
    private const val CAP = 720

    fun upgrade(raw: String): String {
        val url = raw.trim()
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return raw
        val host = Regex("(?i)^https?://([^/?#]+)").find(url)?.groupValues?.get(1)
            ?.substringAfter('@')?.substringBefore(':')?.lowercase().orEmpty()
        var out = url
        when {
            host.endsWith("doubanio.com") -> {
                out = out.replace(Regex("(?i)(/view/photo/)[sm]_ratio_poster/"), "$1l_ratio_poster/")
                out = out.replace(
                    Regex("(?i)(/view/(?:photo|subject|celebrity|movie_poster_cover)/)[sm](/public/)"),
                    "$1l$2")
            }
            host == "image.tmdb.org" -> {
                // 一次映射：小档 -> w780（海报够清），原 w780 多为横版剧照 -> w1280。
                out = out.replace(Regex("(?i)(/t/p/)(w92|w154|w185|w300|w342|w500|h632|w780)/")) { m ->
                    m.groupValues[1] + if (m.groupValues[2].equals("w780", true)) "w1280/" else "w780/"
                }
            }
            host == "lain.bgm.tv" || host.endsWith(".bgm.tv") -> {
                out = out.replace(Regex("(?i)(/pic/(?:cover|photo)/)[smcg]/"), "$1l/")
            }
        }
        // 七牛 imageView2 / 阿里云 OSS 缩略参数：签名不覆盖处理参数（豆瓣实测），
        // 把宽高放大到至多 720，比例由图床按原参数关系保持。
        if (out.contains("imageView2", true)) {
            out = out.replace(Regex("(?i)(/)([wh])/(\\d+)")) { m ->
                val n = m.groupValues[3].toIntOrNull() ?: return@replace m.value
                if (n >= CAP) m.value else "${m.groupValues[1]}${m.groupValues[2]}/${minOf(CAP, n * 3)}"
            }
        }
        if (out.contains("x-oss-process", true)) {
            out = out.replace(Regex("(?i)([,_])([wh])_(\\d+)")) { m ->
                val n = m.groupValues[3].toIntOrNull() ?: return@replace m.value
                if (n >= CAP) m.value else "${m.groupValues[1]}${m.groupValues[2]}_${minOf(CAP, n * 3)}"
            }
        }
        // 常见缩略后缀：a_thumb.jpg -> a.jpg（原图不存在时拦截器回退）。
        out = out.replace(Regex("(?i)[_-]thumb(\\.(?:jpe?g|png|webp))(?=[?#]|$)"), "$1")
        return out
    }
}

/**
 * 全局封面请求规范化：裸 AsyncImage(String) 也走 CoverUrl 解析
 * （协议相对、&amp;、@headers 后缀、srcset 取最大候选）+ 高清换档，
 * 不再依赖每个调用点自觉用 CoverUrl.request。失败回退原始 data 一次。
 */
internal class CoverHiResInterceptor : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        val data = request.data as? String ?: return chain.proceed(request)
        val parsed = CoverUrl.parse(data)
        if (parsed.url.isBlank() || parsed.url == data && parsed.headers.isEmpty()) {
            return chain.proceed(request)
        }
        val builder = request.newBuilder().data(parsed.url)
        for ((name, value) in parsed.headers) {
            if (request.headers[name] == null) builder.setHeader(name, value)
        }
        val result = chain.proceed(builder.build())
        // 高清档/解析后地址失败时回退原始 data，原来能显示的图不丢。
        return if (result is ErrorResult && parsed.url != data) chain.proceed(request) else result
    }
}
