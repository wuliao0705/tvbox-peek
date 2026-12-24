package dev.yingzhou.app.data.identity

/**
 * 统一内容身份（功能总案必做档地基，纯逻辑无 Android 依赖；线路D已接落库/续播，见 IdentityWiring）。
 * 同一部作品在影视源/书源/音源/网盘/短剧里是同一实体，来源只是入口。
 * 身份判定只用可核字段：规范化标题 + 年份 + 类型 + 外部 id（TMDB/豆瓣等），
 * 不编造：字段缺失时降低置信度，宁可不合并也不误合并不同作品。
 */

enum class WorkKind { VIDEO, SHORT_DRAMA, NOVEL, COMIC, MUSIC, AUDIOBOOK, LIVE, UNKNOWN }

/** 一个来源入口：某源里的某条目。 */
data class SourceRef(
    val sourceId: String,
    val itemId: String,
    val kind: WorkKind = WorkKind.UNKNOWN,
)

/** 待归一的作品候选（搜索/详情/历史条目抽出的身份字段）。 */
data class WorkCandidate(
    val title: String,
    val year: Int? = null,
    val kind: WorkKind = WorkKind.UNKNOWN,
    val aliases: List<String> = emptyList(),
    /** 外部权威 id，如 "tmdb:123"、"douban:456"；同值即同作（最强信号）。 */
    val externalIds: Set<String> = emptySet(),
    val ref: SourceRef? = null,
)

/** 归一后的作品实体：一个实体挂多个来源入口。 */
data class WorkEntity(
    val entityId: String,
    val title: String,
    val year: Int?,
    val kind: WorkKind,
    val aliases: Set<String>,
    val externalIds: Set<String>,
    val refs: List<SourceRef>,
)

object TitleNormalizer {
    private val noiseWords = listOf(
        "高清", "蓝光", "超清", "完整版", "未删减", "国语", "粤语", "中字", "字幕版",
        "hd", "4k", "1080p", "720p", "remux", "web-dl", "bluray",
    )
    private val bracket = Regex("[\\[【(（].*?[\\]】)）]")
    private val seasonSuffix = Regex("(第[0-9一二三四五六七八九十]+[季部]|season\\s*\\d+|s\\d{1,2})$")
    private val punct = Regex("[\\s·・:：,，.。!！?？'\"“”‘’\\-—_~～/\\\\|]+")

    /** 规范化标题：小写、全角转半角、去括号注、去画质噪声、去标点空白。季后缀保留给调用方决定。 */
    fun normalize(raw: String, stripSeason: Boolean = false): String {
        var s = raw.trim().lowercase()
        s = s.map { c -> if (c in '！'..'～') (c.code - 0xFEE0).toChar() else if (c == '　') ' ' else c }
            .joinToString("")
        s = bracket.replace(s, "")
        for (w in noiseWords) s = s.replace(w, "")
        s = punct.replace(s, "")
        if (stripSeason) s = seasonSuffix.replace(s, "")
        return s
    }

    /** 从标题/备注抽年份（1900-2099），抽不到返回 null 不编造。 */
    fun extractYear(raw: String): Int? =
        Regex("(19|20)\\d{2}").find(raw)?.value?.toIntOrNull()
}

object ContentIdentityResolver {
    /** 合并阈值：达到才判同作。外部 id 命中直接满分。 */
    const val MERGE_THRESHOLD = 70

