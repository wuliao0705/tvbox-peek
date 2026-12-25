package dev.yingzhou.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.player.kernel.*
import dev.yingzhou.app.ui.YzShape
import dev.yingzhou.app.ui.YzSpace
import dev.yingzhou.app.ui.YzWakeMark
import dev.yingzhou.app.ui.appearance.yzGlassCard
import dev.yingzhou.app.ui.yzSelectedEdgeBrush

/**
 * 播放器设置（优化13 重排）：设置页管全局默认，播放页功能面板管当前会话细项，
 * 两处共用同一份落盘值，不造冲突入口。本页改动自动保存、对下一次播放生效
 * （内核/解码/缓冲在内核构造期定型）；播放页里改可保存并立即应用。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    // 全局默认倍速：与播放页倍速菜单共用 PlaybackUiPreferences 同一份值。
    val speedPrefs = remember { dev.yingzhou.app.player.PlaybackUiPreferences(context) }
    var defaultSpeed by remember { mutableFloatStateOf(speedPrefs.normalSpeed) }
    var confirmingReset by remember { mutableStateOf(false) }
    // 起播与缓冲：预载三层（PreloadSettingsStore，预载协调器真消费）。
    val preloadStore = remember { dev.yingzhou.app.player.PreloadSettingsStore(context) }
    var preload by remember { mutableStateOf(preloadStore.read()) }
    fun updatePreload(value: dev.yingzhou.app.player.PreloadSettings) {
        preload = value; preloadStore.write(value)
    }
    // 播放界面样式（一式沉浸/二式页签）：独立键落盘，播放页下半区
    // 分支真消费；切样式只换呈现，不停播、不丢进度与选集。
    val interfaceStyleStore = remember {
        dev.yingzhou.app.ui.player.PlayerInterfaceStyleStore(context) }
    var interfaceStyle by remember { mutableStateOf(interfaceStyleStore.read()) }
    // 画面缩放与播放页功能面板同一份 PlaybackDisplayOptions.resizeMode。
    val displayStore = remember { dev.yingzhou.app.player.PlaybackDisplayPreferences(context) }
    var display by remember { mutableStateOf(displayStore.read()) }
    // 优化26-B：开启后台播放时顺势申请通知权限（此前从未申请，媒体通知被压）。
    var notificationRequestSignal by remember { mutableIntStateOf(0) }
    var appliedNote by remember { mutableStateOf("") }
    val upgradeOn = listOf(advanced.autoSwitchSource, advanced.adFilter,
        advanced.backgroundPlay).count { it }
    // 22轮6：所选内核当前设备不可用时，页眉明说实际回退 Exo，
    // 不再顶着不可用内核的名字冒充在用。capabilities 只算一次。
    val kernelCaps = remember(context) { KernelRegistry.capabilities(context) }
    val selectedCap = kernelCaps.firstOrNull { it.id == options.preferredKernel }
    val kernelTitle = when {
        KernelSelectionRules.isAuto(options.preferredKernel) -> "自动选核"
        selectedCap != null && !selectedCap.enabled ->
            "Exo / Media3（${selectedCap.title} 内核插件已停用，已回退）"
        selectedCap != null && !selectedCap.available ->
            "Exo / Media3（${selectedCap.title} 不可用，已回退）"
        options.preferredKernel == "ijk" -> "IJKPlayer"
        options.preferredKernel == "mpv" -> "MPV"
        else -> "Exo / Media3"
    }
    // 优化51：切换反馈就近弹 Snackbar——此前提示只写在顶部状态舱，
    // 滚到下方切内核/解码时完全看不见，用户判「切换不清晰」。
    val snackbarHost = remember { SnackbarHostState() }
    LaunchedEffect(appliedNote) {
        if (appliedNote.isNotBlank()) {
            snackbarHost.showSnackbar(appliedNote, duration = SnackbarDuration.Short)
            appliedNote = ""
        }
    }
    Scaffold(containerColor = Color.Transparent,
        snackbarHost = { dev.yingzhou.app.ui.YzSnackbarHost(snackbarHost,
            Modifier.padding(bottom = dev.yingzhou.app.ui.LocalBottomBarClearance.current)) },
        topBar = {
            SettingsSubPageHeader("播放源",
                "$kernelTitle · ${interfaceStyle.label}", onBack)
        }) { padding ->
        SettingsInnerPageFrame(Modifier.padding(padding)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = YzSpace.page).padding(top = SettingsVisualRules.PAGE_TOP_DP.dp,
                bottom = 16.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
            verticalArrangement = Arrangement.spacedBy(SettingsVisualRules.SECTION_GAP_DP.dp)) {

            // 2026-12-25 预览收口：删当前组合大头卡、场景预设三卡、
            // 内核大卡与样式大卡。紧凑分段 + 右侧值，切内核出专属区。
            SettingsSection("播放内核",
                description = "自动选核、失败换下一个；下次播放生效。") {
                val kernelOptions = listOf("自动") + kernelCaps.map { if (it.id == "exo") "Media3" else it.title }
                val kernelIds = listOf(KernelSelectionRules.AUTO) + kernelCaps.map { it.id }
                SettingsSegmented(
                    options = kernelOptions,
                    selectedIndex = kernelIds.indexOf(options.preferredKernel)
                        .coerceAtLeast(0),
                    enabled = listOf(true) + kernelCaps.map { it.usable },
                ) { index ->
                    val id = kernelIds[index]
                    if (options.preferredKernel != id) {
                        update(options.copy(preferredKernel = id))
                        appliedNote = if (KernelSelectionRules.isAuto(id))
                            "已切换为自动选核，对下一次播放生效"
                        else "内核已切换为 ${kernelOptions[index]}，对下一次播放生效"
                    }
                }
                val unusable = kernelCaps.filter { !it.usable }
                if (unusable.isNotEmpty()) Text(
                    unusable.joinToString("；") { cap ->
                        if (!cap.enabled) "${cap.title} 内核插件已停用"
                        else "${cap.title} 当前设备不可用" } + "，将自动使用 Media3",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = YzSpace.page, vertical = 4.dp))
                SettingsDivider()
                AutoRuleRow("杜比音轨自动切 IJK", "AC3/EAC3 在 Exo 无声时自动切 IJK 一次")
                SettingsDivider()
                AutoRuleRow("直播小缓冲", "直播从直播边缘起播，不套点播缓冲")
            }

            SettingsSection("播放界面样式",
                description = "只换视频下方呈现，不停播、不丢进度。") {
                SettingsSegmented(
                    options = dev.yingzhou.app.ui.player.PlayerInterfaceStyle.entries
                        .map { it.label },
                    selectedIndex = dev.yingzhou.app.ui.player.PlayerInterfaceStyle.entries
                        .indexOf(interfaceStyle).coerceAtLeast(0),
                ) { index ->
                    val style = dev.yingzhou.app.ui.player.PlayerInterfaceStyle.entries[index]
                    if (interfaceStyle != style) {
                        interfaceStyle = style
                        interfaceStyleStore.write(style)
                        appliedNote = "播放界面已切换为${style.title}，进度与选集不受影响"
                    }
                }
                Text(interfaceStyle.hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = YzSpace.page, vertical = 4.dp))
            }

            // ── 内核专属区：随所选内核动态出现，只露该核自己的项 ──
            SettingsSection(
                "${KernelSelectionRules.selectionTitle(options.preferredKernel)} 专属",
                description = "切哪个内核出哪个的专属项。") {
                KernelSelectionRules.exclusiveItems(options.preferredKernel)
                    .forEachIndexed { index, item ->
                        if (index > 0) SettingsDivider()
                        AutoRuleRow(item.title, item.detail)
                    }
            }

            // ── 起播与缓冲：预载（真消费）+ 画面缩放（与播放页同值）──
            SettingsSection("起播与缓冲",
                description = "点视频直达播放少等一截。") {
                SettingsSwitchRow("预载总开关", "关掉后详情/下一集/全局预载全停",
                    preload.master, { updatePreload(preload.copy(master = it)) },
                    icon = "refresh")
                SettingsDivider()
                SettingsSwitchRow("详情页预载", "进详情先备好当前集取链与媒体头部",
                    preload.detailLayer,
                    { updatePreload(preload.copy(detailLayer = it)) }, icon = "play")
                SettingsDivider()
                SettingsSwitchRow("预载下一集", "本集尾段提前拉下一集，换集秒开",
                    preload.nextEpisodeLayer,
                    { updatePreload(preload.copy(nextEpisodeLayer = it)) }, icon = "play")
                SettingsDivider()
                SettingsSwitchRow("全局预载", "空闲时预热历史/收藏海报与详情",
                    preload.globalLayer,
                    { updatePreload(preload.copy(globalLayer = it)) }, icon = "download")
                SettingsDivider()
                Column(Modifier.selectableGroup()) {
                    dev.yingzhou.app.player.PreloadSettings.MeteredPolicy.entries
                        .forEachIndexed { index, policy ->
                            if (index > 0) SettingsDivider()
                            SettingsChoiceRow(policy.title, policy.detail,
                                preload.meteredPolicy == policy) {
                                updatePreload(preload.copy(meteredPolicy = policy))
                            }
                        }
                }
            }

            SettingsSection("画面缩放",
                description = "与播放页功能面板同一设置。") {
                Column(Modifier.selectableGroup()) {
                    listOf("适应", "裁切填满", "拉伸").forEachIndexed { index, label ->
                        if (index > 0) SettingsDivider()
                        SettingsChoiceRow(label, when (index) {
                            0 -> "黑边保留完整画面，字幕不裁"
                            1 -> "裁边铺满全屏"
                            else -> "拉伸铺满，可能变形"
                        }, display.resizeMode == index) {
                            display = display.copy(resizeMode = index)
                            displayStore.write(display)
                            appliedNote = "画面缩放已设为「$label」"
                        }
                    }
                }
            }

            SettingsSection("解码策略",
                description = "花屏或无法播放时换一档试。") {
                Column(Modifier.selectableGroup()) {
                    DecoderMode.entries.forEachIndexed { index, mode ->
                        if (index > 0) SettingsDivider()
                        SettingsChoiceRow(mode.title, mode.detail, options.decoderMode == mode) {
                            if (options.decoderMode != mode) {
                                update(options.copy(decoderMode = mode,
                                    hardwareDecoding = mode != DecoderMode.SOFTWARE))
                                appliedNote = "解码已切换为「${mode.title}」，对下一次播放生效"
                            }
                        }
                    }
                }
            }

            SettingsSection("网络缓冲",
                description = "Exo 生效，MPV 映射缓存秒数。") {
                Column(Modifier.selectableGroup()) {
                    BufferPreset.entries.forEachIndexed { index, preset ->
                        if (index > 0) SettingsDivider()
                        SettingsChoiceRow(preset.title,
                            "${when (preset) {
                                BufferPreset.QUICK -> "更快开始播放，适合稳定网络"
                                BufferPreset.BALANCED -> "兼顾起播速度与连续播放"
                                BufferPreset.STABLE -> "预留更多缓冲，适合网络波动时使用"
                            }} · 攒 ${preset.startMs / 1000.0} 秒起播 · 上限 ${preset.maxMs / 1000} 秒",
                            options.buffer == preset) {
                            if (options.buffer != preset) {
                                update(options.copy(buffer = preset))
                                appliedNote = "缓冲已切换为「${preset.title}」"
                            }
                        }
                    }
                }
            }

            SettingsSection("播放升级", trailing = "$upgradeOn/3") {
                SettingsSwitchRow("失败自动换源", "播放失败时自动换线路重试，不用手动切换",
                    advanced.autoSwitchSource, { updateAdvanced(advanced.copy(autoSwitchSource = it)) },
                    icon = "refresh")
                SettingsDivider()
                SettingsSwitchRow("去除 m3u8 广告", "保守剔除异源短广告段，拿不准保留正片",
                    advanced.adFilter, { updateAdvanced(advanced.copy(adFilter = it)) },
                    icon = "eye-off")
                SettingsDivider()
                SettingsSwitchRow("后台播放", "切到后台继续播放，迷你播放器控制",
                    advanced.backgroundPlay, {
                        updateAdvanced(advanced.copy(backgroundPlay = it))
                        if (it) notificationRequestSignal++
                    },
                    icon = "headphones")
                SettingsDivider()
                NotificationPermissionRow(notificationRequestSignal)
            }

            SettingsSection("声音",
                description = "只在 Exo 内核生效。") {
                Column(Modifier.selectableGroup()) {
                    LoudnessLevel.entries.forEachIndexed { index, level ->
                        if (index > 0) SettingsDivider()
                        SettingsChoiceRow("响度均衡 · ${level.title}", level.detail,
                            options.loudness == level) {
                            if (options.loudness != level) {
                                update(options.copy(loudness = level))
                                appliedNote = "响度均衡已切换为「${level.title}」"
                            }
                        }
                    }
                }
                SettingsDivider()
                SettingsSwitchRow("音频焦点", "协调来电及其他应用音频，减少声音同时播放（Exo 生效）",
                    options.audioFocus, { update(options.copy(audioFocus = it)) }, icon = "play")
            }

            SettingsSection("默认倍速",
                description = "按剧记住的倍速优先。") {
                FlowRow(Modifier.padding(horizontal = YzSpace.page, vertical = 6.dp)
                    .selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(SettingsVisualRules.CHIP_GAP_DP.dp),
                    verticalArrangement = Arrangement.spacedBy(SettingsVisualRules.CHIP_GAP_DP.dp)) {
                    // 22轮5：播放页可设任意倍速（0.25–8），当前值不在
                    // 常用档里时补一枚已选中的自定义档，不出现无选中项。
                    val speedOptions = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
                        .let { base ->
                            if (base.any { it == defaultSpeed }) base
                            else (base + defaultSpeed).sorted()
                        }
                    speedOptions.forEach { speed ->
                        SpeedPod(dev.yingzhou.app.player.PlaybackSpeedRules.label(speed),
                            selected = defaultSpeed == speed) {
                            if (defaultSpeed != speed) {
                                defaultSpeed = speed; speedPrefs.normalSpeed = speed
                                appliedNote = "默认倍速已设为 ${dev.yingzhou.app.player.PlaybackSpeedRules.label(speed)}"
                            }
                        }
                    }
                }
            }

            SettingsSection("观看历史",
                description = "改小当场删最旧记录。") {
                Column(Modifier.selectableGroup()) {
                    dev.yingzhou.app.data.LibraryStore.HISTORY_CAP_OPTIONS.forEachIndexed { index, cap ->
                        if (index > 0) SettingsDivider()
                        SettingsChoiceRow("$cap 条", when (cap) {
                            500 -> "默认，保留最多"
                            300 -> "适中"
                            else -> "更省存储"
                        }, historyCap == cap) {
                            if (historyCap != cap) {
                                historyCap = cap
                                dev.yingzhou.app.AppGraph.library.setHistoryCap(cap)
                                appliedNote = "观看历史上限已设为 $cap 条"
                            }
                        }
                    }
                }
            }

            // 恢复默认是三级危险行 + 确认，不与日常开关同级。
            SettingsDangerRow("恢复播放默认设置",
                "内核、解码、缓冲与播放开关回到默认；倍速、历史与播放界面样式不受影响",
                onClick = { confirmingReset = true })
            Text("字幕、弹幕与屏幕显示在播放页功能面板里调。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp))
        }
        }
    }
    if (confirmingReset) dev.yingzhou.app.ui.YzConfirmDialog(
        title = "恢复播放默认？",
        body = "播放内核回到自动选核、解码回到自动选择、缓冲回到快速起播、响度均衡回到关闭，自动换源与去广告打开，后台播放关闭，音频焦点打开。默认倍速、观看历史、播放界面样式与字幕、弹幕等播放页细项不受影响。",
        confirmLabel = "确认恢复",
        onConfirm = {
            confirmingReset = false
            update(KernelOptions())
            updateAdvanced(advanced.copy(autoSwitchSource = true, adFilter = true,
                backgroundPlay = false))
            appliedNote = "已恢复播放默认设置"
        },
        onDismiss = { confirmingReset = false })
}

/** 状态小舱：玻璃描边小标签，强调档只染描边与圆点，不整面平涂主色。 */
@Composable
private fun StatusPod(text: String, emphasized: Boolean = false) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.clip(YzShape.prowBadge)
        .background(if (emphasized) c.primary.copy(alpha = .14f)
            else c.surfaceContainerHigh.copy(alpha = .45f))
        .border(1.dp, if (emphasized) yzSelectedEdgeBrush(c.primary)
            else Brush.linearGradient(listOf(
                c.outlineVariant.copy(alpha = .55f), c.outlineVariant.copy(alpha = .30f))),
            YzShape.prowBadge)
        .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (emphasized) Box(Modifier.size(6.dp).clip(YzShape.prowBadge).background(c.primary))
        Text(text, style = MaterialTheme.typography.labelMedium,
            fontWeight = if (emphasized) FontWeight.Bold else FontWeight.Medium,
            color = if (emphasized) c.primary else c.onSurfaceVariant)
    }
}

