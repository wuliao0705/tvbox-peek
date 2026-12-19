package dev.yingzhou.app.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.convenience.SmartHit
import dev.yingzhou.app.convenience.SmartImport
import dev.yingzhou.app.convenience.SmartKind
import dev.yingzhou.app.music.MusicStore
import dev.yingzhou.app.player.DanmakuConfigStore
import dev.yingzhou.app.plugin.PluginRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// 作者：无聊
// 快捷导入（2026-12-18 自便捷功能页迁入工具与插件）：粘贴/剪贴板自动识别导入。

@Composable
internal fun QuickImportSection(
    onInterfaces: (String) -> Unit,
) {
    var message by remember { mutableStateOf("") }
    val onMessage: (String) -> Unit = { message = it }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<SmartHit>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }

    fun act(hit: SmartHit) {
        when (hit.kind) {
            SmartKind.DANMAKU_API -> {
                val saved = DanmakuConfigStore(context).upsert("", hit.payload)
                onMessage(if (saved != null) "弹幕服务已保存并启用：${saved.name}" else "弹幕地址不合法")
            }
            SmartKind.MUSIC_SCRIPT -> {
                MusicStore(context).import(hit.payload, "clipboard.js")
                    .onSuccess { onMessage("音源已导入：${it.meta.name}") }
                    .onFailure { onMessage(dev.yingzhou.app.diagnostics.HumanError.sanitize(it.message, "音源导入失败")) }
            }
            SmartKind.MUSIC_LINK -> {
                busy = true
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching { PluginRuntime.httpGet(hit.payload) }
                    }
                    result.onSuccess { script ->
                        MusicStore(context).import(script, hit.payload.substringAfterLast('/'))
                            .onSuccess { onMessage("音源已导入：${it.meta.name}") }
                            .onFailure { onMessage(dev.yingzhou.app.diagnostics.HumanError.sanitize(it.message, "音源导入失败")) }
                    }.onFailure { onMessage("下载音源失败：" + dev.yingzhou.app.diagnostics.HumanError.sanitize(it.message, "请检查链接与网络")) }
                    busy = false
                }
            }
            SmartKind.BACKUP -> {
                val bundle = dev.yingzhou.app.data.DataBackup.parse(hit.payload)
                if (bundle == null) onMessage("备份格式不正确")
                else {
                    bundle.history.forEach { AppGraph.library.upsertHistory(it) }
                    bundle.favorites.forEach { AppGraph.library.addFavorite(it) }
                    onMessage("已恢复：历史 ${bundle.history.size} 条 · 收藏 ${bundle.favorites.size} 条")
                }
            }
            SmartKind.INTERFACE, SmartKind.LIVE_SOURCE -> onInterfaces(hit.payload)
            SmartKind.BOOK_SOURCE -> {
                // 直达 Archive 书源库，不再复制剪贴板绕旧阅读页；
                // 已有源仅导入版更新才覆盖，用户开关/排序保留。
                busy = true
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            dev.yingzhou.app.reader.ArchiveDefaultSources
                                .importJson(hit.payload, allowUpdate = true)
                        }
                    }
                    result.onSuccess { r ->
                        onMessage(when {
                            r.total == 0 -> "书源 JSON 解析失败，未导入"
                            r.added + r.updated == 0 -> "书源已存在且不比本地新，跳过 ${r.skipped} 个"
                            else -> "书源已导入阅读：新增 ${r.added} · 更新 ${r.updated} · 跳过 ${r.skipped}"
                        })
                    }.onFailure { onMessage("书源导入失败：" + dev.yingzhou.app.diagnostics.HumanError.sanitize(it.message, "请确认是书源 JSON")) }
                    busy = false
                }
            }
            SmartKind.MAGNET, SmartKind.VIDEO_LINK, SmartKind.CLOUD_SHARE, SmartKind.TG_CHANNEL -> {
                clipboard.setText(AnnotatedString(hit.payload))
                onMessage("已复制链接，去推送播放/网盘/TG 频道粘贴使用")
            }
            SmartKind.UNKNOWN -> onMessage("未识别出可导入内容")
        }
    }

    SettingsSection("快捷导入",
        description = "粘贴或读剪贴板，自动识别接口/直播/书源/音源/弹幕/磁力/网盘/备份") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (message.isNotBlank()) Text(message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary)
            OutlinedTextField(text, { text = it }, label = { Text("粘贴链接或整段文本") },
                minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { hits = SmartImport.recognize(text) },
                    enabled = text.isNotBlank(), modifier = Modifier.weight(1f)) { Text("识别") }
                OutlinedButton(onClick = {
                    val clip = clipboard.getText()?.text.orEmpty()
                    if (clip.isBlank()) onMessage("剪贴板是空的")
                    else { text = clip; hits = SmartImport.recognize(clip) }
                }, modifier = Modifier.weight(1f)) { Text("读剪贴板识别") }
            }
            hits.forEach { hit ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(hit.kind.label, style = MaterialTheme.typography.bodyLarge)
                        Text(hit.payload.take(80), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                        if (hit.note.isNotBlank()) Text(hit.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary)
                    }
                    Button(onClick = { act(hit) }, enabled = !busy) { Text("导入") }
                }
            }
        }
    }
}
