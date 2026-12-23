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

/**
 * 直播区块自有导航模型（优化35，纯逻辑可单测）：直播与阅读/听歌一样是
 * 独立区块，点击入口进入新界面，不与主界面混排、不叠主底栏。区块自有
 * 页头（返回键）与底栏四页（频道=区块首页/收藏/最近/源管理）+ 返回
 * 主页，底栏渲染复用主界面 GlassBottomBar 同一 dock（live 模式），
 * 只借样式不借主界面页签；与 34 功能区块插件模式同形（区块可独立
 * 挂载/退出）。顺序即底栏 ordinal。
 */
enum class LiveZoneTab(val label: String, val icon: String) {
    ALL("频道", "live"),
    FAVORITES("收藏", "heart"),
    RECENT("最近", "history"),
    SOURCES("源管理", "source"),
}

/** 区块内返回的去向（搜索 -> 区块首页 -> 分组 -> 退出区块回主界面）。 */
enum class LiveBackAction { CLEAR_QUERY, GO_CHANNELS, CLEAR_GROUP, EXIT_ZONE }

object LiveNavRules {
    /**
     * 返回分层（系统返回键与页头返回键共用同一判定，一次只退一层）：
     * 搜索中先清搜索词；收藏/最近/源管理先回频道页（区块首页）；
     * 频道页停在某分组先回推荐；都清完才退出区块回主界面。
     * 分组只在频道页有意义，故排在回频道页之后（收藏页按返回先回
     * 频道页，分组态保留，再按才清分组，不一次退到底）。
     */
    fun backAction(hasQuery: Boolean, tab: LiveZoneTab,
        hasGroup: Boolean): LiveBackAction = when {
        hasQuery -> LiveBackAction.CLEAR_QUERY
        tab != LiveZoneTab.ALL -> LiveBackAction.GO_CHANNELS
        hasGroup -> LiveBackAction.CLEAR_GROUP
        else -> LiveBackAction.EXIT_ZONE
    }
}

/** 一行频道展示项：同名合并后 lines>1，点开可选线路。 */
data class LiveChannelRow(
    val vod: Vod,
    /** 同名线路总数（合并关时恒 1）。 */
    val lines: Int = 1,
    /** 全部同名线路（合并开时含 vod 本身；关时只有 vod）。 */
    val alternatives: List<Vod> = listOf(vod),
)

/**
 * 频道记忆（夜航回望）：上次/上一个频道各存一份，跨进程持久化见 LivePrefs。
 * vodId 即该频道的播放地址（直播 Vod 的 vodId 就是流地址），切回时可直接播；
 * 频道身份按「源 + 归一化频道名」判定，同频道换线路不算换频道。
 */
