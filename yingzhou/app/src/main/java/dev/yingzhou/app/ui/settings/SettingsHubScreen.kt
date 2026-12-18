package dev.yingzhou.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.diagnostics.AppLog

/** 映舟·夜航：船头形——左上/右下大弧、另两角收尖，像船头劈开水面。 */
internal val NightBow = RoundedCornerShape(topStart = 38.dp, topEnd = 10.dp,
    bottomEnd = 38.dp, bottomStart = 10.dp)
internal val NightBowSmall = RoundedCornerShape(topStart = 18.dp, topEnd = 5.dp,
    bottomEnd = 18.dp, bottomStart = 5.dp)
internal val NightBowSmallMirror = RoundedCornerShape(topStart = 5.dp, topEnd = 18.dp,
    bottomEnd = 5.dp, bottomStart = 18.dp)
internal val NightBowMirror = RoundedCornerShape(topStart = 10.dp, topEnd = 38.dp,
    bottomEnd = 10.dp, bottomStart = 38.dp)

/** 水痕斜线：三道渐隐斜线压在卡面右下，不抢文字。 */
@Composable
internal fun NightWaterLines(modifier: Modifier = Modifier, color: Color) {
    Canvas(modifier) {
        for (i in 0..2) {
            val y = size.height * (0.35f + i * 0.28f)
            drawLine(color.copy(alpha = 0.20f - i * 0.05f),
                Offset(size.width * (0.18f + i * 0.16f), y),
                Offset(size.width, y - size.height * 0.30f), strokeWidth = 2.5f)
        }
    }
}

