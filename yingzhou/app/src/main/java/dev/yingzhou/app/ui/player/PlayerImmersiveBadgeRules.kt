package dev.yingzhou.app.ui.player

import dev.yingzhou.app.recommendation.RatingInfo
import java.util.Locale

// 作者：无聊
/**
 * 优化59 路C 横屏全屏沉浸徽章行纯规则，可单测。
 *
 * 预览口径：横屏全屏顶栏标题下压一排小徽章（豆瓣 / TMDB / 4K /
 * 线路），控件仍只有上下渐变压暗带、无面板盒子，徽章是唯一带
 * 描边的玻璃小片。竖屏分屏下半区已有沉浸头部徽章行，竖屏全屏
 * （短剧满屏）不摆，免得压画面——本行只在横屏全屏出现。
 *
 * 真实数据口径与详情/下半区一致：无评分不画分、外部评分受类目
 * 门控（短剧等只显站点分）、画质只认真实分辨率或来源明写 token、
 * 编码只认明写 HEVC/AV1，没数据整枚消失、绝不摆空壳或猜规格。
 */
object PlayerImmersiveBadgeRules {

    enum class Kind { RATING, QUALITY, CODEC, LINE, SPEC, AREA }

    data class Badge(val label: String, val kind: Kind)

    /** 徽章行上限（哥哥口径都显示）：评分+产地+规格逐枚+线路，横屏换行容纳。 */
    const val MAX_BADGES = 14

    /** 线路名徽章长度上限，超长截断不把徽章行撑出屏。 */
    const val LINE_LABEL_MAX_CHARS = 14

    /** 只在横屏全屏沉浸档显示（竖屏下半区头部已有徽章，不重复）。 */
    fun visibleIn(form: PlayerFormRules.PlayerForm): Boolean =
        form == PlayerFormRules.PlayerForm.LANDSCAPE_FULLSCREEN

    private val dolbyVision = Regex("""(?i)dolby\s*vision|杜比视界""")
    private val hdr = Regex("""(?i)(?<![0-9a-z])hdr10\+?(?![0-9a-z])|(?<![0-9a-z])hdr(?![0-9a-z])""")
    private val uhd = Regex("""(?i)(?<![0-9a-z])(4k|2160p|uhd)(?![0-9a-z])""")
    private val fhd = Regex("""(?i)(?<![0-9a-z])(1080p|fhd)(?![0-9a-z])""")
    private val hd = Regex("""(?i)(?<![0-9a-z])(720p|480p)(?![0-9a-z])""")
    private val hevc = Regex("""(?i)(?<![0-9a-z])(hevc|h\.?265)(?![0-9a-z])""")
    private val av1 = Regex("""(?i)(?<![0-9a-z])av1(?![0-9a-z])""")
    private val trailingQuality = Regex(
        """(?i)[\s·・:：\-—_/|]+(4k|2160p|uhd|1080p|fhd|720p|480p|hdr10\+?|hdr|dolby\s*vision|杜比视界)\s*$""")

    /**
     * 徽章组装，展示序固定：豆瓣 → TMDB →（站点/其他评分补位，
     * 评分最多两枚）→ 画质 → 编码 → 当前线路。
     *
     * [qualitySources] 为来源明写规格的文本（备注/类型/片名/线路名/
     * 集名，与下半区头部同一批）；[videoWidth]/[videoHeight] 为真实
     * 出画尺寸，未出画传 0。真实分辨率已知时画质以真实为准——线路
     * 名写 4K 但实际只出 1080 就只摆 1080P，不替源站吹规格；
     * 未出画才退回文本 token。杜比视界/HDR 无从实测，只认明写，
     * 与 4K 同现合并为一枚（预览「4K 杜比视界」）。
     */
    fun build(
        ratings: List<RatingInfo>,
        showExternal: Boolean,
        qualitySources: List<String>,
        videoWidth: Int,
        videoHeight: Int,
        lineName: String,
        area: String = "",
    ): List<Badge> {
        val badges = mutableListOf<Badge>()
        badges += ratingBadges(ratings, showExternal)
        dev.yingzhou.app.ui.detail.BadgeTokenRules.areaLabel(area)
            ?.let { badges += Badge(it, Kind.AREA) }
        val text = qualitySources.joinToString(" ") { it.trim() }
        val quality = qualityLabel(text, videoWidth, videoHeight)
        if (quality != null) badges += Badge(quality, Kind.QUALITY)
        codecLabel(text)?.let { badges += Badge(it, Kind.CODEC) }
        // 音频/字幕/评级/帧率等明写 token 逐枚都显（分辨率/HDR/
        // 编码已由上面两枚承载，不重复）。
        dev.yingzhou.app.ui.detail.BadgeTokenRules.specLabels(qualitySources)
            .filter { label ->
                label !in setOf("4K", "1440P", "1080P", "720P", "480P",
                    "杜比视界", "HDR", "HEVC", "AV1", "AVC", "VP9") ||
                    // 文本编码与画质合并徽章不重时保留 AVC/VP9 等。
                    (label in setOf("AVC", "VP9") &&
                        badges.none { it.label == label })
            }
            .forEach { badges += Badge(it, Kind.SPEC) }
        lineLabel(lineName, hasQuality = quality != null)
            ?.let { badges += Badge(it, Kind.LINE) }
        return badges.distinctBy { it.label }.take(MAX_BADGES)
    }

