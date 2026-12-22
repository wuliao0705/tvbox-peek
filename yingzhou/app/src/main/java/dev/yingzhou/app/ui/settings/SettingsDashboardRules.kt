package dev.yingzhou.app.ui.settings

/**
 * 设置仪表盘纯逻辑（大升级骨架）：首屏=状态四格+常用四宫格+分组目录。
 * 常用四项在宫格出现后从分组列表剔除（搜索时仍全量命中，不藏功能），
 * 同一入口不在一屏出现两次。
 */
internal object SettingsDashboardRules {
    val QUICK_KEYS = listOf("interfaces", "player", "appearance", "danmaku")

    fun quickEntries(): List<SettingsEntry> =
        QUICK_KEYS.mapNotNull { key -> SettingsCatalog.ENTRIES.firstOrNull { it.key == key } }

    /** 非搜索态分组列表：剔除已上宫格的常用项；分类被剔空则整组不出现。 */
    fun groupEntries(categoryKey: String): List<SettingsEntry> =
        SettingsCatalog.entriesIn(categoryKey).filter { it.key !in QUICK_KEYS }

    /** 日夜直达：深色→浅色，其余（浅色/跟随系统/定时）→深色，一键真切换不进二级页。 */
    fun toggledThemeMode(current: String): String = if (current == "dark") "light" else "dark"

    fun themeModeLabel(current: String): String = when (current) {
        "dark" -> "深色"
        "light" -> "浅色"
        "schedule" -> "定时日夜"
        else -> "跟随系统"
    }
}
