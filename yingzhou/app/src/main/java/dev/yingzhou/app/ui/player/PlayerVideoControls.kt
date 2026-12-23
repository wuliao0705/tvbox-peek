package dev.yingzhou.app.ui.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.BatteryManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import dev.yingzhou.app.player.*
import dev.yingzhou.app.ui.rememberYzTapHaptic
import dev.yingzhou.app.ui.yzPressScale
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * 优化41 视频区控件重做：边缘锚定、无面板无描边。
 *
 * 旧版难看根源（真机判「全部难看」后审计）：底部一整块玻璃舱里再套
 * 四颗描边药丸、顶栏另套一颗玻璃舱，盒中盒；船头不对称圆角贴满
 * 每颗键/滑杆拇指/气泡，形状噪音盖过层级；全白灰无强调色，开/关
 * 只差透明度；顶栏三种按钮解剖（横药丸/图标+10sp小字/裸图标）同排；
 * 中央上下集裸图标在亮画面上消失、播放盘过大；时间夹进度条两端
 * 挤短拖动行程；水痕装饰线压在 dock 上纯噪音。
 *
 * 新结构：上下渐变压暗带（只盖边缘、中央不糊）+ 顶栏一行
 * （返回/片名集名/时钟电量/弹幕状态/锁定/功能，同一种无底键）→
 * 中央（上下集实心大图标+半透明暗盘，播放唯一实心白圆）→ 底部
 * 进度行（时间合并左侧、进度条吃满宽度、已播段主题强调色）+
 * 行动行（选集显当前集/倍速显当前值/字幕/全屏，无底文字键，
 * 开着的状态走强调色）。回调签名与手势/轮询逻辑不变。
 */
private val playerPill = RoundedCornerShape(999.dp)

/** 压在视频上的文字阴影：亮画面上保可读，不靠给每颗键套盒子。 */
private val playerTextShadow = TextStyle(
    shadow = Shadow(Color.Black.copy(alpha = .65f), Offset(0f, 1f), 6f))

