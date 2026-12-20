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
    val advancedStore = remember { dev.yingzhou.app.player.advanced.PlaybackAdvancedPreferences(context) }
    var advanced by remember { mutableStateOf(advancedStore.read()) }
    fun updateAdvanced(value: dev.yingzhou.app.player.advanced.PlaybackAdvancedOptions) {
        advanced = value; advancedStore.write(value)
    }
    // 观看历史上限（默认 500，可选 200/300/500）：改小当场裁最旧记录。
    var historyCap by remember { mutableStateOf(dev.yingzhou.app.AppGraph.library.historyCap()) }
    // 全局默认倍速（学 MyDouyin）：播放页倍速本就持久化，设置页给入口，
    // 不用先进一集才能改；与播放页共用 PlaybackUiPreferences 同一份值。
    val speedPrefs = remember { dev.yingzhou.app.player.PlaybackUiPreferences(context) }
    var defaultSpeed by remember { mutableFloatStateOf(speedPrefs.normalSpeed) }
    var confirmingReset by remember { mutableStateOf(false) }
    var appliedNote by remember { mutableStateOf("") }
    // 功能设计升级（37H）：场景预设一次套用解码+缓冲+升级开关（批量操作），
    // 不动字幕/镜像等播放页细项；当前组合与预设一致时芯片标选中。
    fun applyPreset(name: String, decoder: DecoderMode, buffer: BufferPreset) {
        update(options.copy(decoderMode = decoder, hardwareDecoding = decoder != DecoderMode.SOFTWARE,
            buffer = buffer))
        updateAdvanced(advanced.copy(autoSwitchSource = true, adFilter = true))
        appliedNote = "已套用「$name」，对下一次播放生效"
    }
    val presets = listOf(
        Triple("均衡推荐", DecoderMode.AUTO, BufferPreset.BALANCED),
        Triple("弱网稳定", DecoderMode.AUTO, BufferPreset.STABLE),
        Triple("快速起播", DecoderMode.HARDWARE, BufferPreset.QUICK),
    )
    val switchesOn = listOf(advanced.autoSwitchSource, advanced.adFilter,
        advanced.backgroundPlay, options.audioFocus).count { it }
    Scaffold(containerColor = androidx.compose.ui.graphics.Color.Transparent,
        topBar = {
            dev.yingzhou.app.ui.appearance.ZoneSubHeader(
                title = "播放器设置", subtitle = "解码、缓冲、去广告、自动换源与后台播放", eyebrow = "设置", onBack = onBack)
        }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
            .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page).padding(top = 14.dp,
                bottom = 24.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Surface(color = MaterialTheme.colorScheme.surface, shape = androidx.compose.foundation.shape.RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        when (options.preferredKernel) {
                            "ijk" -> "IJKPlayer 内核"
                            "mpv" -> "MPV 内核"
                            else -> "Exo / Media3 内核"
                        }, style = MaterialTheme.typography.titleMedium)
                    // 状态一目了然：当前解码/缓冲/开关数一行看清，不用逐节翻。
                    Text("当前：${options.decoderMode.title} · ${options.buffer.title} · 升级开关已开 $switchesOn/4",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary)
                    Text("设置自动保存，对下一次播放生效。也可在播放页保存并立即应用。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("场景预设（一次套用解码、缓冲、自动换源与去广告）",
                        style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        presets.forEach { (name, decoder, buffer) ->
                            dev.yingzhou.app.ui.YzChip(name,
                                selected = options.decoderMode == decoder && options.buffer == buffer &&
                                    advanced.autoSwitchSource && advanced.adFilter,
                                onClick = { applyPreset(name, decoder, buffer) })
                        }
                    }
                    if (appliedNote.isNotBlank()) Row(
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(appliedNote, Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary)
                        TextButton(onClick = { appliedNote = "" }) { Text("关闭") }
                    }
                }
            }
            SettingsSection("播放内核", description = "Exo 为默认；IJK/MPV 兼容更多格式，加载或播放失败自动回退 Exo。对下一次播放生效。杜比音轨（AC3/EAC3）在 Exo 无声时会自动切 IJK 一次；直播自动用小缓冲从直播边缘起播。") {
                Column(Modifier.selectableGroup()) {
                    KernelRegistry.capabilities(context).forEachIndexed { index, cap ->
                        if (index > 0) SettingsDivider()
                        SettingsChoiceRow(cap.title,
                            if (cap.available) cap.detail else "当前设备不可用，将自动使用 Exo",
                            options.preferredKernel == cap.id) {
                            if (cap.available) update(options.copy(preferredKernel = cap.id))
                        }
                    }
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
            SettingsSection("观看历史", description = "保留最近多少条观看记录（续播进度随记录保存）。改小会当场删掉最旧的记录。") {
                Column(Modifier.selectableGroup()) {
                    dev.yingzhou.app.data.LibraryStore.HISTORY_CAP_OPTIONS.forEachIndexed { index, cap ->
                        if (index > 0) SettingsDivider()
                        SettingsChoiceRow("$cap 条", when (cap) {
                            500 -> "默认，保留最多"
                            300 -> "适中"
                            else -> "更省存储"
                        }, historyCap == cap) {
                            historyCap = cap
                            dev.yingzhou.app.AppGraph.library.setHistoryCap(cap)
                        }
                    }
                }
            }
            SettingsSection("声音与中断") {
                SettingsSwitchRow("音频焦点", "协调来电及其他应用音频，减少声音同时播放",
                    options.audioFocus, { update(options.copy(audioFocus = it)) }, icon = "play")
            }
            SettingsSection("响度均衡", description = "小声片源自动抬增益并限幅防爆音（Exo 内核生效，IJK/MPV 暂不套用）。对下一次播放生效。") {
                Column(Modifier.selectableGroup()) {
                    LoudnessLevel.entries.forEachIndexed { index, level ->
                        if (index > 0) SettingsDivider()
                        SettingsChoiceRow(level.title, level.detail, options.loudness == level) {
                            update(options.copy(loudness = level))
                        }
                    }
                }
            }
            SettingsSection("默认倍速", description = "进播放页的起始倍速，与播放页倍速菜单共用同一设置。") {
                Column(Modifier.selectableGroup()) {
                    listOf(0.75f, 1f, 1.25f, 1.5f, 2f).forEachIndexed { index, speed ->
                        if (index > 0) SettingsDivider()
                        SettingsChoiceRow(dev.yingzhou.app.player.PlaybackSpeedRules.label(speed),
                            if (speed == 1f) "原速（默认）" else "进播放页自动按此倍速",
                            defaultSpeed == speed) {
                            defaultSpeed = speed; speedPrefs.normalSpeed = speed
                        }
                    }
                }
            }
            // 恢复默认是三级文字键 + 确认，不与日常开关同级。
            TextButton(onClick = { confirmingReset = true }) {
                Text("恢复播放默认设置", color = MaterialTheme.colorScheme.error)
            }
            Text("字幕轨道、弹幕、倍速和屏幕显示在播放页的功能面板中调整。退出播放页会停止播放并保存进度。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp))
        }
    }
    if (confirmingReset) AlertDialog(onDismissRequest = { confirmingReset = false },
        title = { Text("恢复播放默认？") },
        text = { Text("解码回到自动选择、缓冲回到均衡，自动换源与去广告打开，后台播放关闭，音频焦点打开。字幕、弹幕等播放页细项不受影响。") },
        confirmButton = { TextButton(onClick = {
            confirmingReset = false
            update(KernelOptions())
            updateAdvanced(advanced.copy(autoSwitchSource = true, adFilter = true,
                backgroundPlay = false))
            appliedNote = "已恢复播放默认设置"
        }) { Text("确认恢复", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmingReset = false }) { Text("取消") } })
}
