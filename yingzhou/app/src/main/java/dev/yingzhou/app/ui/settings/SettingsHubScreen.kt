package dev.yingzhou.app.ui.settings

import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.diagnostics.AppLog

/** Product settings; development runtime/source-parameter page is intentionally no longer an entry. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsHubScreen(onInterfaces: () -> Unit,
    onPlaybackSettings: () -> Unit = {}, onLogs: () -> Unit = {},
    onHomeTheme: () -> Unit = {}, onLive: () -> Unit = {}, onCloudPan: () -> Unit = {},
    onTelegram: () -> Unit = {}, onPlugins: () -> Unit = {},
    onBlocks: () -> Unit = {}, onConvenience: () -> Unit = {},
    onMusic: () -> Unit = {}, onHtml: () -> Unit = {}) {
    val interfaces by AppGraph.content.subscriptions.state.collectAsState()
    val recording by AppLog.enabled.collectAsState()
    val context = LocalContext.current
    val orderStore = remember { SettingsOrderStore(context) }
    var order by remember { mutableStateOf(orderStore.read()) }
    var editingOrder by remember { mutableStateOf(false) }
    // 区块开关共 8 行，默认折叠成一行摘要，设置页不用滑过整屏开关才到底。
    var zonesExpanded by rememberSaveable { mutableStateOf(false) }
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
    Scaffold(containerColor = Color.Transparent, topBar = {
        dev.yingzhou.app.ui.YzPageHeader("设置", "来源、播放、外观与数据",
            Modifier.statusBarsPadding()) {
            TextButton(onClick = { editingOrder = !editingOrder },
                modifier = Modifier.heightIn(min = 48.dp)) {
                dev.yingzhou.app.ui.SvgIcon(if (editingOrder) "check" else "sort", null,
                    Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (editingOrder) "完成" else "排序")
            }
        }
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp,
                bottom = 16.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (editingOrder) {
                item(key = "order-editor") {
                    SettingsSection("我的界面排序", description = "上下移动区块，顺序立即保存") {
                        order.forEachIndexed { index, key ->
                            if (index > 0) SettingsDivider()
                            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                SettingsRowText(SettingsOrder.label(key), "", Modifier.weight(1f))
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
            }
            item(key = "quick-entries") {
                // 常用入口先行：两列网格，区块被隐藏时格子变「已隐藏·点开恢复」不消失。
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("常用", style = MaterialTheme.typography.titleMedium,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        QuickEntry("接口管理", "${interfaces.configs.size} 个配置", "interfaces",
                            Modifier.weight(1f), onInterfaces)
                        val liveSources = interfaces.configs.sumOf { config ->
                            config.sites.count {
                                it.kind == dev.yingzhou.app.subscription.AdapterKind.LIVE_M3U ||
                                    it.kind == dev.yingzhou.app.subscription.AdapterKind.LIVE_TXT
                            }
                        }
                        QuickEntry("直播", when {
                            !blockVisible("live") -> "已隐藏 · 点开恢复"
                            liveSources > 0 -> "$liveSources 个直播源 · 节目单"
                            else -> "还没有直播源 · 点开添加"
                        }, "live", Modifier.weight(1f), onLive)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        QuickEntry("音乐", if (blockVisible("music")) "榜单 · 歌单 · 歌词" else "已隐藏 · 点开恢复",
                            "headphones", Modifier.weight(1f), onMusic)
                        QuickEntry("HTML", if (blockVisible("html")) "自定义页 · 网盘" else "已隐藏 · 点开恢复",
                            "globe", Modifier.weight(1f), onHtml)
                    }
                }
            }
            items(order, key = { it }) { section ->
                when (section) {
                    "content" -> Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    SettingsSection("内容与来源") {
                        SettingsNavigationRow("接口管理",
                            if (interfaces.configs.isEmpty()) "添加地址或导入文件"
                            else "${interfaces.configs.size} 个配置 · 管理站点", onInterfaces, icon = "interfaces")
                        if (blockVisible("live")) {
                            SettingsDivider()
                            SettingsNavigationRow("直播专区", "直播源 · 分组 · 节目单 · 收藏与最近", onLive, icon = "live")
                        }
                        if (zoneVisible(dev.yingzhou.app.convenience.Zones.CLOUD_PAN)) {
                            SettingsDivider()
                            SettingsNavigationRow("网盘一键登录", "夸克/UC/百度/115 等十家 · 登录状态、测试与凭据分发", onCloudPan, icon = "cloud-sync")
                        }
                        if (zoneVisible(dev.yingzhou.app.convenience.Zones.TELEGRAM)) {
                            SettingsDivider()
                            SettingsNavigationRow("TG 频道", "公开频道免登录 · 粘贴链接刷视频直接播", onTelegram, icon = "send")
                        }
                        if (blockVisible("music")) {
                            SettingsDivider()
                            SettingsNavigationRow("音乐专区", "搜索 · 榜单 · 歌单 · 歌词 · 洛雪/MusicFree 音源", onMusic, icon = "headphones")
                        }
                        if (blockVisible("html")) {
                            SettingsDivider()
                            SettingsNavigationRow("HTML 专区", "自定义页面 · fm 桥 · 网盘登录播放", onHtml, icon = "globe")
                        }
                        SettingsDivider()
                        SettingsNavigationRow("更多区块", "音乐音源 · 弹幕聚合", onBlocks, icon = "layers")
                    }
                    SettingsSection("播放") {
                        SettingsNavigationRow("播放器设置", "解码、缓冲、去广告、自动换源与后台播放", onPlaybackSettings, icon = "equalizer")
                    }
                    TmdbSettingsSection()
                    SettingsSection("个性化与工具") {
                        SettingsNavigationRow("外观个性化", "主题、首页布局、区块显隐、底栏与字号", onHomeTheme, icon = "palette")
                        SettingsDivider()
                        SettingsNavigationRow("插件", "安装启用更新 · 沙箱运行 · 只描述取流", onPlugins, icon = "plug")
                        SettingsDivider()
                        SettingsNavigationRow("便捷功能", "区块编辑 · 快捷导入 · 弹幕API配置 · 文件管理 · 备份文件", onConvenience, icon = "touch")
                    }
                    }
                    "logs" -> SettingsSection("诊断") {
                        SettingsSwitchRow("日志记录",
                            if (recording) "已开启 · 自动隐藏凭据"
                            else "已关闭 · 记录请求与播放错误",
                            checked = recording, onCheckedChange = AppLog::setEnabled, icon = "logs")
                        SettingsDivider()
                        SettingsNavigationRow("日志查看", "筛选、导出或清空记录", onLogs, icon = "list")
                    }
                    "cache" -> AppCacheSection()
                    "backup" -> BackupSection()
                    "update" -> AboutUpdateSection(onLogs)
                }
            }
            item(key = "zones") {
                val hiddenZones = dev.yingzhou.app.ui.NavTabs.HIDEABLE.count { !blockVisible(it) } +
                    listOf(dev.yingzhou.app.convenience.Zones.TELEGRAM,
                        dev.yingzhou.app.convenience.Zones.CLOUD_PAN).count { !zoneVisible(it) }
                SettingsSection("区块显示与启用",
                    description = "关掉的区块从底栏隐藏，数据保留；首页与设置常驻，防把自己锁在外面") {
                    SettingsNavigationRow(
                        if (zonesExpanded) "收起区块开关" else "展开区块开关",
                        if (hiddenZones == 0) "全部区块显示中"
                        else "已隐藏 $hiddenZones 个区块 · 点开恢复",
                        onClick = { zonesExpanded = !zonesExpanded }, icon = "layers")
                    if (zonesExpanded) {
                    SettingsDivider()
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
            item(key = "version") {
                Text("映舟 " + dev.yingzhou.app.BuildConfig.VERSION_NAME,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

@Composable
private fun QuickEntry(title: String, subtitle: String, icon: String,
    modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(16.dp))
        .background(MaterialTheme.colorScheme.surfaceContainerLow)
        .clickable(onClick = onClick)
        .heightIn(min = 76.dp).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        dev.yingzhou.app.ui.SvgIcon(icon, null, Modifier.size(22.dp),
            tint = MaterialTheme.colorScheme.primary)
        Text(title, style = MaterialTheme.typography.titleSmall,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, maxLines = 1)
        Text(subtitle, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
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
            OutlinedButton(onClick = { importFile.launch(arrayOf("application/json", "text/plain", "*/*")) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("从备份文件恢复")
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
