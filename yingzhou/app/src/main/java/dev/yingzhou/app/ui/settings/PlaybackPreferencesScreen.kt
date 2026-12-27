package dev.yingzhou.app.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.player.kernel.*
import dev.yingzhou.app.ui.YzShape
import dev.yingzhou.app.ui.YzSpace
import dev.yingzhou.app.ui.yzLiquidGlass
import dev.yingzhou.app.ui.yzLiquidGlassBackdrop
import androidx.compose.foundation.shape.RoundedCornerShape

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
    var confirmingReset by remember { mutableStateOf(false) }
    // 优化26-B：开启后台播放时顺势申请通知权限（此前从未申请，媒体通知被压）。
    var appliedNote by remember { mutableStateOf("") }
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
    Scaffold(
        // 顶部只垫一次：页头/TopAppBar 自带状态栏安全区，Scaffold 不再叠一层空区（哥哥 2026-12-26）。
        contentWindowInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom),containerColor = Color.Transparent,
        snackbarHost = { dev.yingzhou.app.ui.YzSnackbarHost(snackbarHost,
            Modifier.padding(bottom = dev.yingzhou.app.ui.LocalBottomBarClearance.current)) },
        topBar = {
            SettingsSubPageHeader("播放内核",
                kernelTitle, onBack)
        }) { padding ->
        SettingsInnerPageFrame(Modifier.padding(padding)) {
        Column(Modifier.fillMaxSize().yzLiquidGlassBackdrop(MaterialTheme.colorScheme)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = YzSpace.page).padding(top = SettingsVisualRules.PAGE_TOP_DP.dp,
                bottom = 16.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
            verticalArrangement = Arrangement.spacedBy(SettingsVisualRules.SECTION_GAP_DP.dp)) {

            // 2026-12-25 预览收口：删当前组合大头卡、场景预设三卡、
            // 内核大卡与样式大卡。紧凑分段 + 右侧值，切内核出专属区。
            SettingsSection("播放内核",
                description = "点一行选播放内核，选哪个下方就是哪个的具体设置。") {
                val kernelOptions = listOf("自动") + kernelCaps.map { if (it.id == "exo") "Media3" else it.title }
                val kernelIds = listOf(KernelSelectionRules.AUTO) + kernelCaps.map { it.id }
                val kernelDetails = listOf("按片源自动选 Media3/MPV/IJK，失败换下一个") +
                    kernelCaps.map { if (it.usable) it.detail else "当前设备不可用，将自动使用 Media3" }
                // 哥哥 2026-12-26：播放内核一行点开小下拉选源（参考录屏
                // 设置行+右值下拉），不再分段平铺；选后下方专属区换该核设置。
                OptionPickerRow("播放内核", "选择内核，下方显示该内核的具体设置",
                    kernelOptions[kernelIds.indexOf(options.preferredKernel).coerceAtLeast(0)],
                    kernelOptions.zip(kernelDetails),
                    kernelIds.indexOf(options.preferredKernel).coerceAtLeast(0),
                    enabled = listOf(true) + kernelCaps.map { it.usable }) { index ->
                    val id = kernelIds[index]
                    if (options.preferredKernel != id) {
                        update(options.copy(preferredKernel = id))
                        appliedNote = if (KernelSelectionRules.isAuto(id))
                            "已切换为自动选核，对下一次播放生效"
                        else "内核已切换为 ${kernelOptions[index]}，对下一次播放生效"
                    }
                }
            }

            // ── 内核专属区：随所选内核动态出现，只露该核自己的项 ──
            SettingsSection(
                "${KernelSelectionRules.selectionTitle(options.preferredKernel)} 专属",
                description = "切哪个内核出哪个的专属项。") {
                // 纯说明行已删（哥哥 2026-12-26）：专属区只摆真设置，
                // 不摆「自动」说明糊弄。自动档只留解码策略真设置。
                // 各播放内核设置不同（哥哥 2026-12-26）：真设置随内核走——
                // Media3 出缓冲档位，MPV/IJK 出解码策略，自动只说明规则，
                // 不再所有内核共用同一套平铺项。
                // 具体设置行式（哥哥 2026-12-26）：解码/缓冲/画面缩放
                // 都是左标题右值下拉行，随所选播放内核换内容。
                when (KernelSelectionRules.normalizeSelection(options.preferredKernel)) {
                    "mpv", "ijk" -> {
                        SettingsDivider()
                        OptionPickerRow("解码策略", "花屏或无法播放时换一档试",
                            options.decoderMode.title,
                            DecoderMode.entries.map { it.title to it.detail },
                            DecoderMode.entries.indexOf(options.decoderMode)) { index ->
                            val mode = DecoderMode.entries[index]
                            if (options.decoderMode != mode) {
                                update(options.copy(decoderMode = mode,
                                    hardwareDecoding = mode != DecoderMode.SOFTWARE))
                                appliedNote = "解码已切换为「${mode.title}」，对下一次播放生效"
                            }
                        }
                    }
                    KernelSelectionRules.AUTO -> {
                        SettingsDivider()
                        OptionPickerRow("解码策略", "自动选核后按此解码，花屏时换一档",
                            options.decoderMode.title,
                            DecoderMode.entries.map { it.title to it.detail },
                            DecoderMode.entries.indexOf(options.decoderMode)) { index ->
                            val mode = DecoderMode.entries[index]
                            if (options.decoderMode != mode) {
                                update(options.copy(decoderMode = mode,
                                    hardwareDecoding = mode != DecoderMode.SOFTWARE))
                                appliedNote = "解码已切换为「${mode.title}」，对下一次播放生效"
                            }
                        }
                    }
                    else -> {
                        SettingsDivider()
                        OptionPickerRow("缓冲档位", "按网速与码率动态调缓冲",
                            options.buffer.title,
                            BufferPreset.entries.map { preset -> preset.title to
                                "攒 ${preset.startMs / 1000.0} 秒起播 · 上限 ${preset.maxMs / 1000} 秒" },
                            BufferPreset.entries.indexOf(options.buffer)) { index ->
                            val preset = BufferPreset.entries[index]
                            if (options.buffer != preset) {
                                update(options.copy(buffer = preset))
                                appliedNote = "缓冲已切换为「${preset.title}」"
                            }
                        }
                        SettingsDivider()
                        OptionPickerRow("解码策略", "花屏或无法播放时换一档试",
                            options.decoderMode.title,
                            DecoderMode.entries.map { it.title to it.detail },
                            DecoderMode.entries.indexOf(options.decoderMode)) { index ->
                            val mode = DecoderMode.entries[index]
                            if (options.decoderMode != mode) {
                                update(options.copy(decoderMode = mode,
                                    hardwareDecoding = mode != DecoderMode.SOFTWARE))
                                appliedNote = "解码已切换为「${mode.title}」，对下一次播放生效"
                            }
                        }
                    }
                }
                when(KernelSelectionRules.normalizeSelection(options.preferredKernel)){
                  "mpv"->{SettingsDivider();OptionPickerRow("硬解编码范围","hwdec-codecs：范围外编码走软解",options.mpvHwCodecs.title,MpvHwCodecs.entries.map{it.title to it.detail},MpvHwCodecs.entries.indexOf(options.mpvHwCodecs)){i->update(options.copy(mpvHwCodecs=MpvHwCodecs.entries[i]));appliedNote="硬解编码范围已切换，对下一次播放生效"}
                    SettingsDivider();SettingsSwitchRow("运动插帧","video-sync=display-resample + interpolation，高刷屏更顺、更耗电",options.mpvInterpolation,{update(options.copy(mpvInterpolation=it))},icon="play")
                    SettingsDivider();SettingsSwitchRow("快速解码","vd-lavc-fast：降一点画质换流畅，弱机开",options.mpvFastDecode,{update(options.copy(mpvFastDecode=it))},icon="refresh")
                    SettingsDivider();OptionPickerRow("音频输出","ao：AudioTrack 兼容 / OpenSL ES 低延迟",if(options.mpvOpenSles)"OpenSL ES" else "AudioTrack",listOf("AudioTrack" to "兼容优先（默认）","OpenSL ES" to "延迟更低，个别机型无声时切回"),if(options.mpvOpenSles)1 else 0){i->update(options.copy(mpvOpenSles=i==1));appliedNote="音频输出已切换，对下一次播放生效"}
                    SettingsDivider();OptionPickerRow("MPV 画质","scale 缩放 + deband 去色带，只在 MPV 生效",options.mpvPicture.title,MpvPicture.entries.map{it.title to it.detail},MpvPicture.entries.indexOf(options.mpvPicture)){i->update(options.copy(mpvPicture=MpvPicture.entries[i]));appliedNote="MPV 画质已切换，对下一次播放生效"}}
                  "ijk"->{SettingsDivider();OptionPickerRow("硬解范围","mediacodec-all-videos/avc/hevc，范围外软解",options.ijkHwScope.title,IjkHwScope.entries.map{it.title to it.detail},IjkHwScope.entries.indexOf(options.ijkHwScope)){i->update(options.copy(ijkHwScope=IjkHwScope.entries[i]));appliedNote="IJK 硬解范围已切换，对下一次播放生效"}
                    SettingsDivider();OptionPickerRow("探测大小","probesize：小起播快，大兼容怪源",options.ijkProbe.title,IjkProbe.entries.map{it.title to it.detail},IjkProbe.entries.indexOf(options.ijkProbe)){i->update(options.copy(ijkProbe=IjkProbe.entries[i]));appliedNote="IJK 探测大小已切换，对下一次播放生效"}
                    SettingsDivider();SettingsSwitchRow("关环路过滤","skip_loop_filter=48：软解更流畅、画质略降",options.ijkSkipLoopFilter,{update(options.copy(ijkSkipLoopFilter=it))},icon="refresh")
                    SettingsDivider();OptionPickerRow("音频输出","opensles：AudioTrack 兼容 / OpenSL ES 低延迟",if(options.ijkOpenSles)"OpenSL ES" else "AudioTrack",listOf("AudioTrack" to "兼容优先（默认）","OpenSL ES" to "延迟更低，个别机型无声时切回"),if(options.ijkOpenSles)1 else 0){i->update(options.copy(ijkOpenSles=i==1));appliedNote="音频输出已切换，对下一次播放生效"}
                    SettingsDivider();OptionPickerRow("IJK 丢帧","framedrop：跟不上时丢帧保音画同步",options.ijkFrameDrop.title,IjkFrameDrop.entries.map{it.title to it.detail},IjkFrameDrop.entries.indexOf(options.ijkFrameDrop)){i->update(options.copy(ijkFrameDrop=IjkFrameDrop.entries[i]));appliedNote="IJK 丢帧已切换，对下一次播放生效"}
                    SettingsDivider();SettingsSwitchRow("IJK 精确拖动","enable-accurate-seek，拖动落点更准",options.ijkAccurateSeek,{update(options.copy(ijkAccurateSeek=it))},icon="play")}
                  "exo"->{SettingsDivider();SettingsSwitchRow("隧道播放","setTunnelingEnabled：TV/盒子音视频隧道直通，手机保持关",options.exoTunneling,{update(options.copy(exoTunneling=it))},icon="play")
                    SettingsDivider();SettingsSwitchRow("音频卸载","AudioOffload：支持的设备交 DSP 解码省电",options.exoAudioOffload,{update(options.copy(exoAudioOffload=it))},icon="headphones")
                    SettingsDivider();OptionPickerRow("自适应上限","setMaxVideoSize：多码率源封顶",options.exoMaxVideo.title,ExoMaxVideo.entries.map{it.title to it.detail},ExoMaxVideo.entries.indexOf(options.exoMaxVideo)){i->update(options.copy(exoMaxVideo=ExoMaxVideo.entries[i]));appliedNote="自适应上限已切换，对下一次播放生效"}
                    SettingsDivider();SettingsSwitchRow("解码失败自动后备","Media3 decoder fallback，硬解失败换后备解码器",options.exoDecoderFallback,{update(options.copy(exoDecoderFallback=it))},icon="refresh")
                    SettingsDivider();OptionPickerRow("回退缓冲","保留已播内容，快退不重拉",if(options.exoBackBufferSec==0)"关闭" else "${options.exoBackBufferSec} 秒",listOf("关闭" to "不保留已播缓冲","10 秒" to "与快退增量一致","30 秒" to "弱网快退更稳"),listOf(0,10,30).indexOf(options.exoBackBufferSec).coerceAtLeast(0)){i->update(options.copy(exoBackBufferSec=listOf(0,10,30)[i]));appliedNote="回退缓冲已切换，对下一次播放生效"}}
                  else->{}
                }
            }

            // 恢复默认是三级危险行 + 确认，不与日常开关同级。
            SettingsDangerRow("恢复播放默认设置",
                "内核、解码、缓冲与播放开关回到默认",
                onClick = { confirmingReset = true })
            Text("改动自动保存，对下一次播放生效。字幕、弹幕、倍速在播放页功能面板里调。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp))
        }
        }
    }
    if (confirmingReset) dev.yingzhou.app.ui.YzConfirmDialog(
        title = "恢复播放默认？",
        body = "播放内核回到自动选核，解码、缓冲与各内核专属项回到默认。字幕、弹幕、倍速等播放页细项不受影响。",
        confirmLabel = "确认恢复",
        onConfirm = {
            confirmingReset = false
            update(KernelOptions())
            appliedNote = "已恢复播放默认设置"
        },
        onDismiss = { confirmingReset = false })
}

