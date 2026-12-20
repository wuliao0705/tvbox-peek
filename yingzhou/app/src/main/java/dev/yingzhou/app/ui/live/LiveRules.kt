package dev.yingzhou.app.ui.live

import dev.yingzhou.app.data.Vod

// 作者：无聊
// 直播专区纯逻辑：布局/排序/筛选/同名线路合并/搜索范围/计数文案。
// UI 在 LiveScreen.kt，规则可单测；逐按键语义写在各函数注释。

/** 频道布局：网格卡片 / 列表行（偏好持久化）。 */
enum class LiveLayout(val label: String) { GRID("网格"), LIST("列表") }

/** 频道排序：源内原序 / 收藏优先 / 名称 / 有节目单优先。 */
enum class LiveSort(val label: String) {
    SOURCE("默认"), FAVORITES("收藏优先"), NAME("名称"), EPG("节目单优先"),
}

/** 搜索范围：当前源 / 全部直播源 / 节目单节目名。 */
enum class LiveSearchScope(val label: String) {
    CURRENT("当前源"), ALL_SOURCES("全部源"), PROGRAMME("搜节目"),
}

/** 一行频道展示项：同名合并后 lines>1，点开可选线路。 */
data class LiveChannelRow(
    val vod: Vod,
    /** 同名线路总数（合并关时恒 1）。 */
    val lines: Int = 1,
    /** 全部同名线路（合并开时含 vod 本身；关时只有 vod）。 */
    val alternatives: List<Vod> = listOf(vod),
)

object LiveRules {

    /**
     * 同名线路合并：按频道名（去空格/大小写）分组，保留首条为代表，
     * 其余进 alternatives 供「选线路」。关合并时逐条原样返回。
     */
    fun mergeLines(channels: List<Vod>, merge: Boolean): List<LiveChannelRow> {
        if (!merge) return channels.map { LiveChannelRow(it) }
        val groups = linkedMapOf<String, MutableList<Vod>>()
        channels.forEach { vod ->
            groups.getOrPut(normalizeName(vod.vodName)) { mutableListOf() } += vod
        }
        return groups.values.map { list ->
            LiveChannelRow(list.first(), list.size, list.toList())
        }
    }

    fun normalizeName(name: String): String {
        // 全角转半角、去画质后缀与括号标注：湖南卫视HD / 湖南卫视（高清）/ ＣＣＴＶ-１ 同频道合并。
        val half = name.map { ch ->
            when (ch) {
                in '！'..'～' -> (ch.code - 0xFEE0).toChar()
                '　' -> ' '
                else -> ch
            }
        }.joinToString("")
        return half.lowercase()
            .replace(Regex("[（(\\[【][^）)\\]】]*(hd|高清|标清|4k|uhd|fhd)[^）)\\]】]*[）)\\]】]"), "")
            .replace(Regex("(hd|高清|标清|4k|uhd|fhd)$"), "")
            .replace(Regex("[\\s\\-_·.．:：|｜/\\\\]"), "")
    }

    /**
     * 排序（稳定排序，原序不乱）：
     * - FAVORITES：收藏的排前面，组内保持原序；
     * - NAME：按频道名自然序（数字段按数值，CCTV-2 在 CCTV-10 前）；
     * - EPG：有当前节目的排前面；
     * - SOURCE：原样。
     */
    fun sort(
        rows: List<LiveChannelRow>, sort: LiveSort,
        isFavorite: (Vod) -> Boolean, hasProgramme: (Vod) -> Boolean,
    ): List<LiveChannelRow> = when (sort) {
        LiveSort.SOURCE -> rows
        LiveSort.FAVORITES -> rows.sortedByDescending { isFavorite(it.vod) }
        LiveSort.EPG -> rows.sortedByDescending { hasProgramme(it.vod) }
        LiveSort.NAME -> rows.sortedWith { a, b ->
            naturalCompare(a.vod.vodName, b.vod.vodName)
        }
    }

    /** 只看有节目单筛选（EPG 未加载/无声明时调用方应禁用此开关）。 */
    fun onlyWithProgramme(
        rows: List<LiveChannelRow>, enabled: Boolean,
        hasProgramme: (Vod) -> Boolean,
    ): List<LiveChannelRow> =
        if (!enabled) rows else rows.filter { hasProgramme(it.vod) }

