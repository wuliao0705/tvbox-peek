package dev.yingzhou.app.ui.settings

/**
 * 大改造55·路F：设置/导入源/插件/主题四处的视觉统一纯规则。
 * 设置主页列表流定稿（单卡八行）不在此改动；这里只定子页共用的
 * 选中动效时长、简介行数与徽标文案，Compose 层引用同一份值，
 * 不再各页自写 tween(180)/maxLines/「✓ 使用中」。
 */
internal object SettingsVisualRules {
    // ── 2026-12-25 全页紧凑令牌（哥哥判大字大卡/行高过大）──
    // 各设置子页只引这里，不再自写 12/14/16 间距与 36/38/46 图标座。
    // 触摸目标不缩：行总高 = ROW_MIN 70（heightIn 在 padding 外层，
    // 内边距含在 70 内），芯片/分段视觉高降、触控靠行高补。
    /** 页顶留白（页头下第一张卡）。 */
    const val PAGE_TOP_DP = 4 // 页头下内容顶距：旧 10 与页头内边距叠成顶部空隙，收至 4
    /** 分组卡之间。 */
    const val SECTION_GAP_DP = 10
    /** 卡内控件之间。 */
    const val INNER_GAP_DP = 8
    /** 芯片/分段之间。 */
    const val CHIP_GAP_DP = 6
    /** 分组标题区上/下内边距。 */
    const val SECTION_HEAD_TOP_DP = 10
    const val SECTION_HEAD_BOTTOM_DP = 2
    /** 分组卡尾留白。 */
    const val SECTION_TAIL_DP = 4
    /** 列表行上下内边距（含在 ROW_MIN 总高内）。 */
    const val ROW_PAD_V_DP = 6
    /** 行首图标座边长：导航/开关/单选/危险行同一列。 */
    const val ICON_SEAT_DP = 34
    /** 行尾箭头座边长。 */
    const val CHEVRON_SEAT_DP = 32
    /** 分段/倍速舱视觉最小高。 */
    const val SEGMENT_MIN_DP = 36
    /** 分组说明/行副题最多两行，超长省略不撑卡。 */
    const val DESCRIPTION_MAX_LINES = 2
    const val SUBTITLE_MAX_LINES = 2

    /** 选中态过渡时长：预设卡/内核卡/单选行/倍速舱/徽标共用。 */
    const val SELECTION_ANIM_MS = 180

    /** 主题卡简介固定两行：短简介也占两行，网格卡等高不错位。 */
    const val THEME_DESCRIPTION_LINES = 2

    /** 插件行简介上限两行：长说明进安装确认/详情，不把列表撑高。 */
    const val PLUGIN_DESCRIPTION_LINES = 1

    /** 选中徽标文案：选中带对勾，未选中给动作提示（不只靠颜色区分）。 */
    fun selectedBadgeLabel(selected: Boolean, selectedText: String, unselectedText: String): String =
        if (selected) "✓ $selectedText" else unselectedText

    /**
     * 主题卡简介：折叠空白/换行成一行流式文本交给两行省略；
     * 简介为空时回落作者信息，作者也空才报暂无简介，不编造卖点。
     */
    fun themeCardDescription(description: String, author: String): String {
        val cleaned = description.replace(Regex("\\s+"), " ").trim()
        if (cleaned.isNotEmpty()) return cleaned
        val by = author.trim()
        return if (by.isNotEmpty()) "作者 $by · 点按预览整套效果"
        else "暂无简介 · 点按预览整套效果"
    }

    /** 插件行简介同样折叠空白；为空返回空串，调用方不渲染该行。 */
    fun pluginRowDescription(description: String): String =
        description.replace(Regex("\\s+"), " ").trim()

    /** 插件启停徽标：与开关芯片同文案，扫读先知状态。 */
    fun pluginStateLabel(enabled: Boolean): String = if (enabled) "已启用" else "已禁用"

    /**
     * 插件仓库紧凑行一行说明（2026-12-25 哥哥真机判「插件中心十分
     * 难看」）：折叠空白、只取首句/首段，超长截断加省略号。长说明
     * 进点开的详情，不再平铺撑高列表。
     */
    fun compactOneLine(text: String, maxChars: Int = 34): String {
        val cleaned = text.substringBefore("\n")
            .replace(Regex("\\s+"), " ").trim()
        if (cleaned.length <= maxChars) return cleaned
        return cleaned.take(maxChars.coerceAtLeast(1)).trimEnd() + "…"
    }

    /** 已装插件行副题：一行说清类型·版本·状态，详情点开再看。 */
    fun pluginCompactSubtitle(typeLabel: String, version: String, enabled: Boolean): String =
        listOf(typeLabel, version.takeIf { it.isNotBlank() }?.let { "v$it" },
            pluginStateLabel(enabled)).filterNotNull().joinToString(" · ")

    /** 注册表行副题：形态·版本·首句详情，一行截断。 */
    fun registryCompactSubtitle(formLabel: String, version: String, detail: String): String {
        val head = listOf(formLabel,
            version.takeIf { it.isNotBlank() }?.let { "v$it" })
            .filterNotNull().joinToString(" · ")
        val first = compactOneLine(detail.substringBefore("\\n"), 22)
        return if (first.isBlank()) head else "$head · $first"
    }
}
