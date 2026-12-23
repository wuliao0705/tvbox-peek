package dev.yingzhou.app.ui.player
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.BatteryManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import dev.yingzhou.app.player.*
import dev.yingzhou.app.ui.rememberYzTapHaptic
import dev.yingzhou.app.ui.yzPressScale
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/** 「映舟·夜航」播放层私有形：船头 dock（左上/右下大圆）+ 水痕进度。 */
private val playerBowDock = RoundedCornerShape(
    topStart = 30.dp, topEnd = 12.dp, bottomEnd = 30.dp, bottomStart = 12.dp)
private val playerBowChip = RoundedCornerShape(
    topStart = 18.dp, topEnd = 7.dp, bottomEnd = 18.dp, bottomStart = 7.dp)

/** 玻璃 dock 面：深玻璃渐变 + 发丝边，控制键聚成一舱而非平铺在画面上。 */
private fun Modifier.playerGlassDock(): Modifier = this
    .clip(playerBowDock)
    .background(Brush.linearGradient(listOf(
        Color.White.copy(alpha = .16f), Color.Black.copy(alpha = .52f),
        Color.Black.copy(alpha = .66f))))
    .border(1.dp, Color.White.copy(alpha = .22f), playerBowDock)

/** dock 顶缘水痕斜线：三道斜切短线靠右，夜航识别点。 */
@Composable
private fun PlayerWaterlines(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width; val h = size.height
        listOf(.55f to .97f, .68f to .97f, .81f to .97f).forEachIndexed { i, (a, b) ->
            drawLine(Color.White.copy(alpha = .5f - i * .13f),
                Offset(w * a, h), Offset(w * b, 0f),
                strokeWidth = 2.4f - i * .6f, cap = StrokeCap.Round)
        }
    }
}

