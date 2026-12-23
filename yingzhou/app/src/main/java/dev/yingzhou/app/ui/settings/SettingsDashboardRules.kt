package dev.yingzhou.app.ui.settings

/**
 * 设置首屏纯逻辑（2026-12-23 列表流定稿，预览一版）：标题副题报
 * 版本+当前接口，搜索框下单卡八行（接口管理/播放器/外观/弹幕/
 * TMDB/插件中心/备份/关于），行内副题或右值报真实状态；其余入口
 * （快捷导入/缓存/无痕/日志）仍按分组目录摊在单卡下方，搜索时
 * 全量命中。同一入口不在一屏出现两次，功能不藏。
 */
internal object SettingsDashboardRules {
    /** 单卡八行顺序，与预览一版逐行一致。 */
    val MAIN_KEYS = listOf(
        "interfaces", "player", "appearance", "danmaku",
        "tmdb", "plugins", "backup", "update",
    )

    fun mainEntries(): List<SettingsEntry> =
        MAIN_KEYS.mapNotNull { key -> SettingsCatalog.ENTRIES.firstOrNull { it.key == key } }

    /** 非搜索态分组目录：只摊单卡之外的其余入口；分类被剔空则整组不出现。 */
    fun groupEntries(categoryKey: String): List<SettingsEntry> =
        SettingsCatalog.entriesIn(categoryKey).filter { it.key !in MAIN_KEYS }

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

    /** 插件行状态：读不到已装清单（null）时回落功能说明，不假报 0 个。 */
    fun pluginStatus(installed: Int?, enabled: Int): String = when {
        installed == null -> "已装、导入、区块、更新"
        installed <= 0 -> "还没有插件 · 点按导入"
        else -> "已装 $installed 个 · 启用 $enabled 个"
    }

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
