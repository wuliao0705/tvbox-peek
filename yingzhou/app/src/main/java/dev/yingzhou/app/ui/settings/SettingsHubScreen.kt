package dev.yingzhou.app.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.diagnostics.AppLog

/** Product settings; development runtime/source-parameter page is intentionally no longer an entry. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsHubScreen(onInterfaces: () -> Unit, onCustomSources: () -> Unit = {}, onDiagnostics: () -> Unit = {},
    onPlaybackSettings: () -> Unit = {}, onAppearance: () -> Unit = {}, onLogs: () -> Unit = {},
    onHomeTheme: () -> Unit = {}) {
    val interfaces by AppGraph.content.subscriptions.state.collectAsState()
    val recording by AppLog.enabled.collectAsState()
    Scaffold(containerColor = Color.Transparent, topBar = {
        TopAppBar(title = { Text("设置", style = MaterialTheme.typography.titleLarge) },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent,
                scrolledContainerColor = Color.Transparent))
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp,
                bottom = 16.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "content") {
                SettingsSection("") {
                    SettingsNavigationRow("接口管理",
                        if (interfaces.configs.isEmpty()) "添加地址或导入文件"
                        else "${interfaces.configs.size} 个配置 · 管理站点", onInterfaces)
                    SettingsNavigationRow("播放器设置", "解码、缓冲与音频焦点", onPlaybackSettings)
                    SettingsNavigationRow("外观个性化", "主题、壁纸、字号与首页布局", onHomeTheme)
                }
            }
            item(key = "logs") {
                SettingsSection("") {
                    SettingsSwitchRow("日志记录",
                        if (recording) "已开启 · 自动隐藏凭据"
                        else "已关闭 · 记录请求与播放错误",
                        checked = recording, onCheckedChange = AppLog::setEnabled, icon = "list")
                    SettingsNavigationRow("日志查看", "筛选、导出或清空记录", onLogs, icon = "history")
                }
            }
            item(key = "cache") { AppCacheSection() }
            item(key = "update") {
                val context = androidx.compose.ui.platform.LocalContext.current
                fun open(url: String) {
                    runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
                }
                SettingsSection("") {
                    SettingsNavigationRow("检查更新", "GitHub 云端构建 · 最新 APK 在 Actions 产物",
                        { open("https://github.com/wuliao0705/tvbox-peek/actions") })
                    SettingsNavigationRow("更新发布页", "Releases 下载与更新说明",
                        { open("https://github.com/wuliao0705/tvbox-peek/releases") })
                }
            }
            item(key = "version") {
                Text("映舟 " + dev.yingzhou.app.BuildConfig.VERSION_NAME,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 4.dp).background(
                        dev.yingzhou.app.ui.appearance.pageAppearanceColor(true, MaterialTheme.colorScheme.surface),
                        MaterialTheme.shapes.small).padding(horizontal = 10.dp, vertical = 5.dp))
            }
        }
    }
}