/**
 * 播放控件层（重设计骨架）：顶栏（返回+标题集名 / 弹幕状态键+功能，
 * 全屏另加锁定）→ 中央（上一集·播放暂停·下一集，播放键唯一实心大圆）
 * → 底部 dock（进度行与行动行同舱：选集宽键显当前集、倍速显当前值、
 * 字幕、全屏/退出）。线路与选集同入口（面板顶部即线路行），dock 不再
 * 重复放「线路」键；弹幕只在顶栏一处且键面写明开/关。
 */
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
    // 优化17：控件隐藏且无常显进度条时不写 position/duration——此前
    // 每 250ms 写状态，整棵（不可见的）控件树每秒重组 4 次与视频解码
    // 抢主线程。playing 仍同步（自动隐藏/反馈靠它，值不变不触发重组）；
    // 控件一显示，下一拍（≤250ms）即刷新，进度条不留旧值。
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
    BoxWithConstraints(modifier.fillMaxSize()) {
        val safePadding = WindowInsets.safeDrawing.asPaddingValues()
        val available = maxHeight - safePadding.calculateTopPadding() - safePadding.calculateBottomPadding()
        // 优化01：竖屏小窗高度紧（标题+中央键+进度+dock 挤压重叠），
        // 可用高 <300dp 走紧凑变体；反馈文本同步收进标题行不占中央区。
        val compactPlayer = !fullscreen && available < 300.dp
        val compactFeedback = available < (if (fullscreen) 224.dp else 300.dp)
        // 中央层级：播放/暂停是唯一实心大圆（白盘深图标），上下集
        // 去圆盘只留大图标——一眼分主次，不再三颗同款玻璃盘。
        val skipDisc = when { fullscreen -> 64.dp; compactPlayer -> 52.dp; else -> 56.dp }
        val skipIcon = when { fullscreen -> 44.dp; compactPlayer -> 34.dp; else -> 38.dp }
        val playDisc = when { fullscreen -> 88.dp; compactPlayer -> 64.dp; else -> 76.dp }
        val playIcon = when { fullscreen -> 52.dp; compactPlayer -> 40.dp; else -> 46.dp }
        val transportGap = when { fullscreen -> 28.dp; compactPlayer -> 16.dp; else -> 22.dp }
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
                .padding(top = 56.dp)
                .background(Color.Black.copy(alpha = .68f), playerBowChip)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$gestureLabel ${PlaybackLoadingRules.percentLabel(gestureFraction)}",
                color = Color.White, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            ProgressLine(gestureFraction, Modifier.width(120.dp).height(3.dp))
        }
        // 双击提示落在被点的一侧（左快退/右快进），不居中让人猜方向。
        if (seekHint.isNotBlank()) Text(seekHint, color = Color.White, fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.align(
                    if (seekHintSide < 0) Alignment.CenterStart else Alignment.CenterEnd)
                .padding(horizontal = 28.dp)
                .background(Color.Black.copy(alpha = .62f), playerBowChip)
                .padding(horizontal = 14.dp, vertical = 9.dp))
        if (boosting) Text("${PlaybackSpeedRules.label(hold)} 加速中", color = Color.White, fontSize = 12.sp,
            modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(8.dp).background(Color.Black.copy(alpha = .6f), playerBowChip).padding(8.dp))
        // 锁定后解锁键落右下拇指区（旧版屏幕中右，单手够不着）。
        if (visible && locked) TransportIcon(dev.yingzhou.app.ui.appGlyph("lock"), "解锁控件", { locked = false; interaction++ },
            Modifier.align(Alignment.BottomEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .padding(16.dp), target = 56.dp, disc = true)
        if (feedback != null && (!visible || locked)) PlaybackFeedback(feedback, feedbackLoading,
            Modifier.align(Alignment.Center).padding(horizontal = 24.dp))
        if (visible && !locked && !loading) {
            // 遮罩只压上下带，画面中央不糊（旧版中段 .56 遮挡）。
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                0f to Color.Black.copy(alpha = .72f), .22f to Color.Transparent,
                .78f to Color.Transparent, 1f to Color.Black.copy(alpha = .78f)
            )))
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = if (fullscreen) 10.dp else 4.dp)) {
                // 顶栏：左返回+片名/集名两行，右弹幕状态键+功能
                // （全屏另加锁定）。弹幕键面写明开/关，不只靠变色。
                Row(Modifier.fillMaxWidth().height(if (compactPlayer) 48.dp else 56.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    TransportIcon(dev.yingzhou.app.ui.appGlyph("left"), "返回", { action(onBack) }, iconSize = 26.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                        if (display.showTitle) Text(item?.title?.ifBlank { "正在加载…" } ?: "正在加载…",
                            color = Color.White, fontSize = if (fullscreen) 16.sp else 14.sp,
                            lineHeight = 19.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val info = listOfNotNull(
                            item?.episodeName?.takeIf { it.isNotBlank() },
                            resolution.takeIf { display.showResolution && it.isNotBlank() },
                            clock.takeIf { display.showClock },
                            battery.takeIf { display.showBattery },
                        ).filter { it.isNotBlank() }
                        if (compactFeedback && feedback != null) Text(feedback, color = Color.White, fontSize = 11.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        else if (info.isNotEmpty()) Text(info.joinToString("  ·  "),
                            color = Color.White.copy(alpha = .8f), fontSize = 11.sp,
                            lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Row(Modifier.playerGlassDock().padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        DockPill(
                            icon = if (display.showDanmaku)
                                dev.yingzhou.app.ui.appGlyph("danmaku")
                            else dev.yingzhou.app.ui.appGlyph("danmaku-off"),
                            label = PlayerLayoutRules.danmakuTopLabel(display.showDanmaku),
                            description = if (display.showDanmaku) "关闭弹幕" else "开启弹幕",
                            active = display.showDanmaku,
                        ) { action(onDanmaku) }
                        if (fullscreen) TransportIcon(
                            dev.yingzhou.app.ui.appGlyph("unlock"), "锁定控件",
                            { locked = true; interaction++ }, target = 48.dp, textLabel = "锁定")
                        TransportIcon(dev.yingzhou.app.ui.appGlyph("settings"), "播放功能",
                            { action(onOptions) }, target = 48.dp, textLabel = "功能")
                    }
                }
                Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    if (feedback != null && !compactFeedback) PlaybackFeedback(feedback, feedbackLoading,
                        Modifier.fillMaxWidth().padding(horizontal = 4.dp))
                    if (!loading) Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        TransportIcon(dev.yingzhou.app.ui.appGlyph("previous-filled"), "上一集", { action(onPrevious) },
                            enabled = canPrevious, iconSize = skipIcon,
                            target = skipDisc, haptic = true)
                        Spacer(Modifier.width(transportGap))
                        TransportIcon(if (playing) dev.yingzhou.app.ui.appGlyph("pause-filled") else dev.yingzhou.app.ui.appGlyph("play-filled"),
                            if (playing) "暂停" else "播放", {
                                action { if (player.playWhenReady) player.pause() else player.play() }
                            }, iconSize = playIcon, target = playDisc, solid = true, haptic = true)
                        Spacer(Modifier.width(transportGap))
                        TransportIcon(dev.yingzhou.app.ui.appGlyph("next-filled"), "下一集", { action(onNext) },
                            enabled = canNext, iconSize = skipIcon,
                            target = skipDisc, haptic = true)
                    }
                }
                // 底部 dock 一舱两行（竖屏/全屏同骨架）：上行进度
                // （已播时间+进度条+总时长），下行行动（选集宽键显
                // 当前集 / 倍速显当前值 / 字幕 / 全屏或退出）。
                // 旧版进度行与六键 dock 分离、全屏另起一套横滑 dock，
                // 现合并为同一结构；线路入口并入选集面板顶部。
                Box(Modifier.fillMaxWidth()) {
                    PlayerWaterlines(Modifier.align(Alignment.TopEnd)
                        .size(width = 120.dp, height = 12.dp).padding(end = 14.dp))
                    Column(Modifier.fillMaxWidth().playerGlassDock()
                        .padding(horizontal = 10.dp, vertical = 2.dp)) {
                        Row(Modifier.fillMaxWidth()
                            .height(if (compactPlayer) 44.dp else 50.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            val preview = seek?.let { seekPosition(it, duration) } ?: position
                            val elapsed = videoTime(preview)
                            val total = videoTime(duration)
                            if (display.showTime) Text(elapsed, color = Color.White,
                                fontSize = 13.sp, fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold, maxLines = 1)
                            if (display.showProgress) {
                                PlaybackSeekBar(
                                    fraction = seek ?: progressFraction(position, duration),
                                    enabled = seekable, description = "$elapsed / $total",
                                    interactions = sliderInteraction,
                                    active = seek != null || dragging || pressing,
                                    onChange = { seek = it; interaction++ },
                                    onFinish = {
                                        val fraction = seek
                                        seek = null
                                        val length = player.duration
                                        if (fraction != null && length > 0 && player.canSeekInItem()) {
                                            position = seekPosition(fraction, length)
                                            player.seekTo(position)
                                        }
                                    },
                                    barHeight = if (compactPlayer) 44.dp else 50.dp,
                                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                                )
                            } else Spacer(Modifier.weight(1f))
                            if (display.showTime) Text(total,
                                color = Color.White.copy(alpha = .75f), fontSize = 13.sp,
                                fontFamily = FontFamily.Monospace, maxLines = 1)
                        }
                        Row(Modifier.fillMaxWidth().height(54.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            // 选集宽键：显当前集名，点开选集/线路面板
                            // （竖屏底部抽屉、全屏右侧抽屉，不退全屏）。
                            DockPill(
                                icon = dev.yingzhou.app.ui.appGlyph("list"),
                                label = PlayerLayoutRules.episodeDockLabel(
                                    item?.episodeName.orEmpty(),
                                    item?.groups?.getOrNull(item.groupIndex)
                                        ?.episodes?.size ?: 0),
                                description = "选集与线路",
                                active = true,
                                modifier = Modifier.weight(1f),
                            ) { action(onEpisodes) }
                            DockPill(
                                icon = dev.yingzhou.app.ui.appGlyph("speed"),
                                label = PlayerLayoutRules.speedDockLabel(currentSpeed),
                                description = "播放速度，当前 ${PlayerLayoutRules.speedDockLabel(currentSpeed)}",
                            ) { action(onSpeed) }
                            DockPill(
                                icon = dev.yingzhou.app.ui.appGlyph("subtitle"),
                                label = "字幕",
                                description = if (subtitlesOn) "关闭字幕" else "开启字幕",
                                active = subtitlesOn,
                            ) { action(onSubtitle) }
                            DockPill(
                                icon = dev.yingzhou.app.ui.appGlyph(
                                    if (fullscreen) "fullscreen-exit" else "fullscreen"),
                                label = if (fullscreen) "退出" else "全屏",
                                description = if (fullscreen) "退出全屏" else "横屏全屏",
                                emphasized = true,
                            ) { action(onFullscreen) }
                        }
                    }
                }
            }
            // 拖动预览气泡浮层：大字时间 + 相对位移，松手才真正 seek。
            // 浮在进度行上方，不占流内高度，竖屏小窗拖动时不挤压中央键。
            if (seek != null && duration > 0) {
                val target = seekPosition(seek!!, duration)
                val deltaSec = (target - position) / 1000
                val delta = if (deltaSec == 0L) "" else
                    "  ${if (deltaSec > 0) "+" else "-"}${kotlin.math.abs(deltaSec)}秒"
                Text("${videoTime(target)} / ${videoTime(duration)}$delta",
                    color = Color.White, fontSize = 21.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                        .padding(bottom = when { compactPlayer -> 118.dp; else -> 132.dp })
                        .background(Color.Black.copy(alpha = .72f), playerBowChip)
                        .border(1.dp, Color.White.copy(alpha = .22f), playerBowChip)
                        .padding(horizontal = 18.dp, vertical = 10.dp))
            }
        }
        if (progressAlwaysVisible && !visible && duration > 0) {
            val fraction = progressFraction(position, duration)
            ProgressLine(fraction, Modifier.align(Alignment.BottomCenter).height(2.dp).progressSemantics(fraction))
        }
    }
}

private fun Player.canSeekInItem(): Boolean =
    isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM) && isCurrentMediaItemSeekable

private fun progressFraction(position: Long, duration: Long): Float =
    if (duration > 0) (position.toDouble() / duration).toFloat().coerceIn(0f, 1f) else 0f

private fun seekPosition(fraction: Float, duration: Long): Long =
    (fraction.coerceIn(0f, 1f).toDouble() * duration.coerceAtLeast(0)).toLong()

// Customize only the visuals: Slider keeps tap/drag, keyboard and accessibility actions.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaybackSeekBar(
    fraction: Float, enabled: Boolean, description: String, interactions: MutableInteractionSource,
    onChange: (Float) -> Unit, onFinish: () -> Unit, modifier: Modifier = Modifier,
    active: Boolean = false, barHeight: Dp = 56.dp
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
            Box(Modifier.wrapContentSize().size(if (active) 28.dp else 21.dp).then(if (focused) Modifier.graphicsLayer {
                scaleX = 1.35f
                scaleY = 1.35f
            } else Modifier).background(
                Color.White.copy(alpha = if (enabled) 1f else .5f), playerBowChip
            ).border(2.dp, Color.Black.copy(alpha = .35f), playerBowChip))
        },
        track = { ProgressLine(fraction, Modifier.wrapContentHeight().height(if (active) 8.dp else 6.dp)) }
    )
}

