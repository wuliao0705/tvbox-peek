package dev.yingzhou.app.plugin

// 作者：无聊
// 映舟重置（2026-12-24 路A）：底栏只主页+设置，阅读/音乐/直播/
// 导入源/插件中心都是「装插件才出现」的区块——未装不占底栏、入口
// 隐藏，装上启用才出、停用消失。安装入口收进设置「插件仓库」
// 功能区（仓库页：已安装/可安装/导入文件·链接，签名无效拒绝，
// 安装链路仍走 InstallCoordinator，本文件不另造一套）。
//
// 本文件只锁纯逻辑：可安装区块目录（五区块身份与 zone 别名）、
// 由已装插件表推导每区块状态（未装/已装停用/已启用）、仓库页
// 页签与设置功能区文案单源。渲染在 PluginManagerScreen /
// SettingsHubScreen，底栏推导在 RootBarDynamic（同源别名表）。

/** 可安装区块一枚：装对应插件后底栏才多出这一键。 */
data class InstallableZone(
    /** 目录稳定 id（设置/仓库页 key）。 */
    val key: String,
    val title: String,
    val icon: String,
    /** 官方模块插件 id（与 ModuleSplitDescriptors / examples 同源）。 */
    val pluginId: String,
    /** 认领的 zone id：插件声明其一即算这一区块（首个为规范 id）。 */
    val zoneIds: List<String>,
    val description: String,
) {
    val canonicalZoneId: String get() = zoneIds.first()
}

enum class InstallableZoneState {
    /** 未装：底栏与入口都不出现，去导入页装文件/链接。 */
    NOT_INSTALLED,
    /** 已装但停用：入口消失、数据保留，启用即装回底栏。 */
    INSTALLED_DISABLED,
    /** 已装且启用：底栏已出现这一键。 */
    ENABLED,
}

data class InstallableZoneStatus(
    val zone: InstallableZone,
    val state: InstallableZoneState,
    /** 命中的已装插件 id（未装为 null）。 */
    val installedPluginId: String?,
    val installedVersion: String?,
) {
    val bottomBarVisible: Boolean get() = state == InstallableZoneState.ENABLED
    val statusLabel: String get() = when (state) {
        InstallableZoneState.NOT_INSTALLED -> "未安装 · 不占底栏"
        InstallableZoneState.INSTALLED_DISABLED -> "已安装 · 已停用，入口已隐藏"
        InstallableZoneState.ENABLED -> "已启用 · 底栏已出现"
    }
}

object PluginRepositoryRules {
    /** 设置功能区/仓库页身份文案单源。 */
    const val SECTION_TITLE = "插件仓库"
    const val SECTION_SUBTITLE = "已安装 · 可安装 · 导入文件/链接"
    const val SECTION_DESCRIPTION =
        "底栏只留主页与设置；阅读、音乐、直播、导入源、插件中心装上对应插件并启用后才出现在底栏，停用即消失。签名无效的插件包直接拒绝安装。"
    const val ENTRY_KEY = "plugins"

    /** 插件中心区块规范 zone id（避开宿主保留面 plugin-center）。 */
    const val CENTER_ZONE_ID = "yz-plugin-center"

    /** 五个可安装区块，顺序即仓库页展示序（与主界面预览一致）。 */
    val INSTALLABLE_ZONES: List<InstallableZone> = listOf(
        InstallableZone(
            key = "reading", title = "阅读", icon = "book",
            pluginId = "com.yingzhou.reader",
            zoneIds = listOf("yz-reading"),
            description = "书架、发现、书源与正文阅读",
        ),
        InstallableZone(
            key = "music", title = "音乐", icon = "headphones",
            pluginId = "com.yingzhou.music",
            zoneIds = listOf("yz-music"),
            description = "发现、榜单、歌单与播放",
        ),
        InstallableZone(
            key = "live", title = "直播", icon = "live",
            pluginId = "com.yingzhou.live",
            zoneIds = listOf("yz-live"),
            description = "频道、收藏、最近与源管理",
        ),
        InstallableZone(
            key = "drama", title = "导入源", icon = "film",
            pluginId = "com.yingzhou.shortdrama",
            zoneIds = listOf("yz-short-drama", "yz-drama"),
            description = "导入 py 源后按内容自适应浏览播放",
        ),
        InstallableZone(
            key = "plugin-center", title = PluginCenterRules.TITLE,
            icon = PluginCenterRules.ENTRY_ICON,
            pluginId = "com.yingzhou.plugincenter",
            zoneIds = listOf(CENTER_ZONE_ID, PluginCenterRules.ZONE_ID),
            description = "插件的已装管理、可安装目录与导入更新",
        ),
    )

