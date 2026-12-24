package dev.yingzhou.app.ui.selection

// 作者：无聊
/**
 * 全部选集新界面纯规则（播放预览施工59 路B，对照
 * 播放界面预览-20261224.html「全部选集」屏）：
 * 列表/宫格双形态、20 集一分组、正倒序、跳转集数、
 * 简介展开收起。全部只算展示位置，原始集索引恒为唯一
 * 播放依据（与 PlayerEpisodePanel 同口径，不重排不重编号）。
 */
enum class AllEpisodesMode { LIST, GRID }

/**
 * 单集真实资料（TMDB 等单集信息映射进来）：只传真数据，
 * 空字段不占位、不编造。无资料时列表行只剩集号/集名，
 * 简介展开钮与「展开全部简介」整段不出现，不拿影片简介
 * 冒充本集简介。stillUrl 只认真单集图，降级走
 * [EpisodeCardRules.resolveArt]（多集共享海报不冒充剧照）。
 */
data class AllEpisodeInfo(
    val title: String = "",
    val overview: String = "",
    val stillUrl: String = "",
    val runtimeLabel: String = "",
    val airDateLabel: String = "",
)

object AllEpisodesRules {
    /** 分组大小：预览定稿 20 集一组（1–20 / 21–40 …）。 */
    const val GROUP_SIZE = 20

    /** 总集数 -> 分组数（0 集为 0 组）。 */
    fun groupCount(total: Int): Int =
        if (total <= 0) 0 else 1 + (total - 1) / GROUP_SIZE

    /** 第 group 组的集序号区间（闭区间），越界钳到最后一组。 */
    fun groupRange(total: Int, group: Int): IntRange {
        if (total <= 0) return IntRange.EMPTY
        val safe = group.coerceIn(0, groupCount(total) - 1)
        val start = safe * GROUP_SIZE
        return start until start + minOf(GROUP_SIZE, total - start)
    }

    /** 集序号所在分组（负数回 0）。 */
    fun groupOf(episode: Int): Int =
        if (episode < 0) 0 else episode / GROUP_SIZE

    /** 分组标签：「1–20集」；末组只有 1 集时「41集」不写假区间。 */
    fun groupLabel(total: Int, group: Int): String {
        val range = groupRange(total, group)
        return when {
            range.isEmpty() -> ""
            range.first == range.last -> "${range.first + 1}集"
            else -> "${range.first + 1}–${range.last + 1}集"
        }
    }

    /** 本组展示顺序（原始索引列表）：倒序只翻展示，不动播放索引。 */
    fun orderedIndices(total: Int, group: Int, descending: Boolean): List<Int> {
        val range = groupRange(total, group)
        if (range.isEmpty()) return emptyList()
        return if (descending) range.reversed().toList() else range.toList()
    }

    /** 集在本组展示序中的位置（滚动定位用）；不在本组返回 -1。 */
    fun positionOf(total: Int, group: Int, descending: Boolean, episode: Int): Int =
        orderedIndices(total, group, descending).indexOf(episode)

    /**
     * 打开时落哪组：正浏览播放线路且当前集有效 -> 当前集所在组，
     * 否则第 1 组（浏览其他线路不把人拽到播放线路的集位）。
     */
    fun initialGroup(
        browsingSelectedGroup: Boolean, selectedEpisode: Int, total: Int,
    ): Int = if (browsingSelectedGroup && selectedEpisode in 0 until total) {
        groupOf(selectedEpisode)
    } else {
        0
    }

    /**
     * 跳转输入解析：认「12」「第12集」「E12」与全角数字，
     * 返回原始集索引；空/无数字/越界（<1 或 >总集数）返回 null，
     * 调用方提示 [jumpError]，不钳制冒充跳到了。
     */
    fun parseJump(input: String, total: Int): Int? {
        if (total <= 0) return null
        val normalized = input.map { ch ->
            if (ch in '０'..'９') '0' + (ch - '０') else ch
        }.joinToString("")
        val digits = Regex("\\d+").find(normalized)?.value ?: return null
        if (digits.length > 6) return null
        val number = digits.toIntOrNull() ?: return null
        return if (number in 1..total) number - 1 else null
    }

    /** 跳转非法提示（带真实范围）。 */
    fun jumpError(total: Int): String =
        if (total > 0) "请输入 1–$total 的集数" else "当前线路暂无选集"

    /**
     * 简介展开判定：[expandAll] 为全局态，[overrides] 是与全局
     * 相反的单集集合（全局收起时=单独展开集，全局展开时=
     * 单独收起集）。切换全局时调用方清空 overrides 回归整齐。
     */
    fun isSynopsisExpanded(
        index: Int, expandAll: Boolean, overrides: Set<Int>,
    ): Boolean = expandAll xor (index in overrides)

    /** 单集展开/收起翻转：只动 overrides，不动全局态。 */
    fun toggleSynopsis(overrides: Set<Int>, index: Int): Set<Int> =
        if (index in overrides) overrides - index else overrides + index

    /** 宫格列数：格最小约 72dp + 8dp 间距，3–6 列（宽屏多列不拉大格）。 */
    fun gridColumns(availableWidthDp: Float): Int {
        if (availableWidthDp <= 0f) return 4
        return ((availableWidthDp + 8f) / 80f).toInt().coerceIn(3, 6)
    }

    /**
     * 页头副标题：片名 · 共N集 · 更新备注 · 线路名，只拼真实
     * 非空段（备注如站点「更新至12集」，无则不编）。
     */
    fun headerSubtitle(
        title: String, total: Int, remarks: String, lineName: String,
    ): String = listOf(
        title.trim(),
        if (total > 0) "共 $total 集" else "",
        remarks.trim(),
        lineName.trim(),
    ).filter { it.isNotEmpty() }.joinToString(" · ")

    /** 列表行标题：单集资料标题优先，其次站源集名；与「第N集」重复则空。 */
    fun rowTitle(infoTitle: String, episodeName: String, index: Int): String {
        val candidate = infoTitle.trim().ifBlank { episodeName.trim() }
        val label = episodeDisplayLabel(candidate, "集")
        return if (label.isNotEmpty() && label.all(Char::isDigit)) "" else candidate
    }
}
