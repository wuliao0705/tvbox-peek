package dev.yingzhou.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.diagnostics.AppLog
import kotlinx.coroutines.launch

/**
 * 设置页船头形别名：统一派生自设计系统 [dev.yingzhou.app.ui.YzShape]，
 * 不再自绘一套对角圆角（旧版右下大弧与全 App 船头方向相反，识别点被稀释）。
 * 名字保留兼容既有引用，形状单源。
 */
internal val NightBowSmall = dev.yingzhou.app.ui.YzShape.prowControl
/**
 * 设置首屏：标题+版本/当前接口副题、搜索框、「插件仓库」功能区
 * （重置路A：已安装/可安装/导入文件·链接，签名无效拒绝；阅读/
 * 音乐/直播/导入源/插件中心装插件启用后才进底栏）、单卡主行
 * （接口管理/播放器/外观/弹幕/TMDB/备份/关于），行内真实状态值；
 * 其余入口（快捷导入/缓存/无痕/日志）按分组目录摊在单卡下方，
 * 搜索真过滤全量命中。未装区块不在设置露出假入口，TG/网盘走
 * 外观页区块行「打开」。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsHubScreen(onInterfaces: () -> Unit,
    onPlaybackSettings: () -> Unit = {}, onLogs: () -> Unit = {},
    onHomeTheme: () -> Unit = {}, onPlugins: () -> Unit = {},
    onOpenPlugin: (dev.yingzhou.app.plugin.PluginSlotEntry) -> Unit = {},
    onQuickImportInterfaces: (String) -> Unit = {}) {
    val interfaces by AppGraph.content.subscriptions.state.collectAsState()
    val recording by AppLog.enabled.collectAsState()
    val incognito by dev.yingzhou.app.data.IncognitoMode.enabled.collectAsState()
    val context = LocalContext.current
    // 路5 插件设置项宿主位：无启用插件声明 settings 时为空，设置页零变化。
    val pluginSettingsEntries =
        dev.yingzhou.app.ui.plugin.rememberPluginSlotEntries("settings")
    var query by rememberSaveable { mutableStateOf("") }
    var inline by rememberSaveable { mutableStateOf<String?>(null) }
    val appearanceStore = remember(context) {
        dev.yingzhou.app.ui.appearance.AppearanceStore.get(context) }
    val appearance by appearanceStore.state.collectAsState()
    // 从播放器/插件中心等外页返回时刷新行内真值（内核/插件数/TMDB/弹幕），
    // 不摆进页那一刻的旧状态。inline 子页返回同样触发重读。
    var resumeTick by remember { mutableStateOf(0) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val kernelName = remember(resumeTick) {
        when (dev.yingzhou.app.player.kernel.KernelOptionsStore(context)
            .read().preferredKernel) {
            "ijk" -> "IJK"; "mpv" -> "MPV"; "auto" -> "自动"; else -> "Media3"
        } }
    val zoneStore = remember { dev.yingzhou.app.convenience.ZoneVisibilityStore(context) }
    val hiddenZones = dev.yingzhou.app.ui.NavTabs.HIDEABLE.count { it in appearance.hiddenNav } +
        listOf(dev.yingzhou.app.convenience.Zones.TELEGRAM,
            dev.yingzhou.app.convenience.Zones.CLOUD_PAN).count { !zoneStore.visible(it) }
    // 列表流：行内副题/右值即真实状态（当前接口/内核/日夜/弹幕/TMDB/
    // 插件数/备份条数/版本）。弹幕与 TMDB 只报启用与是否已设服务/Token，
    // 不露地址与 Token 本身；读不到的回落功能说明，不假报数字。
    val currentInterfaceLabel =
        interfaces.configs.firstOrNull { it.id == interfaces.selectedConfigId }?.label
            ?: if (interfaces.selectedConfigId == "local") "本地自定义" else null
    val danmakuPrefs = remember(inline, resumeTick) {
        dev.yingzhou.app.player.DanmakuPrefsStore(context).read() }
    val danmakuHasService = remember(inline, resumeTick) {
        dev.yingzhou.app.player.DanmakuConfigStore(context).activeBase().isNotBlank() }
    val tmdbConfig = remember(inline, resumeTick) {
        runCatching { dev.yingzhou.app.recommendation.DiscoverPreferences(context).read() }
            .getOrNull() }
    val pluginCounts = remember(inline, resumeTick) {
        runCatching {
            val installed = dev.yingzhou.app.plugin.PluginStore(context).list()
            installed.size to installed.count { it.enabled }
        }.getOrNull() }
    val backupCounts = remember(inline, resumeTick) {
        runCatching {
            AppGraph.library.history().size to AppGraph.library.favorites().size
        }.getOrNull() }
    fun statusOf(key: String): String? = when (key) {
        "interfaces" -> SettingsDashboardRules.interfaceStatus(
            currentInterfaceLabel, interfaces.configs.size)
        "player" -> SettingsDashboardRules.playerStatus(kernelName)
        "appearance" -> SettingsDashboardRules.appearanceStatus(
            appearance.themeMode, hiddenZones)
        "danmaku" -> SettingsDashboardRules.danmakuStatus(
            danmakuPrefs.enabled, danmakuHasService)
        "tmdb" -> tmdbConfig?.let {
            SettingsDashboardRules.tmdbStatus(it.tmdbEnabled, it.token.isNotBlank()) }
        "plugins" -> SettingsDashboardRules.pluginStatus(
            pluginCounts?.first, pluginCounts?.second ?: 0)
        "backup" -> SettingsDashboardRules.backupStatus(
            backupCounts?.first, backupCounts?.second)
        "update" -> "映舟 " + dev.yingzhou.app.BuildConfig.VERSION_NAME
        "logs" -> if (recording) "记录中" else "已关闭"
        "incognito" -> if (incognito) "已开启 · 不记历史与进度" else "已关闭"
        "categorydisplay" -> dev.yingzhou.app.ui.home.CategoryDisplayStore
            .get(context).state.value.statusLabel()
        else -> null
    }
    // 主行副题（真值）：右值已报的（内核/日夜/版本）
    // 副题不重复，状态只出现一次。
    fun mainSubtitle(entry: SettingsEntry): String = when (entry.key) {
        "interfaces" -> statusOf("interfaces") ?: entry.subtitle
        "appearance" -> SettingsDashboardRules.appearanceRowSubtitle(hiddenZones)
        "danmaku" -> (statusOf("danmaku") ?: entry.subtitle) + " · 密度与速度"
        "tmdb" -> statusOf("tmdb")?.let { "$it · 资料开关、样式与代理" }
            ?: entry.subtitle
        "plugins" -> statusOf("plugins") ?: entry.subtitle
        "backup" -> statusOf("backup") ?: entry.subtitle
        "update" -> "版本 " + dev.yingzhou.app.BuildConfig.VERSION_NAME + " · 检查更新"
        else -> entry.subtitle
    }
    fun openEntry(key: String) {
        when (key) {
            "interfaces" -> onInterfaces(); "player" -> onPlaybackSettings()
            "appearance" -> onHomeTheme(); "plugins" -> onPlugins(); "logs" -> onLogs()
            else -> inline = key
        }
    }
    // 返回分层：先关 inline 子页；搜索中先清 query 回分组列表，再按才离开设置。
    BackHandler(enabled = inline != null || query.isNotBlank()) {
        if (inline != null) inline = null else query = ""
    }
    val inlineEntry = inline?.let { k -> SettingsCatalog.ENTRIES.firstOrNull { it.key == k } }
    // 优化15 滑动收缩：列表离开顶部页头收一档（副标题淡出），回顶展开。
    val hubList = rememberLazyListState()
    val hubCollapsed by remember {
        derivedStateOf { hubList.firstVisibleItemIndex > 0 || hubList.firstVisibleItemScrollOffset > 24 }
    }
    val hubCollapse by animateFloatAsState(
        if (hubCollapsed) 1f else 0f, tween(220), label = "settings-header-collapse")
    Scaffold(containerColor = Color.Transparent, topBar = {
        dev.yingzhou.app.ui.YzPageHeader(
            inlineEntry?.title ?: "设置",
            inlineEntry?.subtitle ?: SettingsDashboardRules.headerSubtitle(
                dev.yingzhou.app.BuildConfig.VERSION_NAME,
                currentInterfaceLabel, interfaces.configs.size),
            Modifier.statusBarsPadding(),
            eyebrow = if (inlineEntry != null) "设置" else "",
            collapseFraction = hubCollapse,
            leading = {
                if (inlineEntry != null) dev.yingzhou.app.ui.YzIconButton(
                    "arrow", "返回", onClick = { inline = null })
            },
            actions = {
                // 日夜一键直达保留（原宫格标题行芯片收进页头），不进二级页。
                if (inlineEntry == null) dev.yingzhou.app.ui.YzIconButton(
                    if (appearance.themeMode == "dark") "moon" else "sun",
                    "日夜：" + SettingsDashboardRules
                        .themeModeLabel(appearance.themeMode) + "，点按切换",
                    onClick = {
                        appearanceStore.update { state -> state.copy(
                            themeMode = SettingsDashboardRules
                                .toggledThemeMode(state.themeMode)) } })
            })
    }) { padding ->
        // 优化26-B 大屏适配：平板/折叠屏展开时设置行不再横贯全屏拉长，
        // 内容限宽 840dp 居中（手机宽度不受影响）；首页网格等宽屏受益页不动。
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
        LazyColumn(Modifier.widthIn(max = 840.dp).fillMaxSize(), state = hubList,
            contentPadding = PaddingValues(start = dev.yingzhou.app.ui.YzSpace.page,
                end = dev.yingzhou.app.ui.YzSpace.page, top = 14.dp,
                bottom = 24.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (inlineEntry == null) {
                if (incognito) item(key = "incognito-banner") {
                    SettingsSection("无痕模式已开启",
                        description = "不记历史与进度：视频、阅读、音乐都不会留下记录；关闭后恢复记录，已有历史不会被清除。App 重启后自动关闭。") {
                        SettingsSwitchRow("无痕模式", "已开启 · 不记历史与进度",
                            checked = true,
                            onCheckedChange = { dev.yingzhou.app.data.IncognitoMode.setEnabled(it) },
                            icon = "eye-off")
                    }
                }
                item(key = "search") {
                    SettingsSearchField(query) { query = it }
                }
                val searching = query.isNotBlank()
                if (!searching) item(key = "plugin-repository") {
                    // 插件仓库功能区（重置路A）：底栏只主页+设置，
                    // 五区块装插件才出现，安装/启停入口收在这里。
                    SettingsSection(
                        dev.yingzhou.app.plugin.PluginRepositoryRules.SECTION_TITLE,
                        description = dev.yingzhou.app.plugin
                            .PluginRepositoryRules.SECTION_DESCRIPTION) {
                        SettingsNavigationRow(
                            dev.yingzhou.app.plugin.PluginRepositoryRules.SECTION_TITLE,
                            statusOf("plugins") ?: dev.yingzhou.app.plugin
                                .PluginRepositoryRules.SECTION_SUBTITLE,
                            onClick = { openEntry("plugins") }, icon = "plug")
                    }
                }
                if (!searching) item(key = "main-list") {
                    // 单卡主行：图标+标题+副题（真值）+右值/箭头，
                    // 行间分隔线；顺序与预览一版一致（SettingsDashboardRules.MAIN_KEYS）。
                    SettingsSection("") {
                        SettingsDashboardRules.mainEntries()
                            .forEachIndexed { index, entry ->
                                if (index > 0) SettingsDivider()
                                SettingsNavigationRow(entry.title,
                                    mainSubtitle(entry),
                                    onClick = { openEntry(entry.key) },
                                    icon = entry.icon,
                                    trailingValue = SettingsDashboardRules
                                        .mainTrailingValue(entry.key, kernelName,
                                            appearance.themeMode,
                                            dev.yingzhou.app.BuildConfig.VERSION_NAME))
                            }
                    }
                }
                val shown = if (searching) SettingsCatalog.search(query) else SettingsCatalog.ENTRIES
                if (searching && shown.isNotEmpty()) item(key = "search-count") {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        dev.yingzhou.app.ui.YzWakeMark(height = 14.dp)
                        Text("找到 ${shown.size} 项设置",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary)
                        Text("清空搜索看全部分组",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (shown.isEmpty()) {
                    item(key = "empty") {
                        dev.yingzhou.app.ui.InlineEmptyState(
                            title = "没找到「$query」",
                            hint = "换个词试试，如「接口」「弹幕」「缓存」；或清空搜索按分组找。",
                            icon = dev.yingzhou.app.ui.appGlyph("search"),
                            actionLabel = "清空搜索",
                            onAction = { query = "" },
                        )
                    }
                }
                SettingsCatalog.CATEGORIES.forEach { category ->
                    val entries = if (searching)
                        shown.filter { it.category == category.key }
                    else SettingsDashboardRules.groupEntries(category.key)
                    if (entries.isNotEmpty()) {
                        item(key = "group-" + category.key) {
                            SettingsSection(category.title) {
                                entries.forEachIndexed { index, entry ->
                                    if (index > 0) SettingsDivider()
                                    val status = statusOf(entry.key)
                                    SettingsNavigationRow(entry.title,
                                        if (status != null) "$status · ${entry.subtitle}"
                                        else entry.subtitle,
                                        onClick = { openEntry(entry.key) }, icon = entry.icon)
                                }
                            }
                        }
                    }
                }
                if (!searching && pluginSettingsEntries.isNotEmpty())
                    item(key = "plugin-settings-entries") {
                        dev.yingzhou.app.ui.plugin.PluginSettingsEntries(
                            pluginSettingsEntries, onOpenPlugin)
                    }
                item(key = "version") {
                    Text("映舟 " + dev.yingzhou.app.BuildConfig.VERSION_NAME +
                        " · 区块装插件后进底栏，TG/网盘在外观页打开",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            } else when (inlineEntry.key) {
                "tmdb" -> item(key = "in-tmdb") { TmdbSettingsSection() }
                "badge" -> item(key = "in-badge") { BadgeSettingsSection() }
                "categorydisplay" -> item(key = "in-categorydisplay") {
                    CategoryDisplaySection()
                }
                "danmaku" -> item(key = "in-danmaku") {
                    var danmakuExpanded by rememberSaveable { mutableStateOf(true) }
                    var danmakuMessage by remember { mutableStateOf("") }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (danmakuMessage.isNotBlank()) Text(danmakuMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary)
                        DanmakuSettingsSection(
                            expanded = danmakuExpanded,
                            onToggle = { danmakuExpanded = !danmakuExpanded },
                            onMessage = { message -> danmakuMessage = message })
                    }
                }
                "quickimport" -> item(key = "in-quick") {
                    QuickImportSection(onQuickImportInterfaces)
                }
                "incognito" -> item(key = "in-incognito") {
                    SettingsSection("无痕模式",
                        description = "开启后不记历史与进度：视频观看历史与播放进度、阅读进度、音乐最近播放都不会写入。关闭后恢复记录，不会清除已有历史；收藏等你主动的操作不受影响。只在本次打开 App 期间有效，重启后自动关闭。") {
                        SettingsSwitchRow("无痕模式",
                            if (incognito) "已开启 · 不记历史与进度" else "已关闭 · 正常记录历史与进度",
                            checked = incognito,
                            onCheckedChange = { dev.yingzhou.app.data.IncognitoMode.setEnabled(it) },
                            icon = "eye-off")
                    }
                }
                "cache" -> item(key = "in-cache") { AppCacheSection() }
                "backup" -> item(key = "in-backup") { BackupSection() }
                else -> item(key = "in-update") { AboutUpdateSection(onLogs) }
            }
        }
        // 优化45 底栏遮挡修复：悬浮玻璃 dock 透出滚动正文（截图插件行
        // 文字压在 dock 下不可读）。列表尾部留白只管滚到底，滚动途中
        // 仍重叠；在内容与 dock 之间垫渐隐遮罩，正文滑入 dock 区先
        // 淡出。遮罩不拦截触摸，dock 本体在导航根后绘制仍在最上。
        val clearance = dev.yingzhou.app.ui.LocalBottomBarClearance.current
        if (clearance > 0.dp) Box(Modifier.align(Alignment.BottomCenter)
            .fillMaxWidth().height(clearance + 30.dp)
            .background(Brush.verticalGradient(listOf(
                Color.Transparent,
                MaterialTheme.colorScheme.background.copy(alpha = .88f),
                MaterialTheme.colorScheme.background.copy(alpha = .97f)))))
        }
    }
}

/** 数据备份：历史/收藏/追剧/接口链接/白名单设置导出 JSON（文件/分享/剪贴板），
 *  文件或粘贴恢复合并（优化27-C 扩分区）；不含任何登录凭据、Cookie、
 *  本地 py 文件与壁纸文件，接口链接本身可能带 token 请勿公开分享。
 *  书架与阅读进度走书架页「阅读备份与恢复」。 */