data class LiveChannelMemory(
    val siteId: String,
    val vodId: String,
    val name: String,
    val pic: String = "",
    val typeName: String = "",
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

    /** 频道记忆键：源内按归一化频道名认频道（湖南卫视HD 与湖南卫视同键）。 */
    fun channelKey(siteId: String, channelName: String): String =
        "$siteId|${normalizeName(channelName)}"

    fun sameChannel(a: LiveChannelMemory?, b: LiveChannelMemory?): Boolean =
        a != null && b != null &&
            channelKey(a.siteId, a.name) == channelKey(b.siteId, b.name)

    /**
     * 播放后轮转记忆，返回 (上次, 上一个)：
     * - 播新频道：旧上次退为上一个；
     * - 同频道换线路/重播：只更新上次，上一个不动（回望目标不被自己冲掉）；
     * - 切回上一个再播：两者互换，可来回切换（电视回望键语义）。
     */
    fun rotateMemory(
        last: LiveChannelMemory?, previous: LiveChannelMemory?,
        played: LiveChannelMemory,
    ): Pair<LiveChannelMemory, LiveChannelMemory?> = when {
        sameChannel(last, played) -> played to previous
        else -> played to last
    }

    /** 是否有可切回的上一个频道（存在且与上次不是同一频道）。 */
    fun canReturn(last: LiveChannelMemory?, previous: LiveChannelMemory?): Boolean =
        previous != null && !sameChannel(last, previous)

    /**
     * 按频道记上次线路：合并行直点时优先播记住的那条线路；
     * 记住的线路已不在本行（源更新换址）或未记过时，退到用户实际点的
     * 那条（fallback，仍在本行才用），再不行回退代表行，不硬播失效地址。
     * alternatives 顺序不动，选线路弹窗编号稳定。
     */
    fun preferredLine(
        row: LiveChannelRow, rememberedVodId: String, fallbackVodId: String = "",
    ): Vod = row.alternatives.firstOrNull { it.vodId == rememberedVodId }
        ?: row.alternatives.firstOrNull { it.vodId == fallbackVodId }
        ?: row.vod

    // 记忆编解码：字段以单元分隔符拼接，写入前剔除分隔符/换行防串字段；
    // 解码严格校验字段数与必填项，坏数据返回 null 当无记忆，不崩不冒充。
    private const val MEMORY_SEP = "\u001F"

    fun encodeMemory(memory: LiveChannelMemory): String =
        listOf(memory.siteId, memory.vodId, memory.name, memory.pic, memory.typeName)
            .joinToString(MEMORY_SEP) { it.replace(MEMORY_SEP, "").replace("\n", " ") }

    fun decodeMemory(text: String?): LiveChannelMemory? {
        val parts = text?.split(MEMORY_SEP) ?: return null
        if (parts.size != 5) return null
        val (siteId, vodId, name, pic, typeName) = parts
        if (siteId.isBlank() || vodId.isBlank() || name.isBlank()) return null
        return LiveChannelMemory(siteId, vodId, name, pic, typeName)
    }

    /** 上次线路条目：时间戳 + 线路 vodId（时间戳供容量修剪按旧到新淘汰）。 */
    fun encodeLineEntry(atMs: Long, vodId: String): String = "$atMs\t$vodId"

    fun decodeLineEntry(text: String?): Pair<Long, String> {
        val raw = text.orEmpty()
        val tab = raw.indexOf('\t')
        if (tab <= 0) return 0L to raw
        val atMs = raw.substring(0, tab).toLongOrNull() ?: return 0L to raw
        return atMs to raw.substring(tab + 1)
    }

    /** 线路记忆容量修剪：超 cap 时返回最旧的待删键（恰在 cap 内不删）。 */
    fun lineKeysToPrune(entries: Map<String, Long>, cap: Int = 400): List<String> =
        if (entries.size <= cap) emptyList()
        else entries.entries.sortedBy { it.value }
            .take(entries.size - cap).map { it.key }

    /**
     * 清晰度标：只认频道名/备注里明写的画质词（4K/1080p/720p/HD/高清/标清），
     * 没写就不标，绝不按源或经验猜。高清不擅自换算成 720/1080，原样呈现。
     * HD/SD 要求词边界，避免英文频道名里的字母组合误标。
     */
    fun qualityLabel(name: String, remarks: String = ""): String? {
        val text = "$name $remarks"
        return when {
            Regex("(?i)(?<![a-z0-9])(4k|uhd|2160p?)(?![a-z0-9])").containsMatchIn(text) -> "4K"
            Regex("(?i)(?<![a-z0-9])(1080p?|fhd)(?![a-z0-9])").containsMatchIn(text) ||
                "全高清" in text -> "1080p"
            Regex("(?i)(?<![a-z0-9])720p?(?![a-z0-9])").containsMatchIn(text) -> "720p"
            Regex("(?i)(?<![a-z])hd(?![a-z])").containsMatchIn(text) -> "HD"
            "高清" in text -> "高清"
            Regex("(?i)(?<![a-z])sd(?![a-z])").containsMatchIn(text) ||
                "标清" in text -> "标清"
            else -> null
        }
    }

    /** 列表行是否为夜航回望的「上次观看」频道（同源+归一化同名，换线路也算）。 */
    fun isMemoryChannel(memory: LiveChannelMemory?, siteId: String?,
        channelName: String): Boolean =
        memory != null && siteId != null &&
            channelKey(memory.siteId, memory.name) == channelKey(siteId, channelName)

    /** 直播首屏横幅模式：上次观看优先，其次此刻热播（真 EPG），都没有只显源实况。 */
    enum class LiveBannerMode { LAST, HOT, SOURCE }

    fun liveBannerMode(hasLast: Boolean, hasHot: Boolean): LiveBannerMode = when {
        hasLast -> LiveBannerMode.LAST
        hasHot -> LiveBannerMode.HOT
        else -> LiveBannerMode.SOURCE
    }

    /**
     * 频道行计算是否真的依赖当前时刻：只有「只看有节目单」筛选或
     * 「节目单优先」排序在频道页生效时才依赖。30 秒 ticker 据此隔离，
     * 其余情况不重算合并/排序（卡顿审计 ticker 隔离口径）。
     */
    fun rowsNeedNow(sort: LiveSort, onlyProgramme: Boolean,
        hasEpg: Boolean, channelTab: Boolean): Boolean =
        channelTab && hasEpg && (onlyProgramme || sort == LiveSort.EPG)

    /**
     * 节目单时间轴「现在」标记插入位：第一条未结束节目之前；
     * 全部已播完插到末尾，空表为 0。programmes 为 (开始, 结束) 毫秒对，
     * 调用方保证已按开始时刻排序。
     */
    fun timelineMarkerIndex(
        programmes: List<Pair<Long, Long>>, nowMs: Long,
    ): Int {
        val index = programmes.indexOfFirst { it.second > nowMs }
        return if (index >= 0) index else programmes.size
    }

    /** 置顶货架截断：收藏置顶一架最多露 limit 个，超出走收藏页签看全量。 */
    fun <T> shelf(items: List<T>, limit: Int = 12): List<T> =
        if (limit <= 0) emptyList() else items.take(limit)

    /** 频道搜索匹配：名称/分组/tvg-id 任一命中，忽略空格与大小写（搜「cctv 1」能中 CCTV-1）。 */
    fun matchesQuery(name: String, group: String, tvgId: String, query: String): Boolean {
        val q = normalizeName(query)
        if (q.isBlank()) return true
        return normalizeName(name).contains(q) || normalizeName(group).contains(q) ||
            normalizeName(tvgId).contains(q) || name.contains(query.trim(), true)
    }
}