    /**
     * 同作打分 0..100：
     * 外部 id 交集=100；标题规范化相等=60，别名命中=55，标题互为前缀且短边≥4=35；
     * 年份同 +20、差 1 年 +8、差 ≥3 年 -40（同名不同年多半翻拍/续作）；
     * 类型同（非 UNKNOWN）+10、类型冲突（视频 vs 小说等）-30——跨媒介同名默认不同实体，
     * 除非外部 id 命中（作品链另行关联，不在此合并）。
     */
    fun sameWorkScore(a: WorkCandidate, b: WorkCandidate): Int {
        if (a.externalIds.isNotEmpty() && b.externalIds.isNotEmpty() &&
            a.externalIds.intersect(b.externalIds).isNotEmpty()
        ) return 100
        val ta = TitleNormalizer.normalize(a.title)
        val tb = TitleNormalizer.normalize(b.title)
        if (ta.isEmpty() || tb.isEmpty()) return 0
        var score = when {
            ta == tb -> 60
            a.aliases.any { TitleNormalizer.normalize(it) == tb } ||
                b.aliases.any { TitleNormalizer.normalize(it) == ta } -> 55
            (ta.startsWith(tb) || tb.startsWith(ta)) && minOf(ta.length, tb.length) >= 4 -> 35
            else -> return 0
        }
        if (a.year != null && b.year != null) {
            val diff = kotlin.math.abs(a.year - b.year)
            score += when {
                diff == 0 -> 20
                diff == 1 -> 8
                diff >= 3 -> -40
                else -> 0
            }
        }
        if (a.kind != WorkKind.UNKNOWN && b.kind != WorkKind.UNKNOWN) {
            score += if (a.kind == b.kind) 10 else -30
        }
        return score.coerceIn(0, 100)
    }

    fun isSameWork(a: WorkCandidate, b: WorkCandidate): Boolean =
        sameWorkScore(a, b) >= MERGE_THRESHOLD

    /** 稳定实体 id：优先外部 id，其次规范化标题+年份+类型。 */
    fun entityIdOf(c: WorkCandidate): String {
        val ext = c.externalIds.minOrNull()
        if (ext != null) return "ext:$ext"
        val t = TitleNormalizer.normalize(c.title)
        return "work:$t|${c.year ?: 0}|${c.kind.name}"
    }

    /**
     * 把一批候选归一成实体列表（贪心：与已有实体代表打分，达阈值并入）。
     * 代表取首个成员；refs 按 sourceId+itemId 去重；别名/外部 id 取并集。
     */
    fun merge(candidates: List<WorkCandidate>): List<WorkEntity> {
        val groups = mutableListOf<MutableList<WorkCandidate>>()
        for (c in candidates) {
            if (TitleNormalizer.normalize(c.title).isEmpty()) continue
            val g = groups.firstOrNull { isSameWork(it.first(), c) }
            if (g != null) g.add(c) else groups.add(mutableListOf(c))
        }
        return groups.map { g ->
            val head = g.first()
            val refs = g.mapNotNull { it.ref }
                .distinctBy { it.sourceId + "\u0000" + it.itemId }
            WorkEntity(
                entityId = entityIdOf(
                    head.copy(externalIds = g.flatMap { it.externalIds }.toSet()),
                ),
                title = head.title,
                year = g.firstNotNullOfOrNull { it.year },
                kind = g.firstOrNull { it.kind != WorkKind.UNKNOWN }?.kind ?: WorkKind.UNKNOWN,
                aliases = g.flatMap { it.aliases }.toSet(),
                externalIds = g.flatMap { it.externalIds }.toSet(),
                refs = refs,
            )
        }
    }
}

/** 集/章身份：季 + 集号 + 是否特别篇。集号抽不出为 null（不编造）。 */
data class EpisodeKey(
    val season: Int = 1,
    val number: Int? = null,
    val special: Boolean = false,
) : Comparable<EpisodeKey> {
    override fun compareTo(other: EpisodeKey): Int {
        if (special != other.special) return if (special) 1 else -1
        if (season != other.season) return season - other.season
        return (number ?: Int.MAX_VALUE) - (other.number ?: Int.MAX_VALUE)
    }
}

data class EpisodeRef(
    val sourceId: String,
    val episodeId: String,
    val title: String,
    val key: EpisodeKey,
)

object EpisodeMapping {
    private val cnDigits = mapOf(
        '零' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4,
        '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9,
    )