@Composable
private fun BackupSection() {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var restoring by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    // 优化26-B 恢复预览：此前选文件/粘贴即直接合并，无预览无确认，
    // 拿错旧档也照单全收。先解析出条数与导出时间给用户看，确认才合并。
    var pendingRestore by remember {
        mutableStateOf<dev.yingzhou.app.data.DataBackup.Bundle?>(null) }
    fun backupText() = dev.yingzhou.app.data.DataBackup.export(
        AppGraph.library.history(), AppGraph.library.favorites(),
        dev.yingzhou.app.follow.FollowStore(context).list(), System.currentTimeMillis(),
        dev.yingzhou.app.data.BackupRestore.captureInterfaces(),
        dev.yingzhou.app.data.BackupRestore.captureSettings(context))
    fun restore(text: String) {
        val bundle = dev.yingzhou.app.data.DataBackup.parse(text)
        if (bundle == null) message = "备份格式不正确，请确认是映舟导出的 JSON"
        else if (bundle.isEmpty)
            message = "这份备份里没有历史、收藏、追剧、接口或设置，未做任何恢复"
        else pendingRestore = bundle
    }
    fun applyRestore(bundle: dev.yingzhou.app.data.DataBackup.Bundle) {
        if (restoring) return
        restoring = true
        message = "正在恢复，接口会逐个校验导入，请稍候…"
        scope.launch {
            val summary = dev.yingzhou.app.data.BackupRestore.apply(context, bundle)
            if (summary.librarySaved) importText = ""
            message = summary.message
            restoring = false
        }
    }
    pendingRestore?.let { bundle ->
        val exportedText = if (bundle.exportedAt > 0)
            "导出于 " + java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ROOT)
                .format(java.util.Date(bundle.exportedAt)) + "。"
        else "这份备份没有导出时间记录。"
        dev.yingzhou.app.ui.YzConfirmDialog(
            title = "恢复这份备份？",
            body = exportedText +
                "含历史 ${bundle.history.size} 条 · 收藏 ${bundle.favorites.size} 条 · " +
                "追剧 ${bundle.follows.size} 条 · 接口 ${bundle.interfaces.size} 个" +
                (if (bundle.settings != null) " · 一份设置（外观/播放开关/搜索词）" else "") +
                "，将与现有记录合并（同片取较新进度），" +
                "不会清空现有数据；接口逐个校验导入、已有同链接跳过，失败不影响原有接口。" +
                "现有历史 ${AppGraph.library.history().size} 条 · " +
                "收藏 ${AppGraph.library.favorites().size} 条。" +
                // 恢复差异预览（自主想法08）：新增/重叠分开报，不只报总数。
                dev.yingzhou.app.data.BackupDiff.diff(
                    bundle, AppGraph.library.history(), AppGraph.library.favorites(),
                    dev.yingzhou.app.follow.FollowStore(context).list()
                        .map { it.key }.toSet(),
                    dev.yingzhou.app.data.BackupRestore.captureInterfaces()
                        .map { it.url }.toSet(),
                ).describe() + "。" +
                (if (bundle.warnings.isNotEmpty())
                    "注意：" + bundle.warnings.joinToString("；") + "。" else "") +
                dev.yingzhou.app.data.BackupDiff.manifest(),
            confirmLabel = "合并恢复",
            onConfirm = { pendingRestore = null; applyRestore(bundle) },
            onDismiss = { pendingRestore = null })
    }
    val exportFile = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            message = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(backupText().toByteArray(Charsets.UTF_8))
                } ?: error("无法写入所选位置")
                "备份文件已导出（历史 ${AppGraph.library.history().size} 条 · " +
                    "收藏 ${AppGraph.library.favorites().size} 条）"
            }.getOrElse { dev.yingzhou.app.diagnostics.HumanError.describe(it, "导出失败") }
        }
    }
    val importFile = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    // 与 BackupGuard 上限对齐，超大文件直接拒绝不撑爆内存。
                    val limit = dev.yingzhou.app.gapfix.BackupGuard.MAX_TEXT_CHARS
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        require(out.size() <= limit) { "备份文件过大" }
                    }
                    String(out.toByteArray(), Charsets.UTF_8)
                }
            }.getOrNull()
            if (text == null) message = "读取备份文件失败或文件过大，请确认文件完整后重试"
            else restore(text)
        }
    }
    SettingsSection("备份与恢复", description = "历史、收藏、追剧、接口链接与设置；不含登录凭据/Cookie/本地文件，接口链接可能带 token 请勿公开分享。书架走书架页「阅读备份与恢复」") {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            dev.yingzhou.app.ui.YzPrimaryButton("导出备份文件", onClick = {
                val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.ROOT)
                    .format(java.util.Date())
                exportFile.launch("yingzhou-backup-$stamp.json")
            }, modifier = Modifier.fillMaxWidth(), icon = "download")
            dev.yingzhou.app.ui.YzTonalButton("从备份文件恢复",
                onClick = { importFile.launch(arrayOf("application/json", "text/plain", "*/*")) },
                modifier = Modifier.fillMaxWidth(), icon = "upload")
            // 本地自动备份（每 24 小时一份、保留 3 份，只存本机）：
            // 有档才显恢复入口，点按走上方同一预览确认，不静默覆盖。
            val autoLatest = remember {
                dev.yingzhou.app.data.AutoBackup.latest(context) }
            if (autoLatest != null) {
                Text("自动备份：最近一份 " + java.text.SimpleDateFormat(
                    "yyyy-MM-dd HH:mm", java.util.Locale.ROOT)
                    .format(java.util.Date(autoLatest.second)) +
                    "（本机私有目录，每 24 小时一份）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                dev.yingzhou.app.ui.YzTonalButton("恢复最近自动备份",
                    onClick = {
                        val text = dev.yingzhou.app.data.AutoBackup
                            .latestText(context)
                        if (text == null) message = "自动备份读取失败，请改用备份文件恢复"
                        else restore(text)
                    },
                    modifier = Modifier.fillMaxWidth(), icon = "history")
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                dev.yingzhou.app.ui.YzTonalButton("复制到剪贴板", onClick = {
                    clipboard.setText(AnnotatedString(backupText()))
                    message = "备份已复制到剪贴板（历史 ${AppGraph.library.history().size} 条 · " +
                        "收藏 ${AppGraph.library.favorites().size} 条），请粘贴保存到安全位置"
                }, modifier = Modifier.weight(1f))
                dev.yingzhou.app.ui.YzTonalButton("分享备份", onClick = {
                    runCatching {
                        context.startActivity(android.content.Intent.createChooser(
                            android.content.Intent(android.content.Intent.ACTION_SEND)
                                .setType("application/json")
                                .putExtra(android.content.Intent.EXTRA_SUBJECT, "映舟数据备份")
                                .putExtra(android.content.Intent.EXTRA_TEXT, backupText()),
                            "分享映舟备份"))
                    }.onFailure { message = dev.yingzhou.app.diagnostics.HumanError.describe(it, "分享失败") }
                }, modifier = Modifier.weight(1f))
            }
            OutlinedTextField(value = importText, onValueChange = { importText = it },
                label = { Text("或粘贴备份 JSON 恢复") }, minLines = 2, maxLines = 5,
                visualTransformation = PasswordVisualTransformation(),
                shape = dev.yingzhou.app.ui.YzShape.prowCard,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                        .copy(alpha = dev.yingzhou.app.ui.YzAlpha.border),
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        .copy(alpha = .55f),
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer
                        .copy(alpha = .45f)),
                modifier = Modifier.fillMaxWidth())
            dev.yingzhou.app.ui.YzPrimaryButton("恢复粘贴的备份", onClick = {
                    if (importText.length > dev.yingzhou.app.gapfix.BackupGuard.MAX_TEXT_CHARS)
                        message = "粘贴内容过大，请改用「从备份文件恢复」"
                    else restore(importText)
                },
                enabled = importText.isNotBlank() && !restoring,
                modifier = Modifier.fillMaxWidth())
            if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
}

