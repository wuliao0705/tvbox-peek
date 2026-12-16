package dev.yingzhou.app.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.player.kernel.*
import dev.yingzhou.app.ui.SvgIcon

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaybackPreferencesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { KernelOptionsStore(context) }
    var options by remember { mutableStateOf(store.read()) }
    fun update(value: KernelOptions) { options = value; store.write(value) }
    Scaffold(containerColor = androidx.compose.ui.graphics.Color.Transparent,
        topBar = { TopAppBar(title = { Text("播放器设置", style = MaterialTheme.typography.titleLarge) },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            navigationIcon = {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    SvgIcon("arrow", "返回设置", Modifier.size(22.dp))
                }
            }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp).padding(top = 16.dp,
                bottom = 16.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Surface(color = MaterialTheme.colorScheme.surface, shape = androidx.compose.foundation.shape.RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Exo / Media3", style = MaterialTheme.typography.titleMedium)
                    Text("设置自动保存，对下一次播放生效。也可在播放页保存并立即应用。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            SettingsSection("解码策略", description = "遇到花屏或无法播放时，可尝试其他策略。") {
                Column(Modifier.selectableGroup()) {
                    DecoderMode.entries.forEachIndexed { index, mode ->
                        if (index > 0) SettingsDivider()
                        SettingsChoiceRow(mode.title, mode.detail, options.decoderMode == mode) {
                            update(options.copy(decoderMode = mode, hardwareDecoding = mode != DecoderMode.SOFTWARE))
                        }
                    }
                }
            }
            SettingsSection("网络缓冲", description = "根据当前网络选择起播速度与缓冲余量。") {
                Column(Modifier.selectableGroup()) {
                    BufferPreset.entries.forEachIndexed { index, preset ->
                        if (index > 0) SettingsDivider()
                        SettingsChoiceRow(preset.title, when (preset) {
                            BufferPreset.QUICK -> "更快开始播放，适合稳定网络"
                            BufferPreset.BALANCED -> "兼顾起播速度与连续播放"
                            BufferPreset.STABLE -> "预留更多缓冲，适合网络波动时使用"
                        }, options.buffer == preset) { update(options.copy(buffer = preset)) }
                    }
                }
            }
            val advancedStore = remember { dev.yingzhou.app.player.advanced.PlaybackAdvancedPreferences(context) }
            var advanced by remember { mutableStateOf(advancedStore.read()) }
            fun updateAdvanced(value: dev.yingzhou.app.player.advanced.PlaybackAdvancedOptions) {
                advanced = value; advancedStore.write(value)
            }
            SettingsSection("播放升级") {
                SettingsSwitchRow("失败自动换源", "播放失败时自动换线路重试，不用手动切换",
                    advanced.autoSwitchSource, { updateAdvanced(advanced.copy(autoSwitchSource = it)) },
                    icon = "refresh")
                SettingsDivider()
                SettingsSwitchRow("去除 m3u8 广告", "保守剔除异源短广告段，拿不准保留正片",
                    advanced.adFilter, { updateAdvanced(advanced.copy(adFilter = it)) },
                    icon = "eye-off")
                SettingsDivider()
                SettingsSwitchRow("后台播放", "切到后台继续播放，迷你播放器控制",
                    advanced.backgroundPlay, { updateAdvanced(advanced.copy(backgroundPlay = it)) },
                    icon = "headphones")
            }
            SettingsSection("声音与中断") {
                SettingsSwitchRow("音频焦点", "协调来电及其他应用音频，减少声音同时播放",
                    options.audioFocus, { update(options.copy(audioFocus = it)) }, icon = "play")
            }
            Text("字幕轨道、弹幕、倍速和屏幕显示在播放页的功能面板中调整。退出播放页会停止播放并保存进度。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp))
        }
    }
}
