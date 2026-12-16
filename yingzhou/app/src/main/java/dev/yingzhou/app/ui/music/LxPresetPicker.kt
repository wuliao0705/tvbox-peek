package dev.yingzhou.app.ui.music

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.music.LxPresetProbe
import dev.yingzhou.app.music.LxSourcePresets
import dev.yingzhou.app.music.MusicStore
import dev.yingzhou.app.plugin.PluginRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// 作者：无聊
// 洛雪音源可选预置选择器：音乐专区音源页 + 更多区块音乐音源共用。
// 点「导入」按原始链接下载，失败自动依次换加速链接；点「加速导入」反之。
// 只下载用户点选的那一条，不批量导入；可用性以上游每日检测与真机为准。

@Composable
fun LxPresetPicker(
    store: MusicStore,
    onMessage: (String) -> Unit,
    onChanged: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busySlug by remember { mutableStateOf("") }
    var probingSlug by remember { mutableStateOf("") }
    val probeResults = remember { mutableStateMapOf<String, String>() }
    var expanded by remember { mutableStateOf(false) }

    fun probePreset(preset: LxSourcePresets.Preset) {
        if (probingSlug.isNotBlank()) return
        probingSlug = preset.slug
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { LxPresetProbe.probe(preset) }
                    .getOrElse { LxPresetProbe.Result(false, "探活失败：${it.message ?: "请求失败"}") }
            }
            probeResults[preset.slug] = result.message
            probingSlug = ""
        }
    }

    fun importPreset(preset: LxSourcePresets.Preset, preferMirror: Boolean) {
        if (busySlug.isNotBlank()) return
        busySlug = preset.slug
        scope.launch {
            var lastError = ""
            var imported = false
            for (url in preset.candidates(preferMirror)) {
                val script = withContext(Dispatchers.IO) {
                    runCatching { PluginRuntime.httpGet(url) }
                        .onFailure { lastError = it.message ?: it.javaClass.simpleName }
                        .getOrNull()
                }
                if (script.isNullOrBlank()) continue
                val result = store.import(script, "${preset.slug}.js")
                if (result.isSuccess) {
                    onMessage("已导入洛雪音源 ${result.getOrThrow().meta.name}")
                    onChanged()
                    imported = true
                    break
                }
                lastError = result.exceptionOrNull()?.message ?: "导入失败"
                // 脚本下到了但解析不过，换链接也是同一份脚本，不再重试。
                break
            }
            if (!imported) onMessage("导入 ${preset.name} 失败：$lastError（可换加速导入或稍后再试）")
            busySlug = ""
        }
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text("洛雪音源预置（${LxSourcePresets.valid().size} 条可选）",
                style = MaterialTheme.typography.labelLarge)
            Text("整理自 awaw.cc 洛雪音乐源页；点选才下载导入，原始链接失败自动换加速链接。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        OutlinedButton(onClick = { expanded = !expanded }) {
            Text(if (expanded) "收起" else "展开选择")
        }
    }
    if (expanded) {
        LxSourcePresets.valid().forEach { preset ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(preset.name, style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(preset.note, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    probeResults[preset.slug]?.let { result ->
                        Text(result, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary)
                    }
                }
                OutlinedButton(
                    onClick = { probePreset(preset) },
                    enabled = probingSlug.isBlank(),
                ) { Text(if (probingSlug == preset.slug) "探活中" else "探活") }
                OutlinedButton(
                    onClick = { importPreset(preset, preferMirror = true) },
                    enabled = busySlug.isBlank(),
                ) { Text("加速导入") }
                Button(
                    onClick = { importPreset(preset, preferMirror = false) },
                    enabled = busySlug.isBlank(),
                ) { Text(if (busySlug == preset.slug) "导入中" else "导入") }
            }
        }
        OutlinedButton(onClick = {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW,
                    Uri.parse(LxSourcePresets.SOURCE_PAGE)))
            }.onFailure { onMessage("无法打开浏览器，请手动访问 awaw.cc/post/lx-music-source") }
        }, modifier = Modifier.fillMaxWidth()) { Text("打开音源页看可用性检测") }
    }
}