@Composable
fun PlayerVideoControls(player: Player, item: PlaybackItem?, fullscreen: Boolean,
    canPrevious: Boolean, canNext: Boolean, holdSpeed: Float, display: PlaybackDisplayOptions,
    onBack: () -> Unit, onPrevious: () -> Unit, onNext: () -> Unit, onFullscreen: () -> Unit,
    onOptions: () -> Unit, onDanmaku: () -> Unit, onEpisodes: () -> Unit,
    onVisibleChanged: (Boolean) -> Unit = {}, modifier: Modifier = Modifier,
    feedback: String? = null, feedbackLoading: Boolean = false,
    progressAlwaysVisible: Boolean = false,
    onSpeed: () -> Unit = {}, currentSpeed: Float = 1f,
    loading: Boolean = false, onSubtitle: () -> Unit = {},
    subtitlesOn: Boolean = false, centerOverlay: @Composable () -> Unit = {}) {
    val context = LocalContext.current
    var visible by remember { mutableStateOf(true) }
    var locked by remember { mutableStateOf(false) }
    var interaction by remember { mutableIntStateOf(0) }
    var boosting by remember(player) { mutableStateOf(false) }
    val boost = remember(player) { HoldSpeedSession({ player.playbackParameters.speed }, { player.setPlaybackSpeed(it) }) }
    val hold by rememberUpdatedState(holdSpeed)
    var position by remember { mutableLongStateOf(0) }
    var duration by remember { mutableLongStateOf(0) }
    var playing by remember { mutableStateOf(player.playWhenReady) }
    var resolution by remember { mutableStateOf("") }
    var clock by remember { mutableStateOf("") }
    var battery by remember { mutableStateOf("") }
    var seekable by remember(player) { mutableStateOf(false) }
    var seekHint by remember { mutableStateOf("") }
    var seekHintSide by remember { mutableIntStateOf(0) }
    var seekHintTick by remember { mutableIntStateOf(0) }
    // 左半屏竖滑亮度 / 右半屏竖滑音量，指示条短暂显示。
    var gestureLabel by remember { mutableStateOf("") }
    var gestureFraction by remember { mutableFloatStateOf(0f) }
    var gestureTick by remember { mutableIntStateOf(0) }
    val audio = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
    val activity = remember(context) {
        var ctx: Context? = context
        while (ctx is ContextWrapper && ctx !is Activity) ctx = ctx.baseContext
        ctx as? Activity
    }
    var seek by remember(player, item?.identity, seekable, visible, locked) { mutableStateOf<Float?>(null) }
    val sliderInteraction = remember(player) { MutableInteractionSource() }
    val dragging by sliderInteraction.collectIsDraggedAsState()
    val pressing by sliderInteraction.collectIsPressedAsState()
    // 控件隐藏且无常显进度条时不写 position/duration，避免不可见的
    // 控件树每秒重组与视频解码抢主线程；一显示下一拍即刷新。
    val progressNeeded by rememberUpdatedState(visible || progressAlwaysVisible)
    LaunchedEffect(player) {
        var ticks = 0
        while (isActive) {
            playing = player.playWhenReady
            if (progressNeeded) {
                position = player.currentPosition.coerceAtLeast(0)
                duration = player.duration.coerceAtLeast(0)
                seekable = duration > 0 && player.canSeekInItem()
                val video = player.videoSize
                resolution = if (video.width > 0 && video.height > 0) "${video.width} × ${video.height}" else ""
            }
            if (progressNeeded && ticks++ % 40 == 0) {
                clock = java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT).format(java.util.Date())
                battery = runCatching {
                    val b = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                    val level = b?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                    val scale = b?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
                    if (level < 0 || scale <= 0) "" else "${level * 100 / scale}%"
                }.getOrDefault("")
            }
            delay(250)
        }
    }
    LaunchedEffect(visible, interaction, playing, dragging, pressing) {
        if (visible && playing && !dragging && !pressing) {
            delay(4000)
            visible = false
        }
    }
    LaunchedEffect(visible, locked) { onVisibleChanged(visible && !locked) }
    LaunchedEffect(seekHintTick) {
        if (seekHintTick > 0) { delay(700); seekHint = "" }
    }
    LaunchedEffect(gestureTick) {
        if (gestureTick > 0) { delay(900); gestureLabel = "" }
    }
    DisposableEffect(player) { onDispose { runCatching { boost.end() } } }
    // 竖滑亮度只作用于播放页：离开时恢复进入前窗口亮度，不带到整个 App。
    DisposableEffect(Unit) {
        val window = activity?.window
        val original = window?.attributes?.screenBrightness ?: -1f
        onDispose {
            if (window != null) runCatching {
                window.attributes = window.attributes.apply { screenBrightness = original }
            }
        }
    }
    fun action(block: () -> Unit) { interaction++; block() }
    // 强调色跟随主题（日夜/换肤都成立）；日间深色 primary 按亮度混白，
    // 保证压在视频压暗带上仍醒目。
    val primary = MaterialTheme.colorScheme.primary
    val accent = lerp(primary, Color.White,
        PlayerControlsRules.accentLightenFraction(primary.luminance()))
    BoxWithConstraints(modifier.fillMaxSize()) {
        val safePadding = WindowInsets.safeDrawing.asPaddingValues()
        val available = maxHeight - safePadding.calculateTopPadding() - safePadding.calculateBottomPadding()
        val mode = PlayerControlsRules.mode(fullscreen, available.value)
        val m = PlayerControlsRules.metrics(mode)
        val compactFeedback = available < (if (fullscreen) 224.dp else 300.dp)
        Box(Modifier.fillMaxSize().pointerInput(player, locked) {
            detectTapGestures(onTap = { visible = !visible },
                onDoubleTap = { offset ->
                    if (!locked) {
                        val zone = PlayerLayoutRules.doubleTapZone(
                            if (size.width > 0) offset.x / size.width else .5f)
                        when {
                            zone < 0 && player.canSeekInItem() -> {
                                player.seekTo((player.currentPosition - 10_000L).coerceAtLeast(0L))
                                seekHint = "« 10 秒"; seekHintSide = -1; seekHintTick++
                            }
                            zone > 0 && player.canSeekInItem() -> {
                                val end = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
                                player.seekTo((player.currentPosition + 10_000L).coerceAtMost(end))
                                seekHint = "10 秒 »"; seekHintSide = 1; seekHintTick++
                            }
                            else -> {
                                if (player.playWhenReady) player.pause() else player.play()
                                visible = true
                            }
                        }
                        interaction++
                    }
                },
                onLongPress = { if (!locked) { boost.begin(hold); boosting = true; visible = false } },
                onPress = { try { tryAwaitRelease() } finally { try { boost.end() } finally { boosting = false } } })
        }.pointerInput(player, locked) {
            var brightnessSide = true
            var fraction = 0f
            detectVerticalDragGestures(
                onDragStart = { offset ->
                    brightnessSide = offset.x < size.width / 2f
                    fraction = if (brightnessSide) {
                        val window = activity?.window?.attributes?.screenBrightness ?: -1f
                        if (window >= 0f) window else runCatching {
                            android.provider.Settings.System.getInt(
                                context.contentResolver,
                                android.provider.Settings.System.SCREEN_BRIGHTNESS) / 255f
                        }.getOrDefault(.5f)
                    } else {
                        val max = audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 0
                        if (max > 0) (audio?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0).toFloat() / max else 0f
                    }
                },
                onVerticalDrag = { change, dragAmount ->
                    if (!locked) {
                        change.consume()
                        fraction = PlaybackLoadingRules.adjustFraction(
                            fraction, dragAmount, size.height.toFloat())
                        if (brightnessSide) {
                            activity?.window?.let { window ->
                                window.attributes = window.attributes.apply {
                                    screenBrightness = fraction.coerceIn(.01f, 1f)
                                }
                            }
                            gestureLabel = "亮度"
                        } else {
                            val max = audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 0
                            if (max > 0) audio?.setStreamVolume(AudioManager.STREAM_MUSIC,
                                PlaybackLoadingRules.volumeIndex(fraction, max), 0)
                            gestureLabel = "音量"
                        }
                        gestureFraction = fraction
                        gestureTick++
                        interaction++
                    }
                })
        })
        centerOverlay()
        if (gestureLabel.isNotBlank()) Column(
            Modifier.align(Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(top = 64.dp)
                .background(Color.Black.copy(alpha = .58f), playerPill)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$gestureLabel ${PlaybackLoadingRules.percentLabel(gestureFraction)}",
                color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(7.dp))
            ProgressLine(gestureFraction, accent, Modifier.width(120.dp).height(3.dp))
        }
        // 双击提示落在被点的一侧（左快退/右快进），不居中让人猜方向。
        if (seekHint.isNotBlank()) Text(seekHint, color = Color.White, fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.align(
                    if (seekHintSide < 0) Alignment.CenterStart else Alignment.CenterEnd)
                .padding(horizontal = 28.dp)
                .background(Color.Black.copy(alpha = .55f), playerPill)
                .padding(horizontal = 16.dp, vertical = 10.dp))
        if (boosting) Text("${PlaybackSpeedRules.label(hold)} 加速中", color = Color.White,
            fontSize = 12.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(top = 10.dp).background(Color.Black.copy(alpha = .55f), playerPill)
                .padding(horizontal = 14.dp, vertical = 7.dp))
        // 锁定后解锁键落右下拇指区。
        if (visible && locked) PlayerIconButton(dev.yingzhou.app.ui.appGlyph("lock"), "解锁控件",
            { locked = false; interaction++ },
            Modifier.align(Alignment.BottomEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .padding(16.dp), target = 52.dp, iconSize = 24.dp, discAlpha = .45f)
        if (feedback != null && (!visible || locked)) PlaybackFeedback(feedback, feedbackLoading,
            Modifier.align(Alignment.Center).padding(horizontal = 24.dp))
        AnimatedVisibility(
            visible = visible && !locked && !loading,
            enter = fadeIn(tween(160)), exit = fadeOut(tween(160)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize()) {
                // 压暗带只盖上下边缘（固定高渐变），画面中央不糊；
                // 不再整屏百分比渐变在高屏上拉出色带。
                Box(Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .height(m.scrimTop.dp)
                    .background(Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = .55f), Color.Transparent))))
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .height(m.scrimBottom.dp)
                    .background(Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = .68f)))))
                Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = m.horizontalPadding.dp)) {
                    // 顶栏一行同解剖：返回 / 片名+集名 / 时钟电量小字 /
                    // 弹幕状态键（键面写明开/关、开走强调色）/ 锁定 / 功能。
                    Row(Modifier.fillMaxWidth().height(m.topBarHeight.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        PlayerIconButton(dev.yingzhou.app.ui.appGlyph("left"), "返回",
                            { action(onBack) }, target = 48.dp, iconSize = 24.dp)
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            if (display.showTitle) Text(
                                item?.title?.ifBlank { "正在加载…" } ?: "正在加载…",
                                color = Color.White, fontSize = m.titleSp.sp,
                                lineHeight = (m.titleSp + 4).sp,
                                fontWeight = FontWeight.SemiBold, style = playerTextShadow,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val meta = PlayerControlsRules.metaLine(
                                item?.episodeName,
                                if (display.showResolution) resolution else "")
                            when {
                                compactFeedback && feedback != null -> Text(feedback,
                                    color = Color.White.copy(alpha = .85f), fontSize = 12.sp,
                                    lineHeight = 16.sp, style = playerTextShadow,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                meta.isNotBlank() -> Text(meta,
                                    color = Color.White.copy(alpha = .75f), fontSize = 12.sp,
                                    lineHeight = 16.sp, style = playerTextShadow,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        val clockBattery = PlayerControlsRules.clockBatteryLine(
                            if (display.showClock) clock else "",
                            if (display.showBattery) battery else "")
                        if (clockBattery.isNotBlank()) Text(clockBattery,
                            color = Color.White.copy(alpha = .75f), fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace, style = playerTextShadow,
                            maxLines = 1, modifier = Modifier.padding(end = 2.dp))
                        PlayerTextAction(
                            icon = if (display.showDanmaku)
                                dev.yingzhou.app.ui.appGlyph("danmaku")
                            else dev.yingzhou.app.ui.appGlyph("danmaku-off"),
                            label = PlayerLayoutRules.danmakuTopLabel(display.showDanmaku),
                            description = if (display.showDanmaku) "关闭弹幕" else "开启弹幕",
                            active = display.showDanmaku, accent = accent,
                            iconSize = m.actionIcon.dp, labelSp = m.actionLabelSp,
                        ) { action(onDanmaku) }
                        if (fullscreen) PlayerIconButton(
                            dev.yingzhou.app.ui.appGlyph("unlock"), "锁定控件",
                            { locked = true; interaction++ },
                            target = 48.dp, iconSize = 23.dp)
                        PlayerIconButton(dev.yingzhou.app.ui.appGlyph("settings"), "播放功能",
                            { action(onOptions) }, target = 48.dp, iconSize = 23.dp)
                    }
                    // 中央三键浮在剩余空间正中：上下集实心大图标+暗盘
                    // （亮画面不消失），播放唯一实心白圆。
                    Column(Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        if (feedback != null && !compactFeedback) {
                            PlaybackFeedback(feedback, feedbackLoading)
                            Spacer(Modifier.height(16.dp))
                        }
                        Row(horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically) {
                            PlayerIconButton(dev.yingzhou.app.ui.appGlyph("previous-filled"),
                                "上一集", { action(onPrevious) }, enabled = canPrevious,
                                target = m.skipTarget.dp, iconSize = m.skipIcon.dp,
                                discAlpha = if (canPrevious) .30f else .14f, haptic = true)
                            Spacer(Modifier.width(m.centerGap.dp))
                            PlayerIconButton(
                                if (playing) dev.yingzhou.app.ui.appGlyph("pause-filled")
                                else dev.yingzhou.app.ui.appGlyph("play-filled"),
                                if (playing) "暂停" else "播放",
                                { action { if (player.playWhenReady) player.pause() else player.play() } },
                                target = m.playDisc.dp, iconSize = m.playIcon.dp,
                                solid = true, haptic = true)
                            Spacer(Modifier.width(m.centerGap.dp))
                            PlayerIconButton(dev.yingzhou.app.ui.appGlyph("next-filled"),
                                "下一集", { action(onNext) }, enabled = canNext,
                                target = m.skipTarget.dp, iconSize = m.skipIcon.dp,
                                discAlpha = if (canNext) .30f else .14f, haptic = true)
                        }
                    }
                    // 进度行：时间合并左侧（已播白/总长淡），进度条吃满
                    // 剩余宽度；总长未知只显已播，不编造。
                    if (display.showProgress || display.showTime) Row(
                        Modifier.fillMaxWidth().height(m.progressRowHeight.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        val preview = seek?.let {
                            PlayerControlsRules.seekPosition(it, duration)
                        } ?: position
                        if (display.showTime) Text(
                            buildAnnotatedString {
                                withStyle(SpanStyle(color = Color.White,
                                    fontWeight = FontWeight.SemiBold)) {
                                    append(videoTime(preview))
                                }
                                if (duration > 0) withStyle(
                                    SpanStyle(color = Color.White.copy(alpha = .6f))) {
                                    append(" / ${videoTime(duration)}")
                                }
                            },
                            fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                            style = playerTextShadow, maxLines = 1,
                            modifier = Modifier.padding(end = 12.dp))
                        if (display.showProgress) PlaybackSeekBar(
                            fraction = seek ?: PlayerControlsRules.progressFraction(position, duration),
                            enabled = seekable, accent = accent,
                            description = PlayerControlsRules.timePairLabel(
                                preview, duration) { videoTime(it) },
                            interactions = sliderInteraction,
                            active = seek != null || dragging || pressing,
                            onChange = { seek = it; interaction++ },
                            onFinish = {
                                val fraction = seek
                                seek = null
                                val length = player.duration
                                if (fraction != null && length > 0 && player.canSeekInItem()) {
                                    position = PlayerControlsRules.seekPosition(fraction, length)
                                    player.seekTo(position)
                                }
                            },
                            barHeight = m.progressRowHeight.dp,
                            modifier = Modifier.weight(1f),
                        ) else Spacer(Modifier.weight(1f))
                    }
                    // 行动行无底文字键：选集（显当前集、左对齐吃剩余宽）
                    // / 倍速（显当前值、非 1x 走强调色）/ 字幕（开走
                    // 强调色）/ 全屏靠右拇指区。线路入口在选集面板顶部。
                    Row(Modifier.fillMaxWidth().height(m.actionRowHeight.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        PlayerTextAction(
                            icon = dev.yingzhou.app.ui.appGlyph("list"),
                            label = PlayerLayoutRules.episodeDockLabel(
                                item?.episodeName.orEmpty(),
                                item?.groups?.getOrNull(item.groupIndex)
                                    ?.episodes?.size ?: 0),
                            description = "选集与线路",
                            active = false, accent = accent, alignStart = true,
                            iconSize = m.actionIcon.dp, labelSp = m.actionLabelSp,
                            modifier = Modifier.weight(1f),
                        ) { action(onEpisodes) }
                        PlayerTextAction(
                            icon = dev.yingzhou.app.ui.appGlyph("speed"),
                            label = PlayerLayoutRules.speedDockLabel(currentSpeed),
                            description = "播放速度，当前 ${PlayerLayoutRules.speedDockLabel(currentSpeed)}",
                            active = PlayerControlsRules.speedActive(currentSpeed),
                            accent = accent,
                            iconSize = m.actionIcon.dp, labelSp = m.actionLabelSp,
                        ) { action(onSpeed) }
                        PlayerTextAction(
                            icon = dev.yingzhou.app.ui.appGlyph("subtitle"),
                            label = "字幕",
                            description = if (subtitlesOn) "关闭字幕" else "开启字幕",
                            active = subtitlesOn, accent = accent,
                            iconSize = m.actionIcon.dp, labelSp = m.actionLabelSp,
                        ) { action(onSubtitle) }
                        PlayerTextAction(
                            icon = dev.yingzhou.app.ui.appGlyph(
                                if (fullscreen) "fullscreen-exit" else "fullscreen"),
                            label = if (fullscreen) "退出" else "全屏",
                            description = if (fullscreen) "退出全屏" else "横屏全屏",
                            active = false, accent = accent, emphasized = true,
                            iconSize = m.actionIcon.dp, labelSp = m.actionLabelSp,
                        ) { action(onFullscreen) }
                    }
                    Spacer(Modifier.height(m.bottomPadding.dp))
                }
                // 拖动预览气泡浮在进度行上方，不占流内高度挤压中央键。
                if (seek != null && duration > 0) {
                    val target = PlayerControlsRules.seekPosition(seek!!, duration)
                    val delta = PlayerControlsRules.seekDeltaLabel(target - position)
                    Text(buildAnnotatedString {
                        append("${videoTime(target)} / ${videoTime(duration)}")
                        if (delta.isNotBlank()) withStyle(SpanStyle(color = accent)) {
                            append("  $delta")
                        }
                    },
                        color = Color.White, fontSize = 20.sp,
                        fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.BottomCenter)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                            .padding(bottom = (m.progressRowHeight + m.actionRowHeight +
                                m.bottomPadding + 18).dp)
                            .background(Color.Black.copy(alpha = .62f), playerPill)
                            .padding(horizontal = 18.dp, vertical = 10.dp))
                }
            }
        }
        if (progressAlwaysVisible && !visible && duration > 0) {
            val fraction = PlayerControlsRules.progressFraction(position, duration)
            ProgressLine(fraction, accent,
                Modifier.align(Alignment.BottomCenter).height(2.dp)
                    .progressSemantics(fraction))
        }
    }
}

private fun Player.canSeekInItem(): Boolean =
    isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM) && isCurrentMediaItemSeekable

// Customize only the visuals: Slider keeps tap/drag, keyboard and accessibility actions.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaybackSeekBar(
    fraction: Float, enabled: Boolean, accent: Color, description: String,
    interactions: MutableInteractionSource,
    onChange: (Float) -> Unit, onFinish: () -> Unit, modifier: Modifier = Modifier,
    active: Boolean = false, barHeight: Dp = 44.dp
) {
    val focused by interactions.collectIsFocusedAsState()
    Slider(
        value = fraction, onValueChange = onChange, onValueChangeFinished = onFinish,
        enabled = enabled, interactionSource = interactions,
        modifier = modifier.height(barHeight).semantics {
            contentDescription = "播放进度"
            stateDescription = description
        },
        thumb = {
            Box(Modifier.wrapContentSize().size(if (active) 18.dp else 14.dp)
                .then(if (focused) Modifier.graphicsLayer {
                    scaleX = 1.35f
                    scaleY = 1.35f
                } else Modifier)
                .shadow(4.dp, CircleShape)
                .background(Color.White.copy(alpha = if (enabled) 1f else .5f), CircleShape)
                .border(2.dp, accent.copy(alpha = if (enabled) 1f else .5f), CircleShape))
        },
        track = {
            ProgressLine(fraction, accent,
                Modifier.wrapContentHeight().height(if (active) 5.dp else 3.dp),
                enabled = enabled)
        }
    )
}

