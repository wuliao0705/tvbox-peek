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
    // 场景预设一次套用解码+缓冲+自动换源+去广告；手动改任一项即变自定义组合。
    val matchedPreset = ScenePresets.match(options.decoderMode, options.buffer,
        advanced.autoSwitchSource, advanced.adFilter)
    fun applyPreset(preset: ScenePreset) {
        update(options.copy(decoderMode = preset.decoder,
            hardwareDecoding = preset.decoder != DecoderMode.SOFTWARE, buffer = preset.buffer))
        updateAdvanced(advanced.copy(autoSwitchSource = true, adFilter = true))
        appliedNote = "已套用「${preset.name}」，对下一次播放生效"
    }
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
                "$kernelTitle · ${matchedPreset?.name ?: "自定义组合"}", onBack)
        }) { padding ->
        SettingsInnerPageFrame(Modifier.padding(padding)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = YzSpace.page).padding(top = 14.dp,
                bottom = 24.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {

            // ── 当前状态舱：内核/预设/解码/缓冲/开关一眼看清，不用逐节翻 ──
            Column(Modifier.fillMaxWidth().yzGlassCard()
                .padding(horizontal = YzSpace.page, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    YzWakeMark(height = 20.dp)
                    Text("当前组合", style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.weight(1f))
                    StatusPod(matchedPreset?.name ?: "自定义组合", emphasized = matchedPreset != null)
                }
                Text("$kernelTitle 内核", style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPod("解码 ${options.decoderMode.title}")
                    StatusPod("缓冲 ${options.buffer.title}")
                    StatusPod("自动换源 ${if (advanced.autoSwitchSource) "开" else "关"}")
                    StatusPod("去广告 ${if (advanced.adFilter) "开" else "关"}")
                    StatusPod("后台播放 ${if (advanced.backgroundPlay) "开" else "关"}")
                    StatusPod("默认倍速 ${dev.yingzhou.app.player.PlaybackSpeedRules.label(defaultSpeed)}")
                    StatusPod("播放界面 ${interfaceStyle.label}")
                }
                Text("本页是全局默认，自动保存、对下一次播放生效；播放页功能面板可对当前播放立即应用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            // ── 播放界面样式：一式沉浸 / 二式页签，播放页下半区真分支 ──
            SettingsSection("播放界面样式",
                description = "只换播放页视频下方的呈现：返回播放页或下次进入即生效，不停播，进度与选集原样保留。") {
                Column(Modifier.selectableGroup()) {
                    dev.yingzhou.app.ui.player.PlayerInterfaceStyle.entries
                        .forEachIndexed { index, style ->
                            if (index > 0) SettingsDivider()
                            SettingsChoiceRow(style.title, style.hint,
                                interfaceStyle == style) {
                                if (interfaceStyle != style) {
                                    interfaceStyle = style
                                    interfaceStyleStore.write(style)
                                    appliedNote =
                                        "播放界面已切换为${style.title}，进度与选集不受影响"
                                }
                            }
                        }
                }
            }

            // ── 场景预设：卡片化，差异一句话+套用值小舱 ──
            SettingsSection("场景预设",
                description = "一次套用解码、缓冲、自动换源与去广告。套用后手动改任一项，状态舱会显示「自定义组合」。") {
                // 优化51：预设改纵列全宽——横滑卡第二张被截断、选中态
                // 只靠小圆点，用户看不清当前套的哪档；纵列三档全露。
                Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    .selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ScenePresets.all.forEach { preset ->
                        PresetCard(preset, selected = matchedPreset == preset) {
                            if (matchedPreset == preset)
                                appliedNote = "当前已是「${preset.name}」预设"
                            else applyPreset(preset)
                        }
                    }
                }
            }

            // ── 播放内核：选择卡，适用/解码/回退小舱，长说明收敛 ──
            SettingsSection("播放内核",
                description = "自动按片源选核，失败自动换下一个；也可固定 Media3/MPV/IJK。对下一次播放生效。") {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    .selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    // 自动档：不是第四个内核，是按片源选核策略。
                    KernelCard(
                        KernelCapability(KernelSelectionRules.AUTO, "自动", true,
                            "按片源自动选 Media3/MPV/IJK，失败自动回退"),
                        selected = KernelSelectionRules.isAuto(options.preferredKernel)) {
                        if (KernelSelectionRules.isAuto(options.preferredKernel))
                            appliedNote = "当前已是自动选核"
                        else {
                            update(options.copy(
                                preferredKernel = KernelSelectionRules.AUTO))
                            appliedNote = "已切换为自动选核，对下一次播放生效"
                        }
                    }
                    kernelCaps.forEach { cap ->
                        KernelCard(cap, selected = options.preferredKernel == cap.id) {
                            if (cap.usable) {
                                if (options.preferredKernel == cap.id)
                                    appliedNote = "当前已是 ${cap.title} 内核"
                                else {
                                    update(options.copy(preferredKernel = cap.id))
                                    appliedNote = "内核已切换为 ${cap.title}，对下一次播放生效"
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                SettingsDivider()
                AutoRuleRow("杜比音轨自动切 IJK",
                    "AC3/EAC3 在 Exo 无声时自动切 IJK 一次，切集后恢复所选内核")
                SettingsDivider()
                AutoRuleRow("直播小缓冲",
                    "直播自动从直播边缘起播，不套用下面的点播缓冲预设")
            }

            // ── 内核专属区：随所选内核动态出现，只露该核自己的项 ──
            SettingsSection(
                "${KernelSelectionRules.selectionTitle(options.preferredKernel)} 专属",
                description = "切换内核后本区跟着变；自动档专属项随实际内核出现。") {
                KernelSelectionRules.exclusiveItems(options.preferredKernel)
                    .forEachIndexed { index, item ->
                        if (index > 0) SettingsDivider()
                        AutoRuleRow(item.title, item.detail)
                    }
            }

            // ── 起播与缓冲：预载（真消费）+ 画面缩放（与播放页同值）──
            SettingsSection("起播与缓冲",
                description = "预热/预载提前准备，点视频直达播放少等一截；计量网络默认不预载。") {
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
                description = "适应保留完整画面；裁切填满铺满裁边；拉伸铺满不变形外框。与播放页功能面板同一设置。") {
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
                description = "三档在 Exo 全生效；IJK/MPV 只分硬解/软解（自动与硬解优先同为硬解）。花屏或无法播放时可换一档试。") {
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
                description = "点播缓冲：Exo 按下表参数生效，MPV 映射为缓存秒数，IJK 不套用此预设。") {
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
                description = "响度均衡与音频焦点目前只在 Exo 内核生效，IJK/MPV 不套用。对下一次播放生效。") {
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
                description = "进播放页的起始倍速，与播放页倍速菜单共用同一设置；按剧记住的倍速优先。") {
                FlowRow(Modifier.padding(horizontal = YzSpace.page, vertical = 8.dp)
                    .selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                description = "保留最近多少条观看记录（续播进度随记录保存）。改小会当场删掉最旧的记录。") {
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
            Text("字幕轨道、弹幕和屏幕显示在播放页的功能面板中调整（当前会话细项）。退出播放页会停止播放并保存进度。",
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
        .padding(horizontal = 10.dp, vertical = 5.dp),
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
        .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(SettingsVisualRules.selectedBadgeLabel(selected, selectedText, unselectedText),
            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
            color = if (selected) c.onPrimary else c.onSurfaceVariant)
    }
}

/** 场景预设卡（优化51）：纵列全宽，选中实心徽标+2dp 描边+加深底色动画。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresetCard(preset: ScenePreset, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val tapHaptic = dev.yingzhou.app.ui.rememberYzTapHaptic()
    val cardBg by animateColorAsState(
        if (selected) c.primary.copy(alpha = .18f)
        else c.surfaceContainerHigh.copy(alpha = .35f), tween(SettingsVisualRules.SELECTION_ANIM_MS), label = "presetBg")
    Column(Modifier.fillMaxWidth().clip(YzShape.prowCard)
        .background(cardBg)
        .border(if (selected) 2.dp else 1.dp,
            if (selected) yzSelectedEdgeBrush(c.primary)
            else Brush.linearGradient(listOf(
                c.outlineVariant.copy(alpha = .50f), c.outlineVariant.copy(alpha = .25f))),
            YzShape.prowCard)
        .selectable(selected = selected, role = Role.RadioButton,
            onClick = { tapHaptic(); onClick() })
        .semantics(mergeDescendants = true) {
            stateDescription = if (selected) "已套用" else "未套用，点按套用"
        }
        .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(10.dp).clip(YzShape.prowBadge)
                .background(if (selected) c.primary else c.onSurfaceVariant.copy(alpha = .35f)))
            Text(preset.name, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Black,
                color = if (selected) c.primary else c.onSurface)
            Spacer(Modifier.weight(1f))
            SelectedBadge(selected, "已套用", "点按套用")
        }
        Text(preset.tagline, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusPod("解码 ${preset.decoder.title}")
            StatusPod("缓冲 ${preset.buffer.title} · 攒 ${preset.buffer.startMs / 1000.0} 秒起播")
            StatusPod("自动换源 开")
            StatusPod("去广告 开")
        }
    }
}

/** 内核选择卡：适用场景/解码方式/回退策略小舱呈现，不可用时说明原因且不可选。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KernelCard(cap: KernelCapability, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val pods = when (cap.id) {
        KernelSelectionRules.AUTO -> listOf("按片源选核", "直播/老格式 IJK", "MKV/ASS MPV", "其余 Media3", "失败自动回退")
        "ijk" -> listOf("适用 直播/老格式", "FFmpeg + MediaCodec", "失败回退 Exo")
        "mpv" -> listOf("适用 MKV/ASS/多音轨", "libmpv · gpu-next 修 HDR 偏色",
            "需 Android 8.0+", "失败回退 Exo")
        else -> listOf("适用 日常点播", "系统硬/软解", "HLS/DASH/字幕", "起播最快")
    }
    val tapHaptic = dev.yingzhou.app.ui.rememberYzTapHaptic()
    val cardBg by animateColorAsState(
        if (selected) c.primary.copy(alpha = .18f)
        else c.surfaceContainerHigh.copy(alpha = .35f), tween(SettingsVisualRules.SELECTION_ANIM_MS), label = "kernelBg")
    Column(Modifier.fillMaxWidth().clip(YzShape.prowCard)
        .alpha(if (cap.usable) 1f else .55f)
        .background(cardBg)
        .border(if (selected) 2.dp else 1.dp,
            if (selected) yzSelectedEdgeBrush(c.primary)
            else Brush.linearGradient(listOf(
                c.outlineVariant.copy(alpha = .50f), c.outlineVariant.copy(alpha = .25f))),
            YzShape.prowCard)
        .selectable(selected = selected, enabled = cap.usable,
            role = Role.RadioButton, onClick = { tapHaptic(); onClick() })
        .semantics(mergeDescendants = true) {
            stateDescription = when {
                !cap.enabled -> "内核插件已停用，在插件中心启用后可选"
                !cap.available && selected -> "已选中但当前设备不可用，将自动使用 Exo"
                !cap.available -> "当前设备不可用"
                selected -> "已选中"
                else -> "未选中"
            }
        }
        .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(10.dp).clip(YzShape.prowBadge)
                .background(if (selected) c.primary else c.onSurfaceVariant.copy(alpha = .35f)))
            Text(cap.title, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Black,
                color = if (selected) c.primary else c.onSurface)
            Spacer(Modifier.weight(1f))
            when {
                !cap.enabled -> Text("已停用",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold, color = c.error)
                !cap.available -> Text(
                    if (selected) "已选 · 不可用" else "不可用",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold, color = c.error)
                else -> SelectedBadge(selected, "使用中", "点按切换")
            }
        }
        if (!cap.enabled) Text("内核插件已停用：不被选择/自动回退选中，在插件中心「区块」页签启用。",
            style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        else if (cap.available) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            pods.forEach { StatusPod(it) }
        } else Text("当前设备不可用（缺内核库或系统版本不足），将自动使用 Exo",
            style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
    }
}

/** 自动规则说明行：只说明不设开关（杜比切 IJK/直播小缓冲是自动策略）。 */
@Composable
private fun AutoRuleRow(title: String, subtitle: String) {
    Row(Modifier.fillMaxWidth()
        .padding(start = YzSpace.page, end = YzSpace.page, top = 11.dp, bottom = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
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
        .heightIn(min = 44.dp)
        .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (selected) Text("✓", style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Black, color = c.primary)
        Text(label, style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) c.primary else c.onSurfaceVariant)
    }
}
