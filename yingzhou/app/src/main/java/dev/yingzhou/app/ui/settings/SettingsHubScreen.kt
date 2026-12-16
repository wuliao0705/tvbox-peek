package dev.yingzhou.app.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.diagnostics.AppLog

/** Product settings; development runtime/source-parameter page is intentionally no longer an entry. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsHubScreen(onInterfaces: () -> Unit, onCustomSources: () -> Unit = {}, onDiagnostics: () -> Unit = {},
    onPlaybackSettings: () -> Unit = {}, onAppearance: () -> Unit = {}, onLogs: () -> Unit = {},
    onHomeTheme: () -> Unit = {}, onLive: () -> Unit = {}, onCloudPan: () -> Unit = {},
    onTelegram: () -> Unit = {}, onPlugins: () -> Unit = {},
    onThemeMaker: () -> Unit = {}, onBlocks: () -> Unit = {}, onConvenience: () -> Unit = {},
    onMusic: () -> Unit = {}) {
    val interfaces by AppGraph.content.subscriptions.state.collectAsState()
    val recording by AppLog.enabled.collectAsState()
    val context = LocalContext.current
    val orderStore = remember { SettingsOrderStore(context) }
    var order by remember { mutableStateOf(orderStore.read()) }
    var editingOrder by remember { mutableStateOf(false) }
    val zoneStore = remember { dev.yingzhou.app.convenience.ZoneVisibilityStore(context) }
    var zoneTick by remember { mutableIntStateOf(0) }
    fun zoneVisible(zone: String) = zoneTick.let { zoneStore.visible(zone) }
    Scaffold(containerColor = Color.Transparent, topBar = {
        dev.yingzhou.app.ui.YzPageHeader("设置", "来源、播放、外观与数据",
            Modifier.statusBarsPadding()) {
            TextButton(onClick = { editingOrder = !editingOrder },
                modifier = Modifier.heightIn(min = 48.dp)) {
                dev.yingzhou.app.ui.SvgIcon(if (editingOrder) "check" else "sort", null,
                    Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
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
                                    dev.yingzhou.app.ui.SvgIcon("up", "上移", Modifier.size(20.dp))
                                }
                                IconButton(onClick = {
                                    order = SettingsOrder.move(order, key, 1); orderStore.write(order)
                                }, enabled = index < order.lastIndex, modifier = Modifier.size(48.dp)) {
                                    dev.yingzhou.app.ui.SvgIcon("down", "下移", Modifier.size(20.dp))
                                }
                            }
                        }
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
                        if (zoneVisible(dev.yingzhou.app.convenience.Zones.LIVE)) {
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
                        SettingsDivider()
                        SettingsNavigationRow("音乐专区", "搜索 · 榜单 · 歌单 · 歌词 · 洛雪/MusicFree 音源", onMusic, icon = "headphones")
                        SettingsDivider()
                        SettingsNavigationRow("更多区块", "音乐音源 · 公众号视频 · B站抖音订阅 · 追剧日历 · 自愈探活", onBlocks, icon = "layers")
                    }
                    SettingsSection("播放") {
                        SettingsNavigationRow("播放器设置", "解码、缓冲、去广告、自动换源与后台播放", onPlaybackSettings, icon = "equalizer")
                    }
                    SettingsSection("个性化与工具") {
                        SettingsNavigationRow("外观个性化", "主题、强调色、液态玻璃、壁纸与字号", onHomeTheme, icon = "palette")
                        SettingsDivider()
                        SettingsNavigationRow("主题制作", "可视化调色布局 · 实时预览 · 导出导入", onThemeMaker, icon = "edit")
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
                    "update" -> SettingsSection("更新") {
                        fun open(url: String) {
                            runCatching { context.startActivity(android.content.Intent(
                                android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
                        }
                        SettingsNavigationRow("检查更新", "GitHub 云端构建 · 最新 APK 在 Actions 产物",
                            { open("https://github.com/wuliao0705/tvbox-peek/actions") }, icon = "refresh")
                        SettingsDivider()
                        SettingsNavigationRow("更新发布页", "Releases 下载与更新说明",
                            { open("https://github.com/wuliao0705/tvbox-peek/releases") }, icon = "download")
                    }
                }
            }
            item(key = "zones") {
                SettingsSection("专区显示", description = "隐藏后入口不再出现，数据保留；随时打开恢复") {
                    dev.yingzhou.app.convenience.Zones.ALL.forEachIndexed { index, (zone, label) ->
                        if (index > 0) SettingsDivider()
                        SettingsSwitchRow(label,
                            if (zoneVisible(zone)) "显示中" else "已隐藏",
                            checked = zoneVisible(zone),
                            onCheckedChange = { zoneStore.setVisible(zone, it); zoneTick++ },
                            icon = when (zone) {
                                dev.yingzhou.app.convenience.Zones.LIVE -> "live"
                                dev.yingzhou.app.convenience.Zones.MUSIC -> "headphones"
                                dev.yingzhou.app.convenience.Zones.TELEGRAM -> "send"
                                else -> "cloud-sync"
                            })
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

/** 数据备份：历史/收藏导出 JSON 复制保存，粘贴恢复合并；不含任何凭据。 */
@Composable
private fun BackupSection() {
    val clipboard = LocalClipboardManager.current
    var importText by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    SettingsSection("数据备份", description = "历史、收藏与追剧进度；不含网盘凭据") {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            FilledTonalButton(onClick = {
                val text = dev.yingzhou.app.data.DataBackup.export(
                    AppGraph.library.history(), AppGraph.library.favorites(),
                    System.currentTimeMillis())
                clipboard.setText(AnnotatedString(text))
                message = "备份已复制到剪贴板（历史 ${AppGraph.library.history().size} 条 · " +
                    "收藏 ${AppGraph.library.favorites().size} 条），请粘贴保存到安全位置"
            }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("导出备份到剪贴板")
            }
            OutlinedTextField(value = importText, onValueChange = { importText = it },
                label = { Text("粘贴备份 JSON 恢复") }, minLines = 2, maxLines = 5,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = {
                val bundle = dev.yingzhou.app.data.DataBackup.parse(importText)
                message = if (bundle == null) "备份格式不正确，请确认粘贴的是映舟导出的 JSON"
                else {
                    bundle.history.forEach { AppGraph.library.upsertHistory(it) }
                    bundle.favorites.forEach { AppGraph.library.addFavorite(it) }
                    importText = ""
                    "已恢复：历史 ${bundle.history.size} 条 · 收藏 ${bundle.favorites.size} 条（与现有合并）"
                }
            }, enabled = importText.isNotBlank(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("恢复备份")
            }
            if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary)
        }
    }
}
