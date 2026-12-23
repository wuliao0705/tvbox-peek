package dev.yingzhou.app.ui.settings

/**
 * 大改造55·路F：设置/导入源/插件/主题四处的视觉统一纯规则。
 * 设置主页列表流定稿（单卡八行）不在此改动；这里只定子页共用的
 * 选中动效时长、简介行数与徽标文案，Compose 层引用同一份值，
 * 不再各页自写 tween(180)/maxLines/「✓ 使用中」。
 */
internal object SettingsVisualRules {
    /** 选中态过渡时长：预设卡/内核卡/单选行/倍速舱/徽标共用。 */
    const val SELECTION_ANIM_MS = 180

    /** 主题卡简介固定两行：短简介也占两行，网格卡等高不错位。 */
    const val THEME_DESCRIPTION_LINES = 2

    /** 插件行简介上限两行：长说明进安装确认/详情，不把列表撑高。 */
    const val PLUGIN_DESCRIPTION_LINES = 2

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
}