/**
 * 设置搜索框：与媒体查询框同配方（船头玻璃面 + 焦点描边升层级 + 图标座），
 * 不再用 M3 OutlinedTextField 默认描边框——设置页与全 App 输入面同语言。
 * 逻辑不变：输入即过滤（SettingsCatalog.search），清空回分组列表。
 */
@Composable
private fun SettingsSearchField(query: String, onQuery: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    var focused by remember { mutableStateOf(false) }
    BasicTextField(
        value = query, onValueChange = onQuery, singleLine = true,
        modifier = Modifier.fillMaxWidth()
            .semantics { contentDescription = "搜索设置" }
            .onFocusChanged { focused = it.isFocused }
            .shadow(
                if (focused) dev.yingzhou.app.ui.YzElevation.raised
                else dev.yingzhou.app.ui.YzElevation.card,
                dev.yingzhou.app.ui.YzShape.prowControl, clip = false,
                ambientColor = c.primary.copy(
                    alpha = if (focused) dev.yingzhou.app.ui.YzAlpha.glow else .14f),
                spotColor = c.primary.copy(
                    alpha = if (focused) dev.yingzhou.app.ui.YzAlpha.glow else .10f))
            .clip(dev.yingzhou.app.ui.YzShape.prowControl)
            .background(dev.yingzhou.app.ui.yzQuietBrush(
                c.surfaceContainerHigh, c.surfaceContainer))
            .border(if (focused) 2.dp else 1.dp,
                if (focused) Brush.linearGradient(listOf(c.primary, c.tertiary))
                else dev.yingzhou.app.ui.yzEdgeBrush(
                    dev.yingzhou.app.ui.LocalThemeDark.current, c.primary,
                    c.outlineVariant),
                dev.yingzhou.app.ui.YzShape.prowControl),
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = c.onSurface),
        cursorBrush = SolidColor(c.primary),
        keyboardOptions = KeyboardOptions(
            imeAction = ImeAction.Search),
        decorationBox = { input ->
            Row(Modifier.fillMaxWidth()
                .heightIn(min = dev.yingzhou.app.ui.YzIcon.touch)
                .padding(start = dev.yingzhou.app.ui.YzSpace.rowGap),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(34.dp)
                    .clip(dev.yingzhou.app.ui.YzShape.prowBadge)
                    .background(if (focused) c.primaryContainer.copy(alpha = .85f)
                        else c.surfaceContainerHigh.copy(alpha = .55f)),
                    contentAlignment = Alignment.Center) {
                    dev.yingzhou.app.ui.SvgIcon("search", null, Modifier.size(18.dp),
                        tint = if (focused) c.primary else c.onSurfaceVariant)
                }
                Spacer(Modifier.width(dev.yingzhou.app.ui.YzSpace.chipGap))
                Box(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    if (query.isEmpty()) Text("搜索设置，如 弹幕、接口、主题、备份",
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.onSurfaceVariant, maxLines = 1)
                    input()
                }
                if (query.isNotBlank()) dev.yingzhou.app.ui.YzIconButton(
                    "close", "清空搜索", onClick = { onQuery("") })
            }
        },
    )
}