@Composable
private fun ProgressLine(fraction: Float, modifier: Modifier) {
    // 水痕进度：轨道船头形，已播段白→透渐变如船尾水痕。
    Box(modifier.fillMaxWidth().clip(playerBowChip)
        .background(Color.White.copy(alpha = .26f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).clip(playerBowChip)
            .background(Brush.horizontalGradient(listOf(
                Color.White.copy(alpha = .72f), Color.White))))
    }
}

/**
 * dock/顶栏横向药丸键：图标+文字同行，键面显真实状态
 * （当前集名/当前倍速/弹幕开-关），不再是图标下小字让人猜。
 */
@Composable
private fun DockPill(
    icon: ImageVector, label: String, description: String,
    modifier: Modifier = Modifier, active: Boolean = false,
    emphasized: Boolean = false, onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val tint = Color.White.copy(alpha = if (active || emphasized) 1f else .72f)
    Row(
        modifier.heightIn(min = 48.dp)
            .yzPressScale(interaction, .94f)
            .clip(playerBowChip)
            .background(Color.White.copy(alpha = when {
                emphasized -> .24f
                active -> .16f
                else -> .07f
            }))
            .border(1.dp, Color.White.copy(alpha = if (emphasized) .4f else .18f),
                playerBowChip)
            .semantics { contentDescription = description }
            .clickable(
                interactionSource = interaction, indication = null,
                role = androidx.compose.ui.semantics.Role.Button,
                onClickLabel = description) { onClick() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, Modifier.size(19.dp), tint = tint)
        Spacer(Modifier.width(6.dp))
        Text(label, color = tint, fontSize = 13.sp,
            fontWeight = if (active || emphasized) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TransportIcon(
    icon: ImageVector, label: String, click: () -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, iconSize: Dp = 22.dp, target: Dp = 48.dp, angle: Float = 0f,
    dimmed: Boolean = false, textLabel: String? = null, disc: Boolean = false,
    emphasized: Boolean = false, haptic: Boolean = false, solid: Boolean = false
) {
    val tint = if (solid) Color(0xFF14181F)
        else Color.White.copy(alpha = when { !enabled -> .36f; dimmed -> .45f; else -> 1f })
    // 37：播放层全部键统一按压缩放（disc 大键 .93、图标小键 .88、
    // 带字 dock 键 .92）；播放/暂停另加轻触感确认生效，其余键不震。
    val interaction = remember { MutableInteractionSource() }
    val tapHaptic = rememberYzTapHaptic()
    val pressClick = { if (haptic) tapHaptic(); click() }
    if (textLabel == null) {
        // 圆盘圆角随尺寸缩放（固定 26/10dp 在 56dp 小圆盘上会变方块）。
        val discShape = RoundedCornerShape(
            topStart = target * .36f, topEnd = target * .14f,
            bottomEnd = target * .36f, bottomStart = target * .14f)
        IconButton(onClick = pressClick, enabled = enabled, interactionSource = interaction,
            modifier = modifier.size(target).yzPressScale(interaction, if (disc) .93f else .88f)
            .then(when {
                solid -> Modifier.background(Color.White, CircleShape)
                    .border(1.dp, Color.White.copy(alpha = .6f), CircleShape)
                disc -> Modifier.background(
                    Brush.linearGradient(listOf(
                        Color.White.copy(alpha = .20f), Color.Black.copy(alpha = .48f))),
                    discShape)
                    .border(1.dp, Color.White.copy(alpha = .38f), discShape)
                else -> Modifier
            })) {
            Icon(icon, label, Modifier.size(iconSize).rotate(angle), tint = tint)
        }
    } else {
        // 图标+文字：用户不用猜功能键是干什么的。
        IconButton(onClick = pressClick, enabled = enabled, interactionSource = interaction,
            modifier = modifier.width(target).height(54.dp).yzPressScale(interaction, .92f)
                .then(if (emphasized) Modifier.clip(playerBowChip)
                    .background(Color.White.copy(alpha = .20f))
                    .border(1.dp, Color.White.copy(alpha = .34f), playerBowChip)
                    else Modifier)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(icon, label, Modifier.size(if (emphasized) 24.dp else 21.dp)
                    .rotate(angle), tint = tint)
                Text(textLabel, color = tint, fontSize = 10.sp, lineHeight = 12.sp,
                    fontWeight = if (emphasized) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1)
            }
        }
    }
}

@Composable
private fun PlaybackFeedback(text: String, loading: Boolean, modifier: Modifier = Modifier) {
    Row(modifier.heightIn(min = 32.dp).background(Color.Black.copy(alpha = .68f), playerBowChip)
        .padding(horizontal = 10.dp, vertical = 4.dp), horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(14.dp), color = Color.White, strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
private fun videoTime(ms: Long): String = PlaybackChainRules.clock(ms)
