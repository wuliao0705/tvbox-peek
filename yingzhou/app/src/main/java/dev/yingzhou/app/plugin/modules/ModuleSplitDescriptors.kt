package dev.yingzhou.app.plugin.modules

// 作者：无聊
// P0-5 路D：直播→音乐→短剧→阅读插件化拆分描述符（纯逻辑，未接线）。
// 依据：插件化大升级总案第 5 节拆分表 + report-B（假插件化否定/四状态拆分/
// 模块内底栏统一返回主页）+ report-E 第六部分（一个完整业务区块插件 +
// 可选内容源插件、基础插件须有可独立使用的最小闭环）。
//
// 本文件只声明「拆分后谁负责什么、没装/装上各是什么样」，不删除、不改动
// 现有内置业务代码（优化57 等既有优化原样保留）；宿主真正按描述符挂载、
// 摘除内置入口是后续接线步，须逐模块真机验收后才算拆分完成。

/** 四大业务模块。声明序即拆分顺序（见 ModuleSplitSequence）。 */
enum class BusinessModuleId { LIVE, MUSIC, SHORT_DRAMA, READING }

/**
 * 区块内底栏规格：页签由插件声明、末位「返回主页」由宿主统一追加，
 * 插件不得自声明、更名、隐藏或拦截返回主页（report-B 3.2-D / report-E C2）。
 * 键数（含返回主页）目标 4..5，与现有 ZoneModules.BOTTOM_TAB_COUNT_RANGE 同口径；
 * 阅读是内容约束例外：恰好四键 书架/发现/书源管理/返回主页（总案第 5 节）。
 */
data class ModuleZoneBottomBarSpec(
    /** 插件声明的页签（不含返回主页），顺序即渲染顺序。 */
    val tabs: List<String>,
    /** 末位返回主页恒由宿主追加；恒 true，写死在规格里防插件伪造。 */
    val hostAppendsReturnHome: Boolean = true,
    val returnHomeTitle: String = RETURN_HOME_TITLE,
) {
    /** 完整底栏（含宿主追加的返回主页）。 */
    val fullTabs: List<String> get() = tabs + returnHomeTitle
    val tabCount: Int get() = fullTabs.size

    companion object {
        const val RETURN_HOME_TITLE = "返回主页"
        val TAB_COUNT_RANGE = 4..5
    }
}

/**
 * 四种状态必须拆开，不能用一个 enabled 混管（report-B 3.3）：
 * 已安装（包存在且验证完成）/ 已启用（能注册能力与响应入口）/
 * 首页可见（首页是否展示区块，可隐藏）/ 固定底栏（是否占根底栏位置）。
 */
data class ModuleVisibilityState(
    val installed: Boolean,
    val enabled: Boolean,
    val homeVisible: Boolean,
    val pinnedToBottomBar: Boolean,
)

/** 模块在宿主中的呈现裁决：没装、停用、隐藏、正常可见四态互斥。 */
enum class ModulePresence {
    /** 没装：无区块、无入口、无搜索贡献、无设置入口，不摆灰色空壳。 */
    ABSENT,

    /** 已装但停用：区块/入口/搜索/设置同步消失，数据保留，再启用装回。 */
    DISABLED,

    /** 已装已启用但被用户隐藏：首页不展示，仍可从插件中心打开，数据不丢。 */
    HIDDEN,

    /** 已装已启用且首页可见：区块出现，可打开独立界面。 */
    VISIBLE,
}

/**
 * 一个业务模块拆成插件后的完整描述符。
 * pluginResponsibilities / hostResponsibilities 必须互斥且非空：
 * 业务全在宿主、插件只当开关即假插件化（总案第 1 节），校验会拒。
 */
