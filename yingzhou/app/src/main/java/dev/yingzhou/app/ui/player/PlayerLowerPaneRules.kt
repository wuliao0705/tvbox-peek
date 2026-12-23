package dev.yingzhou.app.ui.player

/**
 * 播放页下半区重做（优化41）纯规则，可单测。
 *
 * 结构口径（对照知名 App 长处、不照抄）：
 * - 头部一处说清：海报 + 标题 + 元信息 + 评分 + 正在播放 + 简介，
 *   不再横幅大图 / 行动条 / 本集卡三处重复同一集名与简介。
 * - 选集在下半区直接给可点预览窗（数字格 / 长标题行），当前集
 *   恒在窗内；全部选集面板只负责长列表与分段定位。
 * - 无数据不画：评分只显示真实来源分，元信息空段不占位，
 *   不编造进度、评分人数或每集剧照。
 */
object PlayerLowerPaneRules {

    /** 数字集预览窗格数：6 列 × 4 行，一屏扫完且当前集居中。 */
    const val GRID_PREVIEW_SIZE = 24

    /** 长标题集预览行数：行高大于格，5 行不把详情顶太远。 */
    const val ROW_PREVIEW_SIZE = 5

    /** 预览窗大小：长标题走行、数字走格（与选集面板同一判定）。 */
    fun previewSize(useRows: Boolean): Int =
        if (useRows) ROW_PREVIEW_SIZE else GRID_PREVIEW_SIZE

    /**
     * 预览窗区间（闭区间）：以当前集为中心钳制到 [0, total)，
     * 当前集恒在窗内；总数不超过窗大小时整段显示。
     * current 越界（切集瞬间旧索引）先钳制，不崩、不空窗。
     */
    fun previewRange(total: Int, current: Int, window: Int): IntRange {
        if (total <= 0 || window <= 0) return IntRange.EMPTY
        if (total <= window) return 0 until total
        val safeCurrent = current.coerceIn(0, total - 1)
        val start = (safeCurrent - window / 2).coerceIn(0, total - window)
        return start until start + window
    }

    /** 预览是否被截断（决定是否显示「全部选集」入口与窗区间说明）。 */
    fun previewTruncated(total: Int, window: Int): Boolean =
        total > window && window > 0

    /**
     * 元信息行拼装：去空白、去占位词（未知/暂无/null）、去重保序，
     * 空段不占位；全部为空返回空串，UI 据此整行隐藏。
     */
    fun metaLine(parts: List<String>): String {
        val seen = mutableSetOf<String>()
        return parts.map { it.trim() }
            .filter { part ->
                part.isNotBlank() &&
                    !part.equals("null", ignoreCase = true) &&
                    part != "未知" && part != "暂无" &&
                    seen.add(part.lowercase())
            }
            .joinToString(" · ")
    }

    /**
     * 评分可见性：外部补齐被跳过的类目（短剧等）只显示站点自带分，
     * 豆瓣/TMDB 等外部来源分不露面；正常类目真实来源分都可显示。
     * 分数有效性由 detailRatingBadges 先行过滤，这里只管来源门。
     */
    fun ratingVisible(source: String, showExternal: Boolean): Boolean =
        showExternal || source.trim() == "站点"

    /**
     * 「正在播放」行：集名为主，线路名与来源名为辅；
     * 与集名重复的段不重复出现，缺失段不占位。
     */
    fun nowPlayingLabel(episodeName: String, groupName: String, sourceName: String): String {
        val episode = episodeName.trim()
        val rest = metaLine(listOf(groupName, sourceName))
            .takeIf { it.isNotBlank() && it != episode }
        return when {
            episode.isBlank() && rest == null -> "正在播放"
            episode.isBlank() -> "正在播放 · $rest"
            rest == null -> "正在播放 · $episode"
            else -> "正在播放 · $episode · $rest"
        }
    }

    /** 选集区副标题：总数恒显，预览截断时补窗区间，不编造更新状态。 */
    fun episodeSectionSubtitle(total: Int, range: IntRange): String = when {
        total <= 0 -> "暂无剧集"
        range.isEmpty() || (range.first == 0 && range.last == total - 1) ->
            "共 $total 集"
        else -> "共 $total 集 · 显示第 ${range.first + 1}–${range.last + 1} 集"
    }

    /** 推荐卡元信息：备注（更新至/完结等真实字段）优先，类型次之。 */
    fun recommendationMeta(remarks: String, typeName: String): String =
        metaLine(listOf(remarks, typeName))

    /**
     * 推荐列表去重保留下标：分页加载可能回同一 vodId，
     * LazyRow 以 vodId 为 key 时重复 key 会崩；空 id 按位置保留
     * （无 id 无法判重，不误删真实条目）。
     */
    fun dedupeIndices(ids: List<String>): List<Int> {
        val seen = mutableSetOf<String>()
        return ids.indices.filter { index ->
            val id = ids[index].trim()
            id.isBlank() || seen.add(id)
        }
    }
}
