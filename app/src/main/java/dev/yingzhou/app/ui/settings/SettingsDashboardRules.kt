package dev.yingzhou.app.ui.settings

/**
 * 设置首屏纯逻辑：标题副题报版本+当前接口，搜索框下先「插件
 * 仓库」功能区（重置路A，装插件才有阅读/音乐/直播/导入源/插件
 * 中心区块），再单卡主行（接口管理/播放器/外观/弹幕/TMDB/备份/
 * 关于），行内副题或右值报真实状态；其余入口（快捷导入/缓存/
 * 无痕/日志）按分组目录摊在单卡下方，搜索时全量命中。插件仓库
 * 只在功能区出现一次，不与主卡/分组重复。
 */
internal object SettingsDashboardRules {
    /** 单卡主行顺序（插件仓库已独立成功能区，不进主卡）。 */
    val MAIN_KEYS = listOf(
        "interfaces", "player", "appearance", "danmaku",
        "tmdb", "backup", "update",
    )

    /** 插件仓库功能区入口 key（SettingsCatalog 同源，功能区独占）。 */
    const val REPOSITORY_KEY =
        dev.yingzhou.app.plugin.PluginRepositoryRules.ENTRY_KEY

    fun mainEntries(): List<SettingsEntry> =
        MAIN_KEYS.mapNotNull { key -> SettingsCatalog.ENTRIES.firstOrNull { it.key == key } }

    /** 非搜索态分组目录：只摊主卡与插件仓库功能区之外的其余入口。 */
    fun groupEntries(categoryKey: String): List<SettingsEntry> =
        SettingsCatalog.entriesIn(categoryKey)
            .filter { it.key !in MAIN_KEYS && it.key != REPOSITORY_KEY }

    /** 页头副题：版本 + 当前接口真值（预览「映舟 0.16.39 · 本地自定义接口」）。 */
    fun headerSubtitle(versionName: String, currentLabel: String?, configCount: Int): String = when {
        configCount <= 0 -> "映舟 $versionName · 还没有接口配置"
        currentLabel.isNullOrBlank() -> "映舟 $versionName · 未选择接口"
        else -> "映舟 $versionName · 当前接口 $currentLabel"
    }

    /** 日夜直达：深色→浅色，其余（浅色/跟随系统/定时）→深色，页头一键真切换不进二级页。 */
    fun toggledThemeMode(current: String): String = if (current == "dark") "light" else "dark"

    /** 行内真实状态：只报已读到的真值，不编造、不露地址/token。 */
    fun interfaceStatus(currentLabel: String?, configCount: Int): String = when {
        configCount <= 0 -> "还没有配置 · 点按添加"
        currentLabel.isNullOrBlank() -> "$configCount 个配置 · 未选择"
        else -> "$configCount 个配置 · 当前$currentLabel"
    }

    fun playerStatus(kernelName: String): String = "$kernelName 内核 · 解码与缓冲"

    fun appearanceStatus(themeMode: String, hiddenZones: Int): String =
        themeModeLabel(themeMode) +
            if (hiddenZones == 0) " · 全部区块显示中" else " · 已隐藏 $hiddenZones 个区块"

    /** 外观行副题：右值已报日夜，副题只补隐藏区块真值，不重复。 */
    fun appearanceRowSubtitle(hiddenZones: Int): String =
        "主题、日夜、底栏区块" +
            if (hiddenZones == 0) "" else " · 已隐藏 $hiddenZones 个"

    fun danmakuStatus(enabled: Boolean, hasService: Boolean): String = when {
        !enabled -> "已关闭"
        hasService -> "已启用 · 服务已设置"
        else -> "已启用 · 未设置服务地址"
    }

    /** TMDB 行状态：只报开关与 Token 是否已保存，绝不露 Token 本身。 */
    fun tmdbStatus(enabled: Boolean, hasToken: Boolean): String = when {
        !enabled -> "已关闭"
        hasToken -> "已开启 · Token 已保存"
        else -> "已开启 · 未填 Token"
    }

    /** 插件仓库功能区状态：读不到已装清单（null）时回落功能说明。 */
    fun pluginStatus(installed: Int?, enabled: Int): String =
        dev.yingzhou.app.plugin.PluginRepositoryRules
            .sectionStatus(installed, enabled)

    /** 备份行状态：历史/收藏真条数；读不到（null）时回落功能说明。 */
    fun backupStatus(historyCount: Int?, favoriteCount: Int?): String =
        if (historyCount == null || favoriteCount == null) "接口、设置、收藏历史"
        else "历史 $historyCount 条 · 收藏 $favoriteCount 条 · 接口与设置"

    /**
     * 单卡行右值（预览：播放器 Exo / 外观 浅色 / 关于 版本号，其余箭头）。
     * 返回 null 即显示箭头。
     */
    fun mainTrailingValue(
        key: String, kernelName: String, themeMode: String, versionName: String,
    ): String? = when (key) {
        "player" -> kernelName
        "appearance" -> themeModeLabel(themeMode)
        "update" -> versionName
        else -> null
    }

    fun themeModeLabel(current: String): String = when (current) {
        "dark" -> "深色"
        "light" -> "浅色"
        "schedule" -> "定时日夜"
        else -> "跟随系统"
    }
}