data class BusinessModuleDescriptor(
    val module: BusinessModuleId,
    /** 插件 id（反向域名），与 examples/plugins/module-*.json 清单一致。 */
    val pluginId: String,
    val title: String,
    /** v2 清单 type：四模块均为完整业务区块 feature。 */
    val manifestType: String,
    val mediaKinds: List<String>,
    val capabilities: Set<String>,
    val permissions: Set<String>,
    /** zone 声明：装上后底栏/首页多出的区块。 */
    val zoneId: String,
    val zoneTitle: String,
    val zoneIcon: String,
    val zoneOrder: Int,
    val bottomBar: ModuleZoneBottomBarSpec,
    /** 插件负责：业务页面组织、分类聚合、来源适配、业务规则。 */
    val pluginResponsibilities: List<String>,
    /** 宿主负责：原生渲染/播放内核/受控存储网络等通用能力底座。 */
    val hostResponsibilities: List<String>,
    /** 没装时宿主的样子（无区块无入口，不留空壳）。 */
    val absentBehavior: String,
    /** 装上后的样子（区块出现 + 独立界面 + 最小闭环）。 */
    val installedBehavior: String,
    /** 不连装多个依赖也能独立使用的最小闭环（report-E D1）。 */
    val minimalClosedLoop: String,
    /** 用户资产数据集合（迁移对象，见 ModuleDataMigration）。 */
    val dataCollections: List<String>,
    /** 可隐藏（首页不展示但仍启用）与可启停：四模块恒 true。 */
    val canHide: Boolean = true,
    val canEnableDisable: Boolean = true,
    /** 停用/卸载不删用户资产（数据归用户，report-B B-03）。 */
    val userDataRetainedOnDisable: Boolean = true,
    val userDataRetainedOnUninstall: Boolean = true,
)

object ModuleSplitCatalog {

    private fun bar(vararg tabs: String) =
        ModuleZoneBottomBarSpec(tabs = tabs.toList())