/**
 * 设置首屏只放六大分类（内容/播放/外观/工具/数据/关于）+ 搜索：
 * 每个功能只归一个分类、只出现一次，不再常用入口与列表重复堆叠；
 * 点分类进二级页，系统返回先回分类总览。分类目录见 SettingsCatalog。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsHubScreen(onInterfaces: () -> Unit,
    onPlaybackSettings: () -> Unit = {}, onLogs: () -> Unit = {},
    onHomeTheme: () -> Unit = {}, onLive: () -> Unit = {}, onCloudPan: () -> Unit = {},
    onTelegram: () -> Unit = {}, onPlugins: () -> Unit = {},
    onBlocks: () -> Unit = {}, onQuickImportInterfaces: (String) -> Unit = {},
    onMusic: () -> Unit = {}, onHtml: () -> Unit = {}) {
    val interfaces by AppGraph.content.subscriptions.state.collectAsState()
    val recording by AppLog.enabled.collectAsState()
    val context = LocalContext.current
    val orderStore = remember { SettingsOrderStore(context) }
    var order by remember { mutableStateOf(orderStore.read()) }
    var editingOrder by remember { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val zoneStore = remember { dev.yingzhou.app.convenience.ZoneVisibilityStore(context) }
    var zoneTick by remember { mutableIntStateOf(0) }
    fun zoneVisible(zone: String) = zoneTick.let { zoneStore.visible(zone) }
    // 根区块显隐以底栏 hiddenNav 为准（与外观页同一开关），旧存储双写同步。
    val appearance by dev.yingzhou.app.ui.appearance.AppearanceStore.get(context)
        .state.collectAsState()
    fun blockVisible(key: String) = key !in appearance.hiddenNav
    fun toggleBlock(key: String, shown: Boolean) {
        dev.yingzhou.app.ui.appearance.AppearanceStore.get(context).update { state ->
            state.copy(hiddenNav = if (shown) state.hiddenNav - key else state.hiddenNav + key)
        }
        zoneStore.setVisible(key, shown); zoneTick++
    }
    val hiddenZones = dev.yingzhou.app.ui.NavTabs.HIDEABLE.count { !blockVisible(it) } +
        listOf(dev.yingzhou.app.convenience.Zones.TELEGRAM,
            dev.yingzhou.app.convenience.Zones.CLOUD_PAN).count { !zoneVisible(it) }
    val liveSources = interfaces.configs.sumOf { config ->
        config.sites.count {
            it.kind == dev.yingzhou.app.subscription.AdapterKind.LIVE_M3U ||
                it.kind == dev.yingzhou.app.subscription.AdapterKind.LIVE_TXT
        }
    }
    fun openEntry(key: String) {
        when (key) {
            "interfaces" -> onInterfaces(); "live" -> onLive(); "cloudpan" -> onCloudPan()
            "telegram" -> onTelegram(); "music" -> onMusic(); "html" -> onHtml()
            "blocks" -> onBlocks(); "player" -> onPlaybackSettings()
            "appearance" -> onHomeTheme(); "plugins" -> onPlugins()
            "logs" -> onLogs()
            // 页内区块（TMDB/区块开关/缓存/备份/更新）跳到所属分类页查看。
            else -> { selected = SettingsCatalog.ENTRIES.firstOrNull { it.key == key }?.category
                query = "" }
        }
    }
    BackHandler(enabled = selected != null) { selected = null }
    val current = selected?.let { SettingsCatalog.category(it) }
    Scaffold(containerColor = Color.Transparent, topBar = {
        // 统一沉浸页头：氛围光晕由根层 PageAppearanceSurface 提供，
        // 这里不再自绘一层渐变；动作胶囊与各专区子页共用 ZoneHeaderPill。
        dev.yingzhou.app.ui.YzPageHeader(
            current?.title ?: "设置",
            current?.subtitle ?: "六大分类 · 搜索直达，不再一堆功能摊开",
            Modifier.statusBarsPadding(),
            eyebrow = if (current != null) "设置" else "") {
            dev.yingzhou.app.ui.appearance.ZoneHeaderPill(
                label = if (current != null) "返回" else if (editingOrder) "完成" else "排序",
                icon = if (current != null) "arrow" else if (editingOrder) "check" else "sort",
                onClick = { if (current != null) selected = null else editingOrder = !editingOrder })
        }
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = dev.yingzhou.app.ui.YzSpace.page, end = dev.yingzhou.app.ui.YzSpace.page, top = 14.dp,
                bottom = 24.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (current == null) {
                item(key = "search") {
                    OutlinedTextField(value = query, onValueChange = { query = it },
                        placeholder = { Text("搜索设置，如 弹幕、备份、主题、网盘") },
                        leadingIcon = { dev.yingzhou.app.ui.SvgIcon("search", null,
                            Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary) },
                        trailingIcon = if (query.isNotBlank()) ({
                            IconButton(onClick = { query = "" }, modifier = Modifier.size(48.dp)) {
                                dev.yingzhou.app.ui.SvgIcon("close", "清空搜索", Modifier.size(18.dp))
                            }
                        }) else null,
                        singleLine = true, shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card),
                        modifier = Modifier.fillMaxWidth())
                }
                if (query.isNotBlank()) {
                    val results = SettingsCatalog.search(query)
                    item(key = "search-results") {
                        if (results.isEmpty()) {
                            SettingsSection("没找到") {
                                Text("换个词试试，如「接口」「歌词」「缓存」；或清空搜索按分类找。",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp))
                            }
                        } else {
                            SettingsSection("搜索结果", description = "点一项直接打开，所属分类标在说明里") {
                                results.forEachIndexed { index, entry ->
                                    if (index > 0) SettingsDivider()
                                    SettingsNavigationRow(entry.title,
                                        "${SettingsCatalog.category(entry.category)?.title} · ${entry.subtitle}",
                                        onClick = { openEntry(entry.key) }, icon = entry.icon)
                                }
                            }
                        }
                    }
                } else if (editingOrder) {
                    item(key = "order-editor") {
                        SettingsSection("分类排序", description = "上下移动分类，顺序立即保存") {
                            order.forEachIndexed { index, key ->
                                if (index > 0) SettingsDivider()
                                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
                                    .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    SettingsRowText(SettingsOrder.label(key),
                                        SettingsCatalog.category(key)?.subtitle ?: "", Modifier.weight(1f))
                                    IconButton(onClick = {
                                        order = SettingsOrder.move(order, key, -1); orderStore.write(order)
                                    }, enabled = index > 0, modifier = Modifier.size(48.dp)) {
                                        dev.yingzhou.app.ui.SvgIcon("up", "上移${SettingsOrder.label(key)}", Modifier.size(22.dp))
                                    }
                                    IconButton(onClick = {
                                        order = SettingsOrder.move(order, key, 1); orderStore.write(order)
                                    }, enabled = index < order.lastIndex, modifier = Modifier.size(48.dp)) {
                                        dev.yingzhou.app.ui.SvgIcon("down", "下移${SettingsOrder.label(key)}", Modifier.size(22.dp))
                                    }
                                }
                            }
                        }
                    }
                } else {
                    items(order.chunked(2), key = { it.joinToString("-") }) { rowKeys ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            rowKeys.forEachIndexed { col, key ->
                                val category = SettingsCatalog.category(key) ?: return@forEachIndexed
                                // 错落：右列整列下沉 20dp，六磁贴不再横平竖直排队；
                                // 编号按用户排序后的真实位次（01–06）大字压卡面。
                                CategoryTile(category,
                                    index = order.indexOf(key) + 1,
                                    mirror = col == 1,
                                    status = when (key) {
                                    "content" -> if (interfaces.configs.isEmpty()) "还没有接口配置"
                                        else "${interfaces.configs.size} 个接口配置"
                                    "appearance" -> if (hiddenZones == 0) "全部区块显示中"
                                        else "已隐藏 $hiddenZones 个区块"
                                    "about" -> "映舟 " + dev.yingzhou.app.BuildConfig.VERSION_NAME
                                    else -> "${SettingsCatalog.entriesIn(key).size} 项"
                                }, modifier = Modifier.weight(1f)
                                    .padding(top = if (col == 1) 20.dp else 0.dp),
                                    onClick = { selected = key })
                            }
                            if (rowKeys.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    item(key = "version") {
                        Text("映舟 " + dev.yingzhou.app.BuildConfig.VERSION_NAME +
                            " · 找不到的功能用上方搜索",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            } else when (current.key) {
                "content" -> item(key = "cat-content") {
                    SettingsSection("内容与来源", description = "隐藏的区块入口仍在这里，点开即可恢复使用") {
                        SettingsNavigationRow("接口管理",
                            if (interfaces.configs.isEmpty()) "添加地址或导入文件"
                            else "${interfaces.configs.size} 个配置 · 管理站点", onInterfaces, icon = "interfaces")
                        SettingsDivider()
                        SettingsNavigationRow("直播专区",
                            (if (liveSources > 0) "$liveSources 个直播源 · " else "") +
                                "分组 · 节目单 · 收藏与最近" +
                                if (blockVisible("live")) "" else " · 已隐藏",
                            onLive, icon = "live")
                        SettingsDivider()
                        SettingsNavigationRow("网盘一键登录",
                            "夸克/UC/百度/115 等十家 · 登录状态、测试与凭据分发" +
                                if (zoneVisible(dev.yingzhou.app.convenience.Zones.CLOUD_PAN)) "" else " · 已隐藏",
                            onCloudPan, icon = "cloud-sync")
                        SettingsDivider()
                        SettingsNavigationRow("TG 频道",
                            "公开频道免登录 · 粘贴链接刷视频直接播" +
                                if (zoneVisible(dev.yingzhou.app.convenience.Zones.TELEGRAM)) "" else " · 已隐藏",
                            onTelegram, icon = "send")
                        SettingsDivider()
                        SettingsNavigationRow("音乐专区",
                            "搜索 · 榜单 · 歌单 · 歌词 · 洛雪/MusicFree 音源" +
                                if (blockVisible("music")) "" else " · 已隐藏",
                            onMusic, icon = "headphones")
                        SettingsDivider()
                        SettingsNavigationRow("HTML 专区",
                            "自定义页面 · fm 桥 · 网盘登录播放" +
                                if (blockVisible("html")) "" else " · 已隐藏",
                            onHtml, icon = "globe")
                        SettingsDivider()
                        SettingsNavigationRow("更多区块", "音乐音源", onBlocks, icon = "layers")
                    }
                }
                "playback" -> {
                    item(key = "cat-playback") {
                        SettingsSection("播放") {
                            SettingsNavigationRow("播放器设置",
                                "解码、缓冲、去广告、自动换源与后台播放",
                                onPlaybackSettings, icon = "equalizer")
                        }
                    }
                }
                "appearance" -> {
                    item(key = "cat-appearance") {
                        SettingsSection("外观") {
                            SettingsNavigationRow("外观个性化",
                                "主题、首页布局、底栏与字号", onHomeTheme, icon = "palette")
                        }
                    }
                    item(key = "cat-zones") {
                        SettingsSection("区块显示与启用",
                            description = "关掉的区块从底栏隐藏，数据保留；首页与设置常驻，防把自己锁在外面") {
                            dev.yingzhou.app.ui.NavTabs.HIDEABLE.forEachIndexed { index, key ->
                                if (index > 0) SettingsDivider()
                                SettingsSwitchRow(
                                    dev.yingzhou.app.ui.NavTabs.LABELS[key] ?: key,
                                    (dev.yingzhou.app.ui.NavTabs.DESCRIPTIONS[key] ?: "") +
                                        if (blockVisible(key)) " · 显示中" else " · 已隐藏",
                                    checked = blockVisible(key),
                                    onCheckedChange = { shown -> toggleBlock(key, shown) },
                                    icon = dev.yingzhou.app.ui.NavTabs.ICONS[key])
                            }
                            listOf(
                                dev.yingzhou.app.convenience.Zones.TELEGRAM to ("TG 频道" to "send"),
                                dev.yingzhou.app.convenience.Zones.CLOUD_PAN to ("网盘一键登录" to "cloud-sync"),
                            ).forEach { (zone, labelIcon) ->
                                SettingsDivider()
                                SettingsSwitchRow(labelIcon.first,
                                    if (zoneVisible(zone)) "入口显示中" else "入口已隐藏",
                                    checked = zoneVisible(zone),
                                    onCheckedChange = { shown ->
                                        zoneStore.setVisible(zone, shown); zoneTick++
                                    },
                                    icon = labelIcon.second)
                            }
                        }
                    }
                }
                "tools" -> {
                    item(key = "cat-tools") {
                        SettingsSection("工具与插件") {
                            SettingsNavigationRow("插件", "安装启用更新 · 沙箱运行 · 只描述取流",
                                onPlugins, icon = "plug")
                        }
                    }
                    item(key = "cat-quickimport") {
                        QuickImportSection(onQuickImportInterfaces, onBlocks)
                    }
                    // TMDB 与弹幕设置统一收在本页（2026-12-18），不再散落播放/内容分类。
                    item(key = "cat-tmdb") { TmdbSettingsSection() }
                    item(key = "cat-danmaku") {
                        var danmakuExpanded by rememberSaveable { mutableStateOf(true) }
                        var danmakuMessage by remember { mutableStateOf("") }
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (danmakuMessage.isNotBlank()) Text(danmakuMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary)
                            DanmakuSection(danmakuExpanded,
                                { danmakuExpanded = !danmakuExpanded }) { danmakuMessage = it }
                        }
                    }
                }
                "data" -> {
                    item(key = "cat-cache") { AppCacheSection() }
                    item(key = "cat-backup") { BackupSection() }
                }
                else -> {
                    item(key = "cat-update") { AboutUpdateSection(onLogs) }
                    item(key = "cat-logs") {
                        SettingsSection("诊断") {
                            SettingsSwitchRow("日志记录",
                                if (recording) "已开启 · 自动隐藏凭据"
                                else "已关闭 · 记录请求与播放错误",
                                checked = recording, onCheckedChange = AppLog::setEnabled, icon = "logs")
                            SettingsDivider()
                            SettingsNavigationRow("日志查看", "筛选、导出或清空记录", onLogs, icon = "list")
                        }
                    }
                }
            }
        }
    }
}

/**
 * 分类磁贴（夜航）：船头不对称圆角（左右列镜像）、编号大字水印、
 * 水痕斜线沉底、标题大字、状态收成底部胶囊。首屏一屏看完六类。
 */
