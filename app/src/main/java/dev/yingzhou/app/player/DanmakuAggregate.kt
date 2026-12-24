package dev.yingzhou.app.player

// 作者：无聊

/**
 * 弹幕聚合纯逻辑：标题清洗、季集解析、候选匹配打分、密度抽稀、时间偏移。
 * 协议层见 DanmuApi（fongmi/dandan），加载层复用 DanmakuRepository。
 */
object DanmakuMatcher {

    private val NOISE_RE = Regex(
        """(?i)\b(2160p|1080p|720p|480p|4k|8k|web-?dl|web-?rip|blu-?ray|hdr|dv|x265|x264|h\.?265|h\.?264|60fps|aac|flac|dts)\b""",
    )
    private val YEAR_RE = Regex("""[(\[（【]\s*(19|20)\d{2}\s*[)\]）】]|\b(19|20)\d{2}\b""")

    /** 标题归一化：去画质噪声、年份、标点，统一小写空格。 */
    fun cleanTitle(raw: String): String = raw
        .replace(NOISE_RE, " ")
        .replace(YEAR_RE, " ")
        .replace(Regex("""[_\-·:：|｜/\\]+"""), " ")
        .replace(Regex("""[^\p{L}\p{N} ]"""), " ")
        .replace(Regex("""\s+"""), " ")
        .trim().lowercase()

    /** 从集名解析集号：S01E05 / 第12集 / 第十二话 / EP05 / E5 / [05] / 末尾数字。 */
    fun episodeNumber(raw: String): Int? {
        val s = raw.trim()
        Regex("""(?i)S\d{1,2}\s*E(\d{1,4})""").find(s)
            ?.let { return it.groupValues[1].toInt() }
        Regex("""第\s*([零一二三四五六七八九十百两\d]+)\s*[集期话章回]""").find(s)?.let {
            return chineseOrInt(it.groupValues[1])
        }
        Regex("""(?i)\bEP?\.?\s*(\d{1,4})\b""").find(s)
            ?.let { return it.groupValues[1].toInt() }
        Regex("""Episode\s*(\d{1,4})""", RegexOption.IGNORE_CASE).find(s)
            ?.let { return it.groupValues[1].toInt() }
        Regex("""[\[【(（](\d{1,4})[\]】)）]""").find(s)
            ?.let { return it.groupValues[1].toInt() }
        Regex("""(?:^|[\s_\-])(\d{1,4})(?:\s|$)""").find(s)
            ?.let { return it.groupValues[1].toInt() }
        return null
    }

    /**
     * 匹配查询的标题变体（保序去重）：清洗后原题优先，再去掉季后缀。
     * 短剧源标题常带「第十六季」，弹幕库可能只索引剧名本体或
     * 「剧名 第16季」，只查一种写法会整集未匹配（如万妖图录传
     * 第十六季）。变体只用于查询，候选打分仍按原题+集号防挂错季。
     */
    fun titleVariants(raw: String): List<String> {
        val cleaned = cleanTitle(raw).ifBlank { raw.trim() }
        val season = seasonNumber(cleaned)
        val noSeason = cleaned
            .replace(Regex("""第\s*[零一二三四五六七八九十百两\d]+\s*季"""), " ")
            .replace(Regex("""(?i)\bS\d{1,2}\b"""), " ")
            .replace(Regex("""\s+"""), " ").trim()
        val variants = mutableListOf(cleaned)
        if (season != null && noSeason.isNotBlank()) {
            variants += "$noSeason 第${season}季"
            variants += noSeason
        }
        return variants.filter { it.isNotBlank() }.distinct()
    }

    /** 季号：S02 / 第2季 / 第二季；无则 null。 */
    fun seasonNumber(raw: String): Int? {
        Regex("""(?i)S(\d{1,2})\s*E\d""").find(raw)
            ?.let { return it.groupValues[1].toInt() }
        Regex("""第\s*([零一二三四五六七八九十两\d]+)\s*季""").find(raw)?.let {
            return chineseOrInt(it.groupValues[1])
        }
        return null
    }

    /**
     * 非正片分集标记（GoodBoy 思路）：预告/抢先看/花絮/幕后/前情提要等
     * 常与正片同集号（如「第5集预告」），只按集号匹配会把预告弹幕挂到
     * 正片上。正片匹配时整组排除；用户本人在看这类分集时不排除同类。
     */
    private val NON_MAIN_MARKERS = listOf(
        "预告", "抢先看", "抢先版", "花絮", "幕后", "前情提要", "片花",
        "先导片", "先导预告", "特辑", "访谈", "彩蛋", "番外", "特别篇",
        "特别版", "制作花絮", "拍摄花絮", "删减片段", "未播片段",
        "trailer", "teaser", "preview", "recap", "behind the scenes",
        "making of", "bonus",
    )

    /** 集名/候选名是否为非正片分集（预告、花絮等）。 */
    fun isNonMainEpisode(name: String): Boolean {
        val s = name.lowercase()
        return NON_MAIN_MARKERS.any { it in s }
    }

    /**
     * 在分集组里为 [wantEpisode] 挑一集（dandan bangumi 链）。
     * 只在正片组匹配：先剔除非正片分集（用户看的本身是非正片时不剔），
     * 再按集号命中，其次按正片组内序号兜底（预告排在组首时旧逻辑
     * 按全组序号会错位一集）。正片组为空返回 null，宁缺毋挂预告弹幕。
     */
    fun pickEpisode(
        episodes: List<Pair<Long, String>>,
        wantEpisode: String,
    ): Pair<Long, String>? {
        val pool = if (isNonMainEpisode(wantEpisode)) episodes
            else episodes.filterNot { isNonMainEpisode(it.second) }
        if (pool.isEmpty()) return null
        val wantNo = episodeNumber(wantEpisode)
        if (wantNo != null) {
            pool.firstOrNull { episodeNumber(it.second) == wantNo }?.let { return it }
            pool.getOrNull(wantNo - 1)?.let { return it }
        }
        return pool.firstOrNull()
    }