    /** 四模块描述符，顺序即拆分顺序：直播→音乐→短剧→阅读。 */
    val descriptors: List<BusinessModuleDescriptor> = listOf(
        BusinessModuleDescriptor(
            module = BusinessModuleId.LIVE,
            pluginId = "com.yingzhou.live",
            title = "直播",
            manifestType = "feature",
            mediaKinds = listOf("live"),
            capabilities = setOf("open", "browse", "search", "detail", "play"),
            permissions = setOf("network", "storage", "playback"),
            zoneId = "yz-live", zoneTitle = "直播", zoneIcon = "live", zoneOrder = 20,
            // 与现有直播区块页签一致（频道/收藏/最近/源管理）+ 宿主返回主页。
            bottomBar = bar("频道", "收藏", "最近", "源管理"),
            pluginResponsibilities = listOf(
                "频道分组与频道列表组织", "EPG 节目单与回看业务", "线路切换与换台策略",
                "收藏频道/最近频道业务规则", "直播源适配与导入",
            ),
            hostResponsibilities = listOf(
                "原生播放器内核与首帧起播", "底栏框架与统一返回主页",
                "受控网络与缓存", "画中画/全屏等通用播放会话",
            ),
            absentBehavior = "无直播区块、无频道入口、无直播搜索贡献，不摆假频道",
            installedBehavior = "底栏/首页多出直播区块，点进独立直播页，整页可滑动浏览频道",
            minimalClosedLoop = "装一个直播插件即可浏览分组频道并原生播放，不强迫连装源插件",
            dataCollections = listOf(
                "live.favorite_channels", "live.recent_channels",
                "live.line_preferences", "live.epg_bindings",
            ),
        ),
        BusinessModuleDescriptor(
            module = BusinessModuleId.MUSIC,
            pluginId = "com.yingzhou.music",
            title = "音乐",
            manifestType = "feature",
            mediaKinds = listOf("music"),
            capabilities = setOf("open", "browse", "search", "detail", "play"),
            permissions = setOf("network", "storage", "playback"),
            zoneId = "yz-music", zoneTitle = "音乐", zoneIcon = "headphones", zoneOrder = 40,
            // 与现有音乐区块页签一致（发现/榜单/歌单/我的）+ 宿主返回主页。
            bottomBar = bar("发现", "榜单", "歌单", "我的"),
            pluginResponsibilities = listOf(
                "歌单与收藏业务", "音乐搜索与榜单组织", "封面歌词与音质选择业务",
                "播放队列业务规则（顺序/循环/随机）", "音源适配",
            ),
            hostResponsibilities = listOf(
                "音频播放内核与音频焦点", "系统通知与锁屏媒体会话",
                "底栏框架与统一返回主页", "受控存储与网络",
            ),
            absentBehavior = "无音乐区块、无音乐入口、无音乐搜索贡献，不摆假歌曲",
            installedBehavior = "底栏/首页多出音乐区块，点进独立音乐界面可搜可播",
            minimalClosedLoop = "装一个音乐插件即可搜索并播放、建歌单收藏，不强迫连装音源插件",
            dataCollections = listOf(
                "music.playlists", "music.favorites",
                "music.play_history", "music.queue_state",
            ),
        ),
        BusinessModuleDescriptor(
            module = BusinessModuleId.SHORT_DRAMA,
            pluginId = "com.yingzhou.shortdrama",
            title = "短剧",
            manifestType = "feature",
            mediaKinds = listOf("shortdrama"),
            capabilities = setOf("open", "browse", "search", "detail", "episodes", "play"),
            permissions = setOf("network", "storage", "playback"),
            zoneId = "yz-short-drama", zoneTitle = "短剧", zoneIcon = "film", zoneOrder = 30,
            bottomBar = bar("精选", "浏览", "追剧"),
            pluginResponsibilities = listOf(
                "剧目组织与分类筛选", "选集与追剧业务", "一键导入 py 源",
                "观看历史与续看业务规则", "短剧源适配",
            ),
            hostResponsibilities = listOf(
                "原生播放器内核与首帧起播", "预载策略接口（宿主执行、插件声明）",
                "底栏框架与统一返回主页", "受控网络与缓存",
            ),
            absentBehavior = "无短剧区块、无短剧入口、无短剧搜索贡献，不摆假推荐",
            installedBehavior = "底栏/首页多出短剧区块，点进独立短剧界面可选集续看",
            minimalClosedLoop = "装一个短剧插件即可浏览剧目、选集播放、追剧续看",
            dataCollections = listOf(
                "drama.watch_history", "drama.following", "drama.episode_progress",
            ),
        ),
        BusinessModuleDescriptor(
            module = BusinessModuleId.READING,
            pluginId = "com.yingzhou.reader",
            title = "阅读",
            manifestType = "feature",
            mediaKinds = listOf("novel", "comic"),
            capabilities = setOf(
                "open", "browse", "search", "detail", "chapters", "content"),
            permissions = setOf("network", "storage", "reading"),
            zoneId = "yz-reading", zoneTitle = "阅读", zoneIcon = "book", zoneOrder = 50,
            // 阅读四键内容约束（总案第 5 节）：书架/发现/书源管理/返回主页，恰好四键。
            bottomBar = bar("书架", "发现", "书源管理"),
            pluginResponsibilities = listOf(
                "书架与分组业务", "书籍详情与目录业务", "阅读进度与书签业务规则",
                "书源选择/书源管理与书源兼容适配", "阅读统计与发现页组织",
            ),
            hostResponsibilities = listOf(
                "文本布局与字体渲染", "翻页/滚动与原生文档显示",
                "系统文件选择", "受控存储与底栏框架（统一返回主页）",
            ),
            absentBehavior = "无阅读区块、无阅读入口、无阅读搜索贡献，不摆假书架",
            installedBehavior = "底栏/首页多出阅读区块，点进独立界面，四键底栏书架/发现/书源管理/返回主页",
            minimalClosedLoop = "装一个阅读插件即可用自带最小书源闭环上架阅读，不强迫连装书源插件",
            dataCollections = listOf(
                "reading.bookshelf", "reading.progress",
                "reading.bookmarks", "reading.book_sources",
            ),
        ),
    )

    fun byModule(module: BusinessModuleId): BusinessModuleDescriptor =
        descriptors.first { it.module == module }

    fun byPluginId(pluginId: String): BusinessModuleDescriptor? =
        descriptors.firstOrNull { it.pluginId == pluginId }

    /** 呈现裁决：没装/停用/隐藏/可见，四状态拆分后唯一判定入口。 */
    fun presence(state: ModuleVisibilityState): ModulePresence = when {
        !state.installed -> ModulePresence.ABSENT
        !state.enabled -> ModulePresence.DISABLED
        !state.homeVisible -> ModulePresence.HIDDEN
        else -> ModulePresence.VISIBLE
    }

    /** 首页/底栏是否展示区块入口：仅 VISIBLE。隐藏≠停用，停用≠卸载。 */
    fun shouldShowZoneEntry(state: ModuleVisibilityState): Boolean =
        presence(state) == ModulePresence.VISIBLE