    /** 中文数字（0-9999 常用段）转 Int，非法返回 null。 */
    fun chineseNumber(s: String): Int? {
        if (s.isEmpty()) return null
        var result = 0
        var section = 0
        var seen = false
        for (c in s) {
            when {
                cnDigits.containsKey(c) -> { section = cnDigits.getValue(c); seen = true }
                c == '十' -> { result += (if (section == 0) 1 else section) * 10; section = 0; seen = true }
                c == '百' -> { result += (if (section == 0) 1 else section) * 100; section = 0; seen = true }
                c == '千' -> { result += (if (section == 0) 1 else section) * 1000; section = 0; seen = true }
                else -> return null
            }
        }
        if (!seen) return null
        return result + section
    }

    private val seasonRe = Regex("(?:第\\s*([0-9]+|[一二三四五六七八九十两]+)\\s*[季部])|(?:season\\s*(\\d+))|(?:\\bs(\\d{1,2})e\\d{1,3}\\b)", RegexOption.IGNORE_CASE)
    private val epRe = Regex(
        "(?:第\\s*([0-9]+|[一二三四五六七八九十百千两零]+)\\s*[集话回章期])" +
            "|(?:\\bep(?:isode)?\\.?\\s*(\\d{1,4})\\b)" +
            "|(?:\\bs\\d{1,2}e(\\d{1,3})\\b)" +
            "|(?:^|[^0-9])(\\d{1,4})(?:$|[^0-9])",
        RegexOption.IGNORE_CASE,
    )
    private val specialWords = listOf("特别篇", "番外", "ova", "oad", "sp", "花絮", "预告", "彩蛋")

    /** 从集标题解析 EpisodeKey：季/集号/特别篇；抽不到集号 number=null。 */
    fun parse(title: String): EpisodeKey {
        val t = title.trim()
        val lower = t.lowercase()
        val special = specialWords.any { lower.contains(it) }
        var season = 1
        seasonRe.find(t)?.let { m ->
            val raw = m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }
            if (raw != null) season = raw.toIntOrNull() ?: chineseNumber(raw) ?: 1
        }
        var number: Int? = null
        epRe.find(t)?.let { m ->
            val raw = m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }
            if (raw != null) number = raw.toIntOrNull() ?: chineseNumber(raw)
        }
        // 纯年份标题（如 2024）不当集号
        if (number != null && number in 1900..2099 && t.trim() == number.toString()) number = null
        return EpisodeKey(season = season.coerceAtLeast(1), number = number, special = special)
    }

    fun refOf(sourceId: String, episodeId: String, title: String): EpisodeRef =
        EpisodeRef(sourceId, episodeId, title, parse(title))

    /**
     * 在目标源集列表里找与 [from] 同集的一集：
     * 先精确（季+集号+特别标记一致），无则同季集号（忽略特别标记差异需 from 非特别），
     * 再无返回 null——不拿相邻集冒充同集（接续策略由 CrossSourceResume 决定）。
     */
    fun findSameEpisode(from: EpisodeKey, target: List<EpisodeRef>): EpisodeRef? {
        if (from.number == null) return null
        target.firstOrNull { it.key == from }?.let { return it }
        if (!from.special) {
            return target.firstOrNull {
                !it.key.special && it.key.season == from.season && it.key.number == from.number
            }
        }
        return null
    }

    /** 目标源里 from 的下一集（同季集号+1，或本季无则下一季第 1 集）。 */
    fun findNextEpisode(from: EpisodeKey, target: List<EpisodeRef>): EpisodeRef? {
        val n = from.number ?: return null
        target.firstOrNull { !it.key.special && it.key.season == from.season && it.key.number == n + 1 }
            ?.let { return it }
        return target.filter { !it.key.special && it.key.season > from.season && it.key.number != null }
            .minByOrNull { it.key }
    }

    /** 集列表规范排序：特别篇殿后，集号缺失殿后于同季。 */
    fun sorted(episodes: List<EpisodeRef>): List<EpisodeRef> =
        episodes.sortedWith(compareBy({ it.key }, { it.title }))
}