    /** 评分徽章：有效分 + 类目门 + 同源去重（留人数多的一条），最多两枚。 */
    private fun ratingBadges(
        ratings: List<RatingInfo>, showExternal: Boolean,
    ): List<Badge> {
        val bySource = linkedMapOf<String, RatingInfo>()
        for (rating in ratings) {
            val source = rating.source.trim()
            if (source.isBlank()) continue
            if (rating.score.isNaN() || rating.score <= 0.0 || rating.score > 10.0) continue
            if (!PlayerLowerPaneRules.ratingVisible(source, showExternal)) continue
            val key = source.lowercase(Locale.ROOT)
            val existing = bySource[key]
            if (existing == null || rating.count > existing.count) {
                bySource[key] = rating.copy(source = source)
            }
        }
        fun rank(source: String): Int = when {
            source.contains("豆瓣") -> 0
            source.equals("TMDB", ignoreCase = true) -> 1
            source == "站点" -> 2
            else -> 3
        }
        return bySource.values
            .sortedBy { rank(it.source) }
            .map { Badge(
                "${it.source} ${String.format(Locale.ROOT, "%.1f", it.score)}",
                Kind.RATING) }
    }

    /** 真实分辨率档位：以短边判（横屏即高），低于 720 不摆画质徽章。 */
    private fun realTier(videoWidth: Int, videoHeight: Int): String? {
        if (videoWidth <= 0 || videoHeight <= 0) return null
        val shortSide = minOf(videoWidth, videoHeight)
        val longSide = maxOf(videoWidth, videoHeight)
        return when {
            shortSide >= 2000 || longSide >= 3800 -> "4K"
            shortSide >= 1400 -> "1440P"
            shortSide >= 1000 -> "1080P"
            shortSide >= 700 -> "720P"
            else -> null
        }
    }

    private fun qualityLabel(text: String, videoWidth: Int, videoHeight: Int): String? {
        val dv = dolbyVision.containsMatchIn(text)
        val hdrOn = !dv && hdr.containsMatchIn(text)
        val tier = if (videoWidth > 0 && videoHeight > 0) {
            // 已出画：真实分辨率说了算，文本 4K 不覆盖实际 1080。
            realTier(videoWidth, videoHeight)
        } else when {
            uhd.containsMatchIn(text) -> "4K"
            fhd.containsMatchIn(text) -> "1080P"
            hd.containsMatchIn(text) ->
                hd.find(text)?.groupValues?.getOrNull(1)?.uppercase(Locale.ROOT)
            else -> null
        }
        return when {
            dv && tier == "4K" -> "4K 杜比视界"
            dv && tier != null -> "$tier 杜比视界"
            dv -> "杜比视界"
            hdrOn && tier != null -> "$tier HDR"
            hdrOn -> "HDR"
            else -> tier
        }
    }

    /** 编码只认明写 token，不从分辨率/线路名猜 HEVC。 */
    private fun codecLabel(text: String): String? = when {
        hevc.containsMatchIn(text) -> "HEVC"
        av1.containsMatchIn(text) -> "AV1"
        else -> null
    }

    /**
     * 线路徽章：当前线路名原样（真实字段）；已有画质徽章时剥掉
     * 线路名尾巴重复的规格 token（「线路一·4K」→「线路一」，
     * 预览同口径）；线路名本身只是规格词时整枚消失不重复摆。
     */
    private fun lineLabel(lineName: String, hasQuality: Boolean): String? {
        var label = lineName.trim()
        if (label.isBlank()) return null
        if (hasQuality) {
            label = trailingQuality.replace(label, "").trim()
            if (label.isBlank()) return null
            if (uhd.matches(label) || fhd.matches(label) || hd.matches(label)) return null
        }
        return if (label.length > LINE_LABEL_MAX_CHARS) {
            label.take(LINE_LABEL_MAX_CHARS) + "…"
        } else label
    }
}