/** 优化51 选中徽标：实心主色 pill+对勾，一眼可辨；未选中给动作提示。 */
@Composable
private fun SelectedBadge(selected: Boolean, selectedText: String, unselectedText: String) {
    val c = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        if (selected) c.primary else c.surfaceContainerHigh.copy(alpha = .45f),
        tween(SettingsVisualRules.SELECTION_ANIM_MS), label = "selectedBadge")
    Row(Modifier.clip(YzShape.prowBadge).background(bg)
        .border(1.dp, if (selected) c.primary else c.outlineVariant.copy(alpha = .55f),
            YzShape.prowBadge)
        .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(SettingsVisualRules.selectedBadgeLabel(selected, selectedText, unselectedText),
            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
            color = if (selected) c.onPrimary else c.onSurfaceVariant)
    }
}

/** 自动规则说明行：只说明不设开关（杜比切 IJK/直播小缓冲是自动策略）。 */
@Composable
private fun AutoRuleRow(title: String, subtitle: String) {
    Row(Modifier.fillMaxWidth()
        .heightIn(min = SettingsInnerPageRules.ROW_MIN_DP.dp)
        .padding(start = YzSpace.page, end = YzSpace.page,
            top = SettingsVisualRules.ROW_PAD_V_DP.dp,
            bottom = SettingsVisualRules.ROW_PAD_V_DP.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        SettingsRowIcon("info", active = false)
        SettingsRowText(title, subtitle, Modifier.weight(1f))
        StatusPod("自动")
    }
}

/** 倍速小舱：选中玻璃底+主色描边+圆点，与预设/内核卡同语言。 */
@Composable
private fun SpeedPod(label: String, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val tapHaptic = dev.yingzhou.app.ui.rememberYzTapHaptic()
    // 路F：倍速舱与预设/内核卡同 180ms 选中过渡+触感（此前瞬变无触感）。
    val podBg by animateColorAsState(
        if (selected) c.primary.copy(alpha = .14f)
        else c.surfaceContainerHigh.copy(alpha = .45f),
        tween(SettingsVisualRules.SELECTION_ANIM_MS), label = "speedPodBg")
    Row(Modifier.clip(YzShape.prowBadge)
        .background(podBg)
        .border(if (selected) 1.5.dp else 1.dp,
            if (selected) yzSelectedEdgeBrush(c.primary)
            else Brush.linearGradient(listOf(
                c.outlineVariant.copy(alpha = .55f), c.outlineVariant.copy(alpha = .30f))),
            YzShape.prowBadge)
        .selectable(selected = selected, role = Role.RadioButton,
            onClick = { tapHaptic(); onClick() })
        .semantics { contentDescription = "默认倍速 $label" }
        .heightIn(min = SettingsVisualRules.SEGMENT_MIN_DP.dp)
        .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (selected) Text("✓", style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Black, color = c.primary)
        Text(label, style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) c.primary else c.onSurfaceVariant)
    }
}