    /** 搜索贡献/设置入口是否注册：已装且已启用才注册（隐藏仍注册，停用同步消失）。 */
    fun shouldRegisterContributions(state: ModuleVisibilityState): Boolean =
        state.installed && state.enabled

    /** 能否打开模块：已装已启用即可（隐藏可从插件中心打开；没装/停用不可）。 */
    fun canOpen(state: ModuleVisibilityState): Boolean =
        state.installed && state.enabled

    /** 根底栏固定入口：仅已装已启用且用户固定时占位；没余位不等于安装失败。 */
    fun shouldPinToBottomBar(state: ModuleVisibilityState): Boolean =
        state.installed && state.enabled && state.pinnedToBottomBar

    /**
     * 描述符自检：返回错误列表，空=合格。
     * 钉死假插件化防线（业务必须在插件侧）、底栏规格（末位返回主页、
     * 阅读恰好四键、其余 4..5 键）、可隐藏启用、数据不随停用/卸载删除。
     */
    fun validate(d: BusinessModuleDescriptor): List<String> {
        val errors = mutableListOf<String>()
        if (d.pluginResponsibilities.isEmpty())
            errors += "${d.title}插件负责不能为空（业务全在宿主=假插件化）"
        if (d.hostResponsibilities.isEmpty())
            errors += "${d.title}宿主负责不能为空（宿主须提供能力底座）"
        val overlap = d.pluginResponsibilities.toSet() intersect d.hostResponsibilities.toSet()
        if (overlap.isNotEmpty())
            errors += "${d.title}插件/宿主职责重叠: ${overlap.joinToString()}"
        if (d.absentBehavior.isBlank()) errors += "${d.title}缺没装时行为声明"
        if (d.installedBehavior.isBlank()) errors += "${d.title}缺装上后行为声明"
        if (d.minimalClosedLoop.isBlank()) errors += "${d.title}缺最小闭环声明"
        if (d.dataCollections.isEmpty()) errors += "${d.title}缺用户资产数据集合声明"
        if (!d.canHide || !d.canEnableDisable)
            errors += "${d.title}必须可隐藏、可启用停用"
        if (!d.userDataRetainedOnDisable || !d.userDataRetainedOnUninstall)
            errors += "${d.title}用户资产不得随停用/卸载删除"
        // 底栏规格：返回主页只能由宿主追加且恰好末位一次。
        if (!d.bottomBar.hostAppendsReturnHome)
            errors += "${d.title}返回主页必须由宿主统一追加"
        if (ModuleZoneBottomBarSpec.RETURN_HOME_TITLE in d.bottomBar.tabs)
            errors += "${d.title}插件不得自声明返回主页页签"
        if (d.bottomBar.fullTabs.lastOrNull() != ModuleZoneBottomBarSpec.RETURN_HOME_TITLE)
            errors += "${d.title}底栏末位必须是返回主页"
        if (d.bottomBar.tabs.distinct().size != d.bottomBar.tabs.size)
            errors += "${d.title}底栏页签不能重复"
        if (d.module == BusinessModuleId.READING) {
            if (d.bottomBar.fullTabs != listOf("书架", "发现", "书源管理", "返回主页"))
                errors += "阅读底栏必须是四键：书架/发现/书源管理/返回主页"
        } else if (d.bottomBar.tabCount !in ModuleZoneBottomBarSpec.TAB_COUNT_RANGE) {
            errors += "${d.title}底栏键数（含返回主页）须在 4..5"
        }
        if (d.mediaKinds.isEmpty()) errors += "${d.title}mediaKinds 不能为空"
        if ("open" !in d.capabilities) errors += "${d.title}完整业务插件必须声明 open 能力"
        return errors
    }

    /** 全目录自检：四模块齐全、pluginId/zoneId 不重复、逐个描述符合格。 */
    fun validateCatalog(): List<String> {
        val errors = mutableListOf<String>()
        if (descriptors.map { it.module }.toSet() != BusinessModuleId.entries.toSet())
            errors += "四模块描述符不齐全"
        if (descriptors.map { it.pluginId }.distinct().size != descriptors.size)
            errors += "pluginId 重复"
        if (descriptors.map { it.zoneId }.distinct().size != descriptors.size)
            errors += "zoneId 重复"
        descriptors.forEach { errors += validate(it) }
        return errors
    }
}