@Composable
private fun CategoryTile(category: SettingsCategory, index: Int, mirror: Boolean,
    status: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = if (mirror) NightBowMirror else NightBow
    val c = MaterialTheme.colorScheme
    Box(modifier.clip(shape)
        .background(Brush.linearGradient(listOf(
            c.primaryContainer.copy(alpha = .42f),
            c.surfaceContainerLow.copy(alpha = .94f))))
        .border(1.dp, c.outlineVariant.copy(alpha = .45f), shape)
        .clickable(onClick = onClick)
        .heightIn(min = 168.dp)) {
        NightWaterLines(Modifier.fillMaxWidth().height(72.dp)
            .align(Alignment.BottomEnd), c.primary)
        Text(index.toString().padStart(2, '0'),
            style = MaterialTheme.typography.displayMedium.copy(
                fontSize = 52.sp, fontWeight = FontWeight.Black),
            color = c.primary.copy(alpha = .14f), maxLines = 1,
            modifier = Modifier.align(Alignment.TopEnd)
                .padding(end = 10.dp, top = 2.dp))
        Column(Modifier.fillMaxWidth().heightIn(min = 168.dp).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(46.dp).clip(if (mirror) NightBowSmall else NightBowSmallMirror)
                .background(c.primary.copy(alpha = .16f))
                .border(1.dp, c.primary.copy(alpha = .25f),
                    if (mirror) NightBowSmall else NightBowSmallMirror),
                contentAlignment = Alignment.Center) {
                dev.yingzhou.app.ui.SvgIcon(category.icon, null, Modifier.size(24.dp),
                    tint = c.primary)
            }
            Text(category.title,
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp),
                fontWeight = FontWeight.Black, maxLines = 1)
            Text(category.subtitle, style = MaterialTheme.typography.bodySmall,
                color = c.onSurfaceVariant, maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f))
            // 状态胶囊贴卡底：扫读落点统一，拇指点按区也压在下半卡。
            Box(Modifier.clip(RoundedCornerShape(999.dp))
                .background(c.primary.copy(alpha = .13f))
                .padding(horizontal = 10.dp, vertical = 5.dp)) {
                Text(status, style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold, color = c.primary,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
    }
}