    /**
     * 候选打分（越高越好，<=0 不推荐自动挂）。
     * 集号命中权重最高，其次标题包含与相似度，季号不一致扣分。
     * 正片要集时非正片候选直接判负到底，永不自动挂。
     */
    fun score(
        wantTitle: String,
        wantEpisode: String,
        candidateName: String,
    ): Int {
        val want = cleanTitle(wantTitle)
        val cand = cleanTitle(candidateName)
        if (want.isBlank() || cand.isBlank()) return 0
        // 「第5集预告」集号与正片相同，不先排除会被集号权重顶到最前。
        if (!isNonMainEpisode(wantEpisode) && isNonMainEpisode(candidateName)) {
            return Int.MIN_VALUE / 2
        }
        var score = 0
        if (cand == want) score += 5000
        else if (cand.contains(want) || want.contains(cand)) score += 3000
        else score += (similarity(want, cand) * 2000).toInt()
        val wantEp = episodeNumber(wantEpisode)
        val candEp = episodeNumber(candidateName)
        if (wantEp != null && candEp != null) {
            score += if (wantEp == candEp) 7000 else -7000
        }
        val wantSeason = seasonNumber(wantTitle + " " + wantEpisode)
        val candSeason = seasonNumber(candidateName)
        if (wantSeason != null && candSeason != null && wantSeason != candSeason) {
            score -= 3000
        }
        return score
    }

    /** 0..1 字符二元组相似度。 */
    fun similarity(a: String, b: String): Double {
        if (a == b) return 1.0
        if (a.length < 2 || b.length < 2) return 0.0
        fun grams(s: String) = (0 until s.length - 1).map { s.substring(it, it + 2) }.toSet()
        val ga = grams(a); val gb = grams(b)
        val inter = ga.intersect(gb).size
        return 2.0 * inter / (ga.size + gb.size)
    }

    internal fun chineseOrInt(s: String): Int? {
        s.toIntOrNull()?.let { return it }
        val digits = mapOf(
            '零' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4,
            '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9,
        )
        var result = 0; var section = 0; var last = 0
        for (c in s) {
            when {
                c in digits -> last = digits.getValue(c)
                c == '十' -> { section += (if (last == 0) 1 else last) * 10; last = 0 }
                c == '百' -> { section += (if (last == 0) 1 else last) * 100; last = 0 }
                else -> return null
            }
        }
        result = section + last
        return result.takeIf { it > 0 }
    }
}

/** 弹幕偏好规则：开关、密度(0..1)、速度倍率、透明度、字号缩放、时间偏移秒。 */
data class DanmakuPrefs(
    val enabled: Boolean = true,
    val density: Float = 1f,
    val speed: Float = 1f,
    val opacity: Float = 1f,
    val fontScale: Float = 1f,
    val offsetSec: Int = 0,
    /** 关键词/正则/模式过滤规则（DanmakuFilterRules）。 */
    val filter: DanmakuFilterRules.Rules = DanmakuFilterRules.Rules(),
    /** 自定义 API 模板（含 {title}/{episode} 占位），空=用弹幕链接。 */
    val customApiTemplate: String = "",
) {
    fun normalized(): DanmakuPrefs {
        fun finite(value: Float, fallback: Float) = if (value.isFinite()) value else fallback
        return copy(
            density = finite(density, 1f).coerceIn(0.1f, 1f),
            speed = finite(speed, 1f).coerceIn(0.5f, 2f),
            opacity = finite(opacity, 1f).coerceIn(0.1f, 1f),
            fontScale = finite(fontScale, 1f).coerceIn(0.7f, 1.6f),
            offsetSec = offsetSec.coerceIn(-120, 120),
        )
    }

    /**
     * 按密度均匀抽稀并应用时间偏移。
     * 起点 2 秒宽容：偏移后落在 [-2s, 0) 的钳到 0 不丢（片头对齐误差）；
     * 更早的丢弃。若偏移把整表滤空（偏移过大/整集弹幕都在片头），
     * 退回未偏移的完整结果，防「明明解析到了却整屏无弹幕」被误判
     * 加载失败反复重搜。用户屏蔽规则滤空则尊重规则，不在此退回——
     * 调用方以过滤前结果判定加载成败，同样不会误判重搜。
     */
    fun apply(comments: List<DanmakuComment>): List<DanmakuComment> {
        val p = normalized()
        if (!p.enabled) return emptyList()
        val filtered = DanmakuFilterRules.apply(comments, p.filter)
        val shifted = filtered.mapNotNull { c ->
            val t = c.timeMs + p.offsetSec * 1000L
            when {
                t >= 0 -> if (p.offsetSec == 0) c else c.copy(timeMs = t)
                t >= -DanmakuStabilityRules.START_TOLERANCE_MS -> c.copy(timeMs = 0L)
                else -> null
            }
        }.ifEmpty { filtered }
        if (p.density >= 1f) return shifted
        val step = 1f / p.density
        val out = ArrayList<DanmakuComment>((shifted.size * p.density).toInt() + 1)
        var next = 0f
        shifted.forEachIndexed { i, c ->
            if (i >= next) { out += c; next += step }
        }
        return out
    }
}