@Composable
private fun ProgressLine(fraction: Float, accent: Color, modifier: Modifier,
    enabled: Boolean = true) {
    // 已播段实色强调色、未播段白 28%：一条线读清进度，无渐变无装饰。
    Box(modifier.fillMaxWidth().clip(playerPill)
        .background(Color.White.copy(alpha = if (enabled) .28f else .16f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).clip(playerPill)
            .background(accent.copy(alpha = if (enabled) 1f else .5f)))
    }
}

/**
 * 无底文字键：图标+文字同行，键面显真实状态（当前集名/当前倍速/
 * 弹幕开-关）；开着的状态走强调色+粗体，其余白字。触控高 48。
 */
@Composable
private fun PlayerTextAction(
    icon: ImageVector, label: String, description: String,
    active: Boolean, accent: Color, modifier: Modifier = Modifier,
    emphasized: Boolean = false, alignStart: Boolean = false,
    iconSize: Dp = 20.dp, labelSp: Int = 13, onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val tint = when {
        active -> accent
        emphasized -> Color.White
        else -> Color.White.copy(alpha = .88f)
    }
    Row(
        modifier.heightIn(min = 48.dp)
            .yzPressScale(interaction, .94f)
            .semantics { contentDescription = description }
            .clickable(
                interactionSource = interaction, indication = null,
                role = androidx.compose.ui.semantics.Role.Button,
                onClickLabel = description) { onClick() }
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (alignStart) Arrangement.Start else Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, Modifier.size(iconSize), tint = tint)
        Spacer(Modifier.width(6.dp))
        Text(label, color = tint, fontSize = labelSp.sp,
            fontWeight = if (active || emphasized) FontWeight.Bold else FontWeight.Medium,
            style = playerTextShadow,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * 图标键：默认无底（顶栏返回/锁定/功能）；discAlpha>0 给半透明暗盘
 * （中央上下集/解锁，亮画面不消失）；solid 为播放唯一实心白圆。
 */
@Composable
private fun PlayerIconButton(
    icon: ImageVector, label: String, click: () -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, iconSize: Dp = 24.dp, target: Dp = 48.dp,
    discAlpha: Float = 0f, solid: Boolean = false, haptic: Boolean = false
) {
    val tint = if (solid) Color(0xFF14181F)
        else Color.White.copy(alpha = if (enabled) 1f else .32f)
    val interaction = remember { MutableInteractionSource() }
    val tapHaptic = rememberYzTapHaptic()
    IconButton(
        onClick = { if (haptic) tapHaptic(); click() },
        enabled = enabled, interactionSource = interaction,
        modifier = modifier.size(target)
            .yzPressScale(interaction, if (solid || discAlpha > 0f) .93f else .88f)
            .then(when {
                solid -> Modifier.shadow(12.dp, CircleShape)
                    .background(Color.White, CircleShape)
                discAlpha > 0f -> Modifier.background(
                    Color.Black.copy(alpha = discAlpha), CircleShape)
                else -> Modifier
            })) {
        Icon(icon, label, Modifier.size(iconSize), tint = tint)
    }
}

@Composable
private fun PlaybackFeedback(text: String, loading: Boolean, modifier: Modifier = Modifier) {
    Row(modifier.heightIn(min = 32.dp)
        .background(Color.Black.copy(alpha = .55f), playerPill)
        .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(14.dp), color = Color.White, strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = Color.White, fontSize = 12.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
    }
}

private fun videoTime(ms: Long): String = PlaybackChainRules.clock(ms)
