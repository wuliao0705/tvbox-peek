package dev.yingzhou.app.ui.music

import android.content.Intent
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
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
// 洛雪音源可选预置选择器：音乐专区「我的」音源管理唯一入口。
// 点「导入」按原始链接下载，失败自动依次换加速链接；点「加速导入」反之。
// 只下载用户点选的那一条，不批量导入；可用性以上游每日检测与真机为准。

@Composable
fun LxPresetPicker(
    store: MusicStore,
    onMessage: (String) -> Unit,
    // 嵌入式入口（如区块页分段内）已有标题时可隐藏自带头部，隐藏时默认展开列表。
    showHeader: Boolean = true,
    // onChanged 保持末位供尾随 lambda。
    onChanged: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busySlug by remember { mutableStateOf("") }
    var probingSlug by remember { mutableStateOf("") }
    val probeResults = remember { mutableStateMapOf<String, String>() }
    var expanded by remember { mutableStateOf(!showHeader) }
    var selectedSlug by remember { mutableStateOf("") }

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
                // 解析+落盘走 IO，旧版下载后回主线程导大脚本卡 UI。
                val result = withContext(Dispatchers.IO) {
                    store.import(script, "${preset.slug}.js") }
                if (result.isSuccess) {
                    onMessage("已导入洛雪音源 ${result.getOrThrow().meta.name}")
                    onChanged()
                    imported = true
                    break
                }
                lastError = result.exceptionOrNull()?.message ?: "导入失败"
                // 原始链接可能返回 HTML/网关页（非脚本本体），继续试镜像。
                continue
            }
            if (!imported) onMessage("导入 ${preset.name} 失败：${dev.yingzhou.app.music.MusicErrorHumanizer.humanize(lastError)}（可换加速导入或稍后再试）")
            busySlug = ""
        }
    }

    if (showHeader) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text("洛雪音源预置（${LxSourcePresets.valid().size} 条可选）",
                style = MaterialTheme.typography.labelLarge, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Text("整理自 awaw.cc 洛雪音乐源页；点选才下载导入，原始链接失败自动换加速链接。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        dev.yingzhou.app.ui.YzChip(
            if (expanded) "收起" else "展开选择", selected = expanded,
            onClick = { expanded = !expanded })
    }
    if (expanded) {
        // 双列点选芯片 + 选中详情操作栏：17 条预置从逐行三按钮压到约 9 行芯片，
        // 名称单行省略、备注在详情区整行展示，文字永不被按钮挤压。
        val presets = LxSourcePresets.valid()
        val selected = presets.firstOrNull { it.slug == selectedSlug } ?: presets.firstOrNull()
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            presets.chunked(if (androidx.compose.ui.platform.LocalConfiguration
                .current.screenWidthDp >= 720) 3 else 2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    pair.forEach { preset ->
                        val isSelected = preset.slug == selected?.slug
                        Surface(onClick = { selectedSlug = preset.slug },
                            shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.control),
                            // 内页重设53：选中实心主色面 + ✓（见下方文案），
                            // 未选中静默玻璃；触控高 ≥48dp。
                            color = if (isSelected)
                                MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceContainerHigh
                                .copy(alpha = .55f),
                            contentColor = if (isSelected)
                                MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant
                                    .copy(alpha = .45f)),
                            modifier = Modifier.weight(1f).semantics { this.selected = isSelected }) {
                            Text(if (isSelected) "✓ ${preset.name}" else preset.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.SemiBold
                                    else FontWeight.Normal,
                                textAlign = TextAlign.Center, maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth()
                                    .heightIn(min = MUSIC_INNER_MIN_TOUCH_DP.dp)
                                    .padding(horizontal = 6.dp, vertical = 14.dp))
                        }
                    }
                    repeat((if (androidx.compose.ui.platform.LocalConfiguration
                        .current.screenWidthDp >= 720) 3 else 2) - pair.size) {
                        Spacer(Modifier.weight(1f)) }
                }
            }
        }
        selected?.let { preset ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${preset.name} · ${preset.note}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                probeResults[preset.slug]?.let { result ->
                    Text(result, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically) {
                    dev.yingzhou.app.ui.YzGhostButton(
                        if (probingSlug == preset.slug) "探活中" else "探活",
                        onClick = { probePreset(preset) },
                        enabled = probingSlug.isBlank())
                    dev.yingzhou.app.ui.YzTonalButton("加速导入",
                        onClick = { importPreset(preset, preferMirror = true) },
                        enabled = busySlug.isBlank())
                    Spacer(Modifier.width(6.dp))
                    dev.yingzhou.app.ui.YzPrimaryButton(
                        if (busySlug == preset.slug) "导入中" else "导入",
                        onClick = { importPreset(preset, preferMirror = false) },
                        enabled = busySlug.isBlank())
                }
            }
        }
        dev.yingzhou.app.ui.YzTonalButton("打开音源页看可用性检测", onClick = {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW,
                    Uri.parse(LxSourcePresets.SOURCE_PAGE)))
            }.onFailure { onMessage("无法打开浏览器，请手动访问 awaw.cc/post/lx-music-source") }
        }, modifier = Modifier.fillMaxWidth())
    }
}