    /** 自然序比较：连续数字段按数值比，其余忽略大小写逐字比。 */
    fun naturalCompare(a: String, b: String): Int {
        var i = 0; var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]; val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                var x = i; while (x < a.length && a[x].isDigit()) x++
                var y = j; while (y < b.length && b[y].isDigit()) y++
                val na = a.substring(i, x).trimStart('0')
                val nb = b.substring(j, y).trimStart('0')
                if (na.length != nb.length) return na.length - nb.length
                val byDigits = na.compareTo(nb)
                if (byDigits != 0) return byDigits
                i = x; j = y
            } else {
                val diff = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (diff != 0) return diff
                i++; j++
            }
        }
        return (a.length - i) - (b.length - j)
    }

    /** 分组条文案：有计数显示「央视 23」，无计数只显示名。 */
    fun groupLabel(name: String, count: Int?): String =
        if (count == null || count <= 0) name else "$name $count"

    /** 顶栏计数：搜索时显示命中数与范围，平时显示当前列表数。 */
    fun countLabel(shown: Int, searching: Boolean, scope: LiveSearchScope): String =
        if (searching) "$shown · ${scope.label}" else shown.toString()

    /** 是否接近列表尾部（自动加载更多判定）：最后可见项进入尾部 threshold 内。 */
    fun nearEnd(lastVisibleIndex: Int, total: Int, threshold: Int = 12): Boolean =
        total > 0 && lastVisibleIndex >= total - threshold

    /** 源地址展示：只露 host（+非默认端口），不把完整地址/参数/凭据摊在源管理页。 */
    fun hostLabel(url: String): String {
        val uri = runCatching { java.net.URI(url.trim()) }.getOrNull()
        val host = uri?.host?.takeIf { it.isNotBlank() }
        if (host != null) {
            val port = uri.port
            return if (port > 0) "$host:$port" else host
        }
        // 解析不出 host 时也不能把带 token 的整串摊出来：只留 ?/@ 之前的部分。
        return url.trim().substringBefore('?').substringBefore('#')
            .substringAfterLast('@').take(40).ifBlank { "未知地址" }
    }

    /** 节目单条目状态：决定可点与明示文案（回看口径与 LiveCatchupResolver 一致）。 */
    enum class ProgrammeState {
        /** 已播且在回看窗口内：可点回看。 */
        PAST_CATCHUP,
        /** 已播但频道不支持回看：不可点，明示。 */
        PAST_NO_CATCHUP,
        /** 已播但开始时刻早于回看窗口：不可点，明示已超出天数。 */
        PAST_EXPIRED,
        /** 已播但回看能力未确认（加载中/确认失败/无所属源）：不可点，不冒充不支持。 */
        PAST_UNKNOWN,
        /** 正在播：可点进直播。 */
        LIVE,
        /** 未播出：不可点。 */
        FUTURE,
    }

    /**
     * 节目状态判定。catchupDays：null=未确认，<0=确认失败，0=不支持，>0=有效回看天数。
     * 过期边界与解析器同口径：开始时刻 < now-天数 即超窗（结束在窗内也不算）。
     */
    fun programmeState(startMs: Long, stopMs: Long, nowMs: Long,
        catchupDays: Int?): ProgrammeState = when {
        startMs > nowMs -> ProgrammeState.FUTURE
        stopMs > nowMs -> ProgrammeState.LIVE
        catchupDays == null || catchupDays < 0 -> ProgrammeState.PAST_UNKNOWN
        catchupDays == 0 -> ProgrammeState.PAST_NO_CATCHUP
        startMs < nowMs - catchupDays.toLong() * 86_400_000L -> ProgrammeState.PAST_EXPIRED
        else -> ProgrammeState.PAST_CATCHUP
    }

    /**
     * 节目单可见窗口起点（按结束时刻过滤）：支持回看放宽到回看天数，
     * 不支持/未确认只留近 1 小时已播（明示不可点）+ 正在播与未播。
     */
    fun programmeWindowStartMs(nowMs: Long, catchupDays: Int?): Long =
        if (catchupDays != null && catchupDays > 0)
            nowMs - catchupDays.toLong() * 86_400_000L
        else nowMs - 3_600_000L

    /** 节目单可见窗口终点：未播节目最多排到未来 48 小时，避免整份 EPG 全塞进弹窗。 */
    fun programmeWindowEndMs(nowMs: Long): Long = nowMs + 48L * 3_600_000L

    /** 频道搜索匹配：名称/分组/tvg-id 任一命中，忽略空格与大小写（搜「cctv 1」能中 CCTV-1）。 */
    fun matchesQuery(name: String, group: String, tvgId: String, query: String): Boolean {
        val q = normalizeName(query)
        if (q.isBlank()) return true
        return normalizeName(name).contains(q) || normalizeName(group).contains(q) ||
            normalizeName(tvgId).contains(q) || name.contains(query.trim(), true)
    }
}
