package dev.yingzhou.app.ui.imaging

import coil.intercept.Interceptor
import coil.request.ErrorResult
import coil.request.ImageResult
import coil.size.Dimension

/**
 * 封面清晰度与流量平衡：源站常给小图（豆瓣 s_ratio_poster、TMDB w342、
 * Bangumi /s/、imageView2 h/120），全宽 Hero/详情头图拉伸后必糊；但此前
 * 无条件换最大档，110dp 的列表海报（约 330px）也下 w780/l 档，
 * 字节与解码量都是数倍，滚动时图床并发与 GC 一起遭殃。
 *
 * 现在按请求的目标宽度选档：够清的最小档。未知站不动 URL（签名参数不猜）。
 * 换档失败时拦截器回退未换档原图，不会因为追求高清把能显示的封面弄没。
 */
internal object CoverHiRes {
    private const val CAP = 720
    // 优化17：正则预编译。每张封面请求都走 upgrade()，此前每次现编
    // 6+ 条正则，海报墙一屏几十张就是几百次编译挤在图片调度线程。
    private val HOST_REGEX = Regex("(?i)^https?://([^/?#]+)")
    private val DOUBAN_RATIO_REGEX = Regex("(?i)(/view/photo/)[sml]_ratio_poster/")
    private val DOUBAN_PATH_REGEX = Regex("(?i)(/view/(?:photo|subject|celebrity|movie_poster_cover)/)[sml](/public/)")
    private val TMDB_REGEX = Regex("(?i)(/t/p/)(w92|w154|w185|w300|w342|w500|h632|w780)/")
    private val BGM_REGEX = Regex("(?i)(/pic/(?:cover|photo)/)[smlcg]/")
    private val IMAGEVIEW2_REGEX = Regex("(?i)(/)([wh])/(\\d+)")
    private val OSS_REGEX = Regex("(?i)([,_])([wh])_(\\d+)")
    private val THUMB_REGEX = Regex("(?i)[_-]thumb(\\.(?:jpe?g|png|webp))(?=[?#]|$)")
    /** 未知目标尺寸时的默认档位宽度（详情/Hero 级），与旧行为一致。 */
    const val DEFAULT_TARGET = 720

    fun upgrade(raw: String, targetWidthPx: Int = DEFAULT_TARGET): String {
        val url = raw.trim()
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return raw
        val target = targetWidthPx.coerceIn(1, 4096)
        val host = HOST_REGEX.find(url)?.groupValues?.get(1)
            ?.substringAfter('@')?.substringBefore(':')?.lowercase().orEmpty()
        var out = url
        when {
            host.endsWith("doubanio.com") -> {
                // s≈270px / m≈540px / l 原图档：列表取 s、卡片取 m、头图取 l。
                val tier = when {
                    target <= 360 -> "s"
                    target <= 560 -> "m"
                    else -> "l"
                }
                out = out.replace(DOUBAN_RATIO_REGEX) { m ->
                    m.groupValues[1] + tier + "_ratio_poster/"
                }
                out = out.replace(
                    DOUBAN_PATH_REGEX) { m ->
                    m.groupValues[1] + tier + m.groupValues[2]
                }
            }
            host == "image.tmdb.org" -> {
                out = out.replace(TMDB_REGEX) { m ->
                    val current = m.groupValues[2].lowercase()
                    val tier = when {
                        // w780 多为横版剧照：大目标升 w1280，小目标降 w500，
                        // 不按海报档位表硬套。
                        current == "w780" && target > 500 -> "w1280"
                        target <= 185 -> "w185"
                        target <= 342 -> "w342"
                        target <= 500 -> "w500"
                        target <= 780 -> "w780"
                        else -> "w1280"
                    }
                    m.groupValues[1] + tier + "/"
                }
            }
            host == "lain.bgm.tv" || host.endsWith(".bgm.tv") -> {
                val tier = when {
                    target <= 180 -> "s"
                    target <= 420 -> "c"
                    else -> "l"
                }
                out = out.replace(BGM_REGEX) { m ->
                    m.groupValues[1] + tier + "/"
                }
            }
        }
        // 七牛 imageView2 / 阿里云 OSS 缩略参数：签名不覆盖处理参数（豆瓣实测），
        // 把宽高调到目标宽度（封顶 720），不再无条件放大三倍到 720。
        val cap = minOf(CAP, target)
        if (out.contains("imageView2", true)) {
            out = out.replace(IMAGEVIEW2_REGEX) { m ->
                val n = m.groupValues[3].toIntOrNull() ?: return@replace m.value
                if (n >= cap) m.value else "${m.groupValues[1]}${m.groupValues[2]}/$cap"
            }
        }
        if (out.contains("x-oss-process", true)) {
            out = out.replace(OSS_REGEX) { m ->
                val n = m.groupValues[3].toIntOrNull() ?: return@replace m.value
                if (n >= cap) m.value else "${m.groupValues[1]}${m.groupValues[2]}_$cap"
            }
        }
        // 常见缩略后缀：a_thumb.jpg -> a.jpg（原图不存在时拦截器回退）。
        // 小目标直接用缩略图本身，不为 60dp 头像下原图。
        if (target > 360) {
            out = out.replace(THUMB_REGEX, "$1")
        }
        return out
    }
}

/**
 * 全局封面请求规范化：裸 AsyncImage(String) 也走 CoverUrl 解析
 * （协议相对、&amp;、@headers 后缀、srcset 按目标宽选候选）+ 按目标尺寸选档，
 * 不再依赖每个调用点自觉用 CoverUrl.request。失败回退未换档的解析地址。
 */
internal class CoverHiResInterceptor : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        val data = request.data as? String ?: return chain.proceed(request)
        // 目标宽度来自布局约束：Coil 进入拦截器时已解析好 chain.size，
        // 不再重复调 sizeResolver（多一次挂起解析+超时分支）。
        // 无界约束（原图查看器等）就按默认大档，行为与旧版一致。
        val target = (chain.size.width as? Dimension.Pixels)?.px
            ?: (chain.size.height as? Dimension.Pixels)?.px
            ?: CoverHiRes.DEFAULT_TARGET
        val parsed = CoverUrl.parse(data, targetWidthPx = target)
        if (parsed.url.isBlank() || parsed.url == data && parsed.headers.isEmpty()) {
            return chain.proceed(request)
        }
        val builder = request.newBuilder().data(parsed.url)
        for ((name, value) in parsed.headers) {
            if (request.headers[name] == null) builder.setHeader(name, value)
        }
        val result = chain.proceed(builder.build())
        if (result !is ErrorResult) return result
        // 换档地址失败时回退未换档的解析地址（仍带 @headers 等规范化结果），
        // 原来能显示的图不丢；与换档地址相同则不再重复请求。
        val plain = CoverUrl.parse(data, targetWidthPx = target, upgrade = false)
        if (plain.url.isBlank() || plain.url == parsed.url) return result
        val fallback = request.newBuilder().data(plain.url)
        for ((name, value) in plain.headers) {
            if (request.headers[name] == null) fallback.setHeader(name, value)
        }
        return chain.proceed(fallback.build())
    }
}