/**
 * 选项行内展开行（哥哥 2026-12-26 重新设计）：点一行在卡内就地展开
 * 选项，把下方内容往下推，绝不浮层遮挡（旧锚定小浮层会被下一张卡
 * 压住、选项看不全）。展开区是内嵌液态玻璃小舱：紧凑选项行、
 * 选中玻璃金描边+对勾、不可用置灰，点选当场生效并收起。
 */
@Composable
private fun OptionPickerRow(
    title: String,
    subtitle: String,
    value: String,
    options: List<Pair<String, String>>,
    selectedIndex: Int,
    enabled: List<Boolean> = options.map { true },
    onPick: (Int) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    val tapHaptic = dev.yingzhou.app.ui.rememberYzTapHaptic()
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)
            .clip(YzShape.prowControl)
            .selectable(selected = expanded, role = Role.Button,
                onClick = { tapHaptic(); expanded = !expanded })
            .semantics(mergeDescendants = true) {
                contentDescription = "$title，当前 $value，点开选择"
            }
            .heightIn(min = SettingsInnerPageRules.ROW_MIN_DP.dp)
            .padding(start = YzSpace.page - 8.dp, end = YzSpace.page - 8.dp)
            .padding(vertical = SettingsVisualRules.ROW_PAD_V_DP.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            SettingsRowIcon("play", active = expanded, seed = title)
            SettingsRowText(title, subtitle, Modifier.weight(1f))
            Row(Modifier.yzLiquidGlass(c, YzShape.prowBadge, selected = true)
                .heightIn(min = 36.dp)
                .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(value, style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold, color = c.onPrimary, maxLines = 1)
                Text(if (expanded) "⌃" else "⌄",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold, color = c.onPrimary)
            }
        }
        AnimatedVisibility(visible = expanded,
            enter = expandVertically(tween(220)) + fadeIn(tween(160)),
            exit = shrinkVertically(tween(180)) + fadeOut(tween(120))) {
            Column(Modifier.fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 10.dp)
                .yzLiquidGlass(c, RoundedCornerShape(14.dp))
                .padding(5.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                options.forEachIndexed { index, (label, detail) ->
                    val selected = index == selectedIndex
                    val itemEnabled = enabled.getOrElse(index) { true }
                    Row(Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .then(if (selected) Modifier.yzLiquidGlass(
                            c, RoundedCornerShape(10.dp), selected = true)
                            else Modifier)
                        .alpha(if (itemEnabled) 1f else .45f)
                        .selectable(selected = selected, enabled = itemEnabled,
                            role = Role.RadioButton,
                            onClick = {
                                tapHaptic(); expanded = false; onPick(index)
                            })
                        .semantics(mergeDescendants = true) {
                            contentDescription = if (selected)
                                "$label，已选中" else label
                        }
                        .heightIn(min = 44.dp)
                        .padding(horizontal = 11.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (selected) FontWeight.Bold
                                    else FontWeight.Medium,
                                color = if (selected) c.onPrimary
                                    else c.onSurface, maxLines = 1)
                            if (detail.isNotBlank()) Text(detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (selected)
                                    c.onPrimary.copy(alpha = .82f)
                                    else c.onSurfaceVariant, maxLines = 2)
                        }
                        if (selected) Text("✓",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Black, color = c.onPrimary)
                    }
                }
            }
        }
    }
}