    /** zone id 是否为插件中心区块（底栏点按进仓库页而非插件页）。 */
    fun isCenterZone(zoneId: String): Boolean =
        zoneId in INSTALLABLE_ZONES.last().zoneIds

    /**
     * 底栏点按直达原生页的区块 key（0.16.42 接线）：阅读/音乐/直播/
     * 导入源四个官方业务插件装上启用后，底栏键点按不再先落插件页，
     * 而是与插件中心特例同法直达宿主原生页——返回值即 AppNavigation
     * RootTab.key（reading/music/live/drama），调用方据此 openZone。
     * 导入源对应 drama：原生页是 DramaWorkspace（导入 py 源后按内容
     * 自适应浏览播放的专区），不是另造的短剧假页。
     *
     * 双认才直达：zone id 命中该区块别名表且 ownerId 是该区块官方
     * 插件 id。第三方插件哪怕冒用 yz-live 等 zone id，ownerId 对不上
     * 仍返回 null、照旧进自己的插件页，不冒名进原生专区；插件中心
     * 不在此列（它走 HOST_PLUGIN_CENTER 进仓库页的既有特例）。
     * 未装/停用时底栏根本没有这枚键（RootBarDynamic 只认 enabled），
     * 本函数不改变显隐口径。
     */
    fun nativeZoneKey(zoneId: String, ownerId: String): String? =
        INSTALLABLE_ZONES.firstOrNull { zone ->
            zone.key != "plugin-center" &&
                ownerId == zone.pluginId && zoneId in zone.zoneIds
        }?.key

    /** 某已装插件认领的可安装区块（按 zone id，其次官方插件 id）。 */
    fun zoneOf(plugin: InstalledPlugin): InstallableZone? {
        val zoneId = plugin.manifest.zone?.id
        return INSTALLABLE_ZONES.firstOrNull { zone ->
            (zoneId != null && zoneId in zone.zoneIds) ||
                plugin.manifest.id == zone.pluginId
        }
    }

    /**
     * 五区块状态推导：同区块多插件时已启用者优先（底栏只出一键，
     * 与 RootBarDynamic 同 zone 去重同口径）；全停用报已装停用。
     */
    fun statuses(plugins: List<InstalledPlugin>): List<InstallableZoneStatus> =
        INSTALLABLE_ZONES.map { zone ->
            val matched = plugins.filter { zoneOf(it)?.key == zone.key }
            val chosen = matched.firstOrNull { it.enabled } ?: matched.firstOrNull()
            InstallableZoneStatus(
                zone = zone,
                state = when {
                    chosen == null -> InstallableZoneState.NOT_INSTALLED
                    chosen.enabled -> InstallableZoneState.ENABLED
                    else -> InstallableZoneState.INSTALLED_DISABLED
                },
                installedPluginId = chosen?.manifest?.id,
                installedVersion = chosen?.manifest?.version,
            )
        }

    /** 当前应在底栏出现的五区块 key（已装且启用）。 */
    fun visibleZoneKeys(plugins: List<InstalledPlugin>): List<String> =
        statuses(plugins).filter { it.bottomBarVisible }.map { it.zone.key }

    /** 设置功能区行内真值：已装/启用计数 + 可安装区块数，不编数。 */
    fun sectionStatus(installed: Int?, enabled: Int): String = when {
        installed == null -> SECTION_SUBTITLE
        installed <= 0 -> "还没有插件 · ${INSTALLABLE_ZONES.size} 个区块可安装"
        else -> "已装 $installed 个 · 启用 $enabled 个 · " +
            "${INSTALLABLE_ZONES.size} 个区块可安装"
    }
}