/** 数据备份：历史/收藏/追剧进度导出 JSON（文件/分享/剪贴板），文件或粘贴恢复合并；不含任何凭据。书架与阅读进度走书架页「阅读备份与恢复」。 */
@Composable
private fun BackupSection() {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var importText by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    fun backupText() = dev.yingzhou.app.data.DataBackup.export(
        AppGraph.library.history(), AppGraph.library.favorites(),
        dev.yingzhou.app.follow.FollowStore(context).list(), System.currentTimeMillis())
    fun restore(text: String) {
        val bundle = dev.yingzhou.app.data.DataBackup.parse(text)
        message = if (bundle == null) "备份格式不正确，请确认是映舟导出的 JSON"
        else {
            val ok = runCatching {
                AppGraph.library.mergeImport(bundle.history, bundle.favorites)
            }.getOrDefault(false)
            if (!ok) {
                // 历史/收藏没落盘就停：不继续导入追剧、不清输入、不谎报未改动。
                "恢复未完成：历史与收藏未能保存，已保留你粘贴的内容，请重试"
            } else {
                val follows = runCatching {
                    dev.yingzhou.app.follow.FollowStore(context).importAll(bundle.follows)
                }.getOrDefault(-1)
                importText = ""
                if (follows >= 0)
                    "已恢复：历史 ${bundle.history.size} 条 · 收藏 ${bundle.favorites.size} 条 · 追剧 $follows 条（与现有合并）"
                else "历史与收藏已恢复，追剧进度未能导入，可重新恢复一次"
            }
        }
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
    SettingsSection("数据备份", description = "历史、收藏与追剧进度；不含网盘凭据。书架走书架页「阅读备份与恢复」") {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FilledTonalButton(onClick = {
                val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.ROOT)
                    .format(java.util.Date())
                exportFile.launch("yingzhou-backup-$stamp.json")
            }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("导出备份文件")
            }
            OutlinedButton(onClick = { importFile.launch(arrayOf("application/json", "text/plain", "*/*")) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("从备份文件恢复")
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = {
                    clipboard.setText(AnnotatedString(backupText()))
                    message = "备份已复制到剪贴板（历史 ${AppGraph.library.history().size} 条 · " +
                        "收藏 ${AppGraph.library.favorites().size} 条），请粘贴保存到安全位置"
                }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("复制到剪贴板") }
                OutlinedButton(onClick = {
                    runCatching {
                        context.startActivity(android.content.Intent.createChooser(
                            android.content.Intent(android.content.Intent.ACTION_SEND)
                                .setType("application/json")
                                .putExtra(android.content.Intent.EXTRA_SUBJECT, "映舟数据备份")
                                .putExtra(android.content.Intent.EXTRA_TEXT, backupText()),
                            "分享映舟备份"))
                    }.onFailure { message = dev.yingzhou.app.diagnostics.HumanError.describe(it, "分享失败") }
                }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("分享备份") }
            }
            OutlinedTextField(value = importText, onValueChange = { importText = it },
                label = { Text("或粘贴备份 JSON 恢复") }, minLines = 2, maxLines = 5,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = {
                    if (importText.length > dev.yingzhou.app.gapfix.BackupGuard.MAX_TEXT_CHARS)
                        message = "粘贴内容过大，请改用「从备份文件恢复」"
                    else restore(importText)
                },
                enabled = importText.isNotBlank(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("恢复粘贴的备份")
            }
            if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
}
