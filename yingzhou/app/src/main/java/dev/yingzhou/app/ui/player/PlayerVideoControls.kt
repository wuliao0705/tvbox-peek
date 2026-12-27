package dev.yingzhou.app.ui.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.BatteryManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import dev.yingzhou.app.ui.yzLiquidEdgeBrush
import dev.yingzhou.app.ui.yzLiquidSheenBrush
import dev.yingzhou.app.ui.yzPressScale
import dev.yingzhou.app.ui.YzMarqueeText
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
 * （返回/片名集名/时钟电量，同一种无底键；更多恒右上角、选集恒左下角，内核与播放信息在更多面板内）→
 * 中央（上下集实心大图标+半透明暗盘，播放唯一实心白圆）→ 底部
 * 进度行（时间合并左侧、进度条吃满宽度、已播段主题强调色）+
 * 行动行（选集显当前集/倍速显当前值/字幕/全屏，无底文字键，
 * 开着的状态走强调色）。回调签名不变（仅新增带默认值的
 * subtitlesAvailable 可选参数）。
 *
 * 2026-12-23 对照知名播放器补齐（学长处不照抄，详见优化报告）：
 * 进度条缓冲段+剩余时长、双击同侧累加+侧边压暗提示、中间双击
 * 播放/暂停闪标、横滑进度预览松手才跳、长按倍速松手恢复显隐且
 * 不高于当前倍速不装加速、时钟电量只在全屏、字幕无轨置灰、
 * 拖动气泡跟拇指、自动隐藏 3.5 秒且暂停/拖动/横滑/加速中常显。
 */
private val playerPill = RoundedCornerShape(999.dp)

/** 压在视频上的文字阴影：亮画面上保可读，不靠给每颗键套盒子。 */
private val playerTextShadow = TextStyle(
    shadow = Shadow(Color.Black.copy(alpha = .65f), Offset(0f, 1f), 6f))

@Composable
fun PlayerVideoControls(player: Player, item: PlaybackItem?, fullscreen: Boolean,
    canPrevious: Boolean, canNext: Boolean, holdSpeed: Float, display: PlaybackDisplayOptions,
    onBack: () -> Unit, onPrevious: () -> Unit, onNext: () -> Unit, onFullscreen: () -> Unit,
    onOptions: () -> Unit, onEpisodes: () -> Unit,
    kernelId: String = "exo",
    // 内核小下拉（哥哥 2026-12-26）：点内核名只弹锚定小筛选，
    // 不跳转页面；选中当场切、失败回滚由调用方 selectKernelSelection。
    kernelSelection: String = kernelId,
    kernelCapabilities: List<dev.yingzhou.app.player.kernel.KernelCapability> = emptyList(),
    onSelectKernel: (String) -> Unit = {}, onInfo: () -> Unit = {},
    onVisibleChanged: (Boolean) -> Unit = {}, modifier: Modifier = Modifier,
    feedback: String? = null, feedbackLoading: Boolean = false,
    progressAlwaysVisible: Boolean = false,
    onSpeed: () -> Unit = {}, currentSpeed: Float = 1f,
    loading: Boolean = false, onSubtitle: () -> Unit = {},
    subtitlesOn: Boolean = false, subtitlesAvailable: Boolean = true,
    // 优化58 路1：全屏键无障碍描述按目标形态（竖屏/横屏全屏），不再写死横屏。
    fullscreenDescription: String = if (fullscreen) "退出全屏" else "横屏全屏",
    // 优化59 路C：横屏全屏沉浸徽章行（豆瓣/TMDB/画质/线路），
    // 由播放页按 PlayerImmersiveBadgeRules 组装；空表整行不摆。
    immersiveBadges: List<PlayerImmersiveBadgeRules.Badge> = emptyList(),
    // 参考录屏重构：定时/比例真回调（面板同源），投屏无接线不摆假键。
    onTimer: () -> Unit = {}, timerLabel: String = "",
    // 横屏行动行字幕开关/音轨选择真键（与功能面板同源回调）。
    onAudioTrack: () -> Unit = {},
    onRatio: () -> Unit = {}, ratioLabel: String = "比例",
    // 横屏底边弹幕开关真键（哥哥 2026-12-26：横屏缺弹幕），与功能面板同源。
    onDanmaku: () -> Unit = {}, danmakuOn: Boolean = false,
    centerOverlay: @Composable () -> Unit = {}) {
    val context = LocalContext.current
    var visible by remember { mutableStateOf(true) }
    var locked by remember { mutableStateOf(false) }
    var interaction by remember { mutableIntStateOf(0) }
    var boosting by remember(player) { mutableStateOf(false) }
    val boost = remember(player) { HoldSpeedSession({ player.playbackParameters.speed }, { player.setPlaybackSpeed(it) }) }
    val hold by rememberUpdatedState(holdSpeed)
    var position by remember { mutableLongStateOf(0) }
    var buffered by remember { mutableLongStateOf(0) }
    var duration by remember { mutableLongStateOf(0) }
    var playing by remember { mutableStateOf(player.playWhenReady) }
    var resolution by remember { mutableStateOf("") }
    var codecBadges by remember { mutableStateOf<List<String>>(emptyList()) }
    var netSpeed by remember { mutableStateOf("") }
    var buffering by remember { mutableStateOf(false) }
    var clock by remember { mutableStateOf("") }
    var battery by remember { mutableStateOf("") }
    var seekable by remember(player) { mutableStateOf(false) }
    // 直播形态：无选集/快进退/倍速语义，底边只留线路·弹幕·全屏。
    val isLive = dev.yingzhou.app.player.LiveDolbyRules
        .isLiveSourceKind(item?.sourceKind)
    var seekHint by remember { mutableStateOf("") }
    var seekHintSide by remember { mutableIntStateOf(0) }
    var seekHintTick by remember { mutableIntStateOf(0) }
    // 左半屏竖滑亮度 / 右半屏竖滑音量，指示条短暂显示。
    var gestureLabel by remember { mutableStateOf("") }
    var gestureFraction by remember { mutableFloatStateOf(0f) }
    var gestureTick by remember { mutableIntStateOf(0) }
    // 双击同侧连点累加（10→20→30…封顶 90 秒）；中间双击播放/暂停闪标。
    var lastTapSide by remember { mutableIntStateOf(0) }
    var lastTapSeconds by remember { mutableIntStateOf(0) }
    var lastTapAtMs by remember { mutableLongStateOf(0L) }
    var playFlash by remember { mutableStateOf<Boolean?>(null) }
    var playFlashTick by remember { mutableIntStateOf(0) }
    // 横滑进度预览目标（松手才真正 seek，取消不跳）。
    var swipeTarget by remember { mutableStateOf<Long?>(null) }
    var swipeStart by remember { mutableLongStateOf(0L) }
    var visibleBeforeBoost by remember { mutableStateOf(true) }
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
        var lastRx = android.net.TrafficStats.getUidRxBytes(android.os.Process.myUid())
        var lastRxAt = android.os.SystemClock.elapsedRealtime()
        while (isActive) {
            playing = player.playWhenReady
            if (progressNeeded) {
                position = player.currentPosition.coerceAtLeast(0)
                buffered = player.bufferedPosition.coerceAtLeast(0)
                duration = player.duration.coerceAtLeast(0)
                seekable = duration > 0 && player.canSeekInItem()
                val video = player.videoSize
                resolution = if (video.width > 0 && video.height > 0) "${video.width} × ${video.height}" else ""
                buffering = player.playbackState == Player.STATE_BUFFERING
                // 参考顶栏编码徽章：只认当前选中轨道真实 Format。
                runCatching {
                    val groups = player.currentTracks.groups
                    fun fmt(type: Int) = groups.filter { it.type == type }
                        .firstNotNullOfOrNull { g ->
                            (0 until g.length).firstOrNull { g.isTrackSelected(it) }
                                ?.let { g.getTrackFormat(it) }
                        }
                    val vf = fmt(androidx.media3.common.C.TRACK_TYPE_VIDEO)
                    val af = fmt(androidx.media3.common.C.TRACK_TYPE_AUDIO)
                    // 字幕徽章认真实字幕轨（选中优先，其次任一可用轨语言）。
                    val textGroups = groups.filter {
                        it.type == androidx.media3.common.C.TRACK_TYPE_TEXT }
                    val subtitleFormat = fmt(androidx.media3.common.C.TRACK_TYPE_TEXT)
                        ?: textGroups.firstNotNullOfOrNull { g ->
                            (0 until g.length).firstOrNull { g.isTrackSupported(it) }
                                ?.let { g.getTrackFormat(it) }
                        }
                    codecBadges = PlayerReferenceChromeRules.codecBadges(
                        vf?.width ?: video.width, vf?.height ?: video.height,
                        vf?.sampleMimeType, vf?.codecs,
                        vf?.colorInfo?.colorTransfer ?: -1,
                        af?.sampleMimeType, af?.codecs, af?.channelCount ?: 0,
                        subtitle = PlayerReferenceChromeRules.subtitleLabel(
                            subtitleFormat?.language, subtitleFormat != null))
                }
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
            if (progressNeeded) {
                val nowRx = android.net.TrafficStats.getUidRxBytes(android.os.Process.myUid())
                val nowAt = android.os.SystemClock.elapsedRealtime()
                val dt = nowAt - lastRxAt
                if (dt >= 1000 && lastRx >= 0 && nowRx >= lastRx) {
                    netSpeed = PlayerReferenceChromeRules.networkSpeedLabel(
                        (nowRx - lastRx) * 1000 / dt).orEmpty()
                    lastRx = nowRx; lastRxAt = nowAt
                } else if (dt >= 1000) { lastRx = nowRx; lastRxAt = nowAt }
            }
            delay(250)
        }
    }
    // 加载中不自动隐藏（遮罩盖着时计时照跑，出画后控件已消失）；
    // 加载结束/切横竖屏当场亮控件，用户不用先盲点一下找键。
    LaunchedEffect(loading, fullscreen) {
        if (!loading) { visible = true; interaction++ }
    }
    LaunchedEffect(visible, interaction, playing, dragging, pressing, seek, swipeTarget, boosting, loading) {
        val hideDelay = PlayerControlsRules.autoHideDelayMs(
            playing, dragging || pressing || seek != null, swipeTarget != null, boosting)
        if (visible && !loading && hideDelay >= 0) {
            delay(hideDelay)
            visible = false
        }
    }
    LaunchedEffect(playFlashTick) {
        if (playFlashTick > 0) { delay(550); playFlash = null }
    }
    LaunchedEffect(visible, locked) { onVisibleChanged(visible && !locked) }
    LaunchedEffect(seekHintTick) {
        if (seekHintTick > 0) { delay(900); seekHint = "" }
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
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    BoxWithConstraints(modifier.fillMaxSize()) {
        val controlsMaxWidth = maxWidth
        val safePadding = WindowInsets.safeDrawing.asPaddingValues()
        val available = maxHeight - safePadding.calculateTopPadding() - safePadding.calculateBottomPadding()
        val mode = PlayerControlsRules.mode(fullscreen, available.value)
        val m = PlayerControlsRules.metrics(mode)
        val compactFeedback = available < (if (fullscreen) 224.dp else 300.dp)
        Box(Modifier.fillMaxSize().pointerInput(player, locked) {
            detectTapGestures(onTap = { offset ->
                    // 双击快进后同侧续点继续累加（主流播放器手感），
                    // 不当成显隐切换；窗口外/换侧才恢复单击显隐。
                    val now = android.os.SystemClock.uptimeMillis()
                    val zone = PlayerLayoutRules.doubleTapZone(
                        if (size.width > 0) offset.x / size.width else .5f)
                    if (!locked && zone != 0 && zone == lastTapSide &&
                        seekHint.isNotBlank() && player.canSeekInItem() &&
                        now - lastTapAtMs <=
                            PlayerControlsRules.DOUBLE_TAP_ACCUMULATE_WINDOW_MS) {
                        val seconds = PlayerControlsRules.accumulatedDoubleTapSeconds(
                            lastTapSide, lastTapSeconds, zone, now - lastTapAtMs)
                        val delta = PlayerControlsRules.actualDoubleTapDeltaMs(
                            player.currentPosition, player.duration, zone,
                            PlayerControlsRules.DOUBLE_TAP_STEP_SECONDS)
                        if (delta != 0L) {
                            player.seekTo(player.currentPosition + delta)
                            lastTapSeconds = seconds; lastTapAtMs = now
                            seekHint = PlayerControlsRules.doubleTapHintLabel(
                                zone, zone * seconds * 1000L)
                            seekHintSide = zone; seekHintTick++; interaction++
                        }
                    } else {
                        visible = !visible
                    }
                },
                onDoubleTap = { offset ->
                    if (!locked) {
                        val zone = PlayerLayoutRules.doubleTapZone(
                            if (size.width > 0) offset.x / size.width else .5f)
                        when {
                            zone != 0 && player.canSeekInItem() -> {
                                // 同侧连点累加 10→20→30…（封顶 90 秒），
                                // 提示显实际可跳秒数，贴片头片尾不虚报。
                                val now = android.os.SystemClock.uptimeMillis()
                                val seconds = PlayerControlsRules
                                    .accumulatedDoubleTapSeconds(
                                        lastTapSide, lastTapSeconds, zone,
                                        now - lastTapAtMs)
                                val delta = PlayerControlsRules.actualDoubleTapDeltaMs(
                                    player.currentPosition, player.duration, zone,
                                    PlayerControlsRules.DOUBLE_TAP_STEP_SECONDS)
                                if (delta != 0L) {
                                    player.seekTo(player.currentPosition + delta)
                                    lastTapSide = zone
                                    lastTapSeconds = seconds
                                    lastTapAtMs = now
                                    seekHint = PlayerControlsRules.doubleTapHintLabel(
                                        zone,
                                        if (kotlin.math.abs(delta) >=
                                            PlayerControlsRules.DOUBLE_TAP_STEP_SECONDS * 1000L)
                                            zone * seconds * 1000L else delta)
                                    seekHintSide = zone; seekHintTick++
                                }
                            }
                            else -> {
                                val willPlay = !player.playWhenReady
                                if (willPlay) player.play() else player.pause()
                                playFlash = willPlay; playFlashTick++
                                visible = true
                            }
                        }
                        interaction++
                    }
                },
                onLongPress = {
                    // 目标倍速不高于当前倍速时不装加速、不藏控件。
                    if (!locked && PlayerControlsRules.boostEffective(
                            hold, player.playbackParameters.speed)) {
                        visibleBeforeBoost = visible
                        boost.begin(hold); boosting = true; visible = false
                    }
                },
                onPress = { try { tryAwaitRelease() } finally {
                    val wasBoosting = boosting
                    try { boost.end() } finally {
                        boosting = false
                        // 松手恢复长按前的控件显隐，不把人留在无控件状态。
                        if (wasBoosting) visible = visibleBeforeBoost
                    }
                } })
        }.pointerInput(player, locked, mode) {
            var brightnessSide = true
            var fraction = 0f
            var active = false
            detectVerticalDragGestures(
                onDragStart = { offset ->
                    // 优化55：控件可见时顶/底键带不启动竖滑，防误触；
                    // 隐藏时全屏手势区不变（熟悉手势位置不乱动）。
                    active = PlayerControlsRules.gestureStartAllowed(
                        offset.y / density, size.height / density,
                        mode, visible, locked)
                    if (!active) return@detectVerticalDragGestures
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
                    if (active && !locked) {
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
        }.pointerInput(player, locked, mode) {
            // 横滑进度：拖动只预览（气泡显目标/总长/位移），松手才 seek，
            // 取消不跳；与竖滑亮度/音量靠方向锁定仲裁，互不抢手势。
            var startMs = 0L
            var totalDragPx = 0f
            var active = false
            detectHorizontalDragGestures(
                onDragStart = { offset ->
                    active = !locked && player.canSeekInItem() && player.duration > 0 &&
                        PlayerControlsRules.gestureStartAllowed(
                            offset.y / density, size.height / density,
                            mode, visible, locked)
                    startMs = player.currentPosition.coerceAtLeast(0)
                    totalDragPx = 0f
                    if (active) {
                        // 控件隐藏时轮询停写状态，横滑开始先从播放器刷新
                        // 真实时长/缓冲，预览气泡才不会因 stale 状态缺席。
                        position = startMs
                        duration = player.duration.coerceAtLeast(0)
                        buffered = player.bufferedPosition.coerceAtLeast(0)
                        swipeTarget = startMs; swipeStart = startMs
                    }
                },
                onHorizontalDrag = { change, dragAmount ->
                    if (active) {
                        change.consume()
                        totalDragPx += dragAmount
                        swipeTarget = PlayerControlsRules.swipeSeekTargetMs(
                            startMs,
                            if (size.width > 0) totalDragPx / size.width else 0f,
                            player.duration)
                        interaction++
                    }
                },
                onDragEnd = {
                    val target = swipeTarget
                    swipeTarget = null
                    if (active && target != null && player.canSeekInItem()) {
                        position = target
                        player.seekTo(target)
                        interaction++
                    }
                    active = false
                },
                onDragCancel = { swipeTarget = null; active = false })
        })
        centerOverlay()
        if (gestureLabel.isNotBlank()) Column(
            Modifier.align(Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(top = 64.dp)
                .background(Color.Black.copy(alpha = .58f), playerPill)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(dev.yingzhou.app.ui.appGlyph(
                    if (gestureLabel == "亮度") "sun" else "speaker"),
                    contentDescription = null, Modifier.size(16.dp), tint = Color.White)
                Spacer(Modifier.width(6.dp))
                Text("$gestureLabel ${PlaybackLoadingRules.percentLabel(gestureFraction)}",
                    color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(7.dp))
            ProgressLine(gestureFraction, accent, Modifier.width(120.dp).height(3.dp))
        }
        // 双击提示落在被点的一侧三分之一并压暗该侧，方向一眼可辨；
        // 累加秒数写在提示里，连点时数字跟着涨。
        if (seekHint.isNotBlank()) Box(
            Modifier.align(if (seekHintSide < 0) Alignment.CenterStart
                else Alignment.CenterEnd)
                .fillMaxHeight().width(controlsMaxWidth / 3)
                .background(Brush.horizontalGradient(
                    if (seekHintSide < 0)
                        listOf(Color.Black.copy(alpha = .34f), Color.Transparent)
                    else
                        listOf(Color.Transparent, Color.Black.copy(alpha = .34f)))),
            contentAlignment = Alignment.Center) {
            Text(seekHint, color = Color.White, fontSize = PlayerControlsRules.SEEK_HINT_SP.sp,
                fontWeight = FontWeight.Bold, style = playerTextShadow,
                modifier = Modifier.background(Color.Black.copy(alpha = .5f), playerPill)
                    .padding(horizontal = 14.dp, vertical = 8.dp))
        }
        // 中间双击播放/暂停闪标：动作结果当场可见，不靠猜状态。
        if (playFlash != null) {
            // 闪标自 .82 放大到 1：动作结果当场可见且有落点感。
            val flashScale = remember(playFlashTick) {
                androidx.compose.animation.core.Animatable(.82f) }
            LaunchedEffect(playFlashTick) {
                flashScale.animateTo(1f,
                    tween(PlayerControlsRules.FEEDBACK_ENTER_MS)) }
            Box(
            Modifier.align(Alignment.Center).size(64.dp)
                .graphicsLayer { scaleX = flashScale.value; scaleY = flashScale.value }
                .background(Color.Black.copy(alpha = .5f), CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(dev.yingzhou.app.ui.appGlyph(
                if (playFlash == true) "play-filled" else "pause-filled"),
                contentDescription = null, Modifier.size(30.dp), tint = Color.White)
            }
        }
        // 横滑预览气泡：目标 / 总长 + 相对位移，松手才真正跳转。
        if (swipeTarget != null && duration > 0) {
            val target = swipeTarget!!
            val delta = PlayerControlsRules.seekDeltaLabel(target - swipeStart)
            Column(Modifier.align(Alignment.Center)
                .background(Color.Black.copy(alpha = .62f), playerPill)
                .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(buildAnnotatedString {
                    append("${videoTime(target)} / ${videoTime(duration)}")
                    if (delta.isNotBlank()) withStyle(SpanStyle(color = accent)) {
                        append("  $delta")
                    }
                }, color = Color.White, fontSize = PlayerControlsRules.FEEDBACK_SP.sp,
                    fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                ProgressLine(PlayerControlsRules.progressFraction(target, duration),
                    accent, Modifier.width(144.dp).height(3.dp),
                    bufferedFraction = PlayerControlsRules.bufferedFraction(
                        buffered, duration,
                        PlayerControlsRules.progressFraction(target, duration)))
            }
        }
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
                .padding(12.dp), target = 48.dp, iconSize = PlayerControlsRules.TOP_ICON_DP.dp, discAlpha = .45f)
        if (feedback != null && (!visible || locked)) PlaybackFeedback(feedback, feedbackLoading,
            Modifier.align(Alignment.Center).padding(horizontal = 24.dp))
        AnimatedVisibility(
            visible = visible && !locked && !loading,
            // 优化55 动效令牌：淡入不过冲 + 空间上移 spring 轻微过冲；
            // 加载结束控件淡入如影院熄灯（Infuse 长处），退场更快不拖沓。
            enter = fadeIn(tween(PlayerControlsRules.CHROME_ENTER_MS)) +
                slideInVertically(spring(
                    dampingRatio = PlayerControlsRules.CHROME_SPRING_DAMPING,
                    stiffness = PlayerControlsRules.CHROME_SPRING_STIFFNESS)) {
                    (PlayerControlsRules.chromeSlideOffsetDp(
                        available.value) * density).toInt() },
            exit = fadeOut(tween(PlayerControlsRules.CHROME_EXIT_MS)) +
                slideOutVertically(tween(PlayerControlsRules.CHROME_EXIT_MS)) {
                    (PlayerControlsRules.chromeSlideOffsetDp(
                        available.value) * density).toInt() },
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize()) {
                // 压暗带只盖上下边缘（固定高三段渐变，优化58 路3
                // 克制化：峰值压低、中段过渡，画面中央不糊、不拉色带；
                // 文字可读靠压暗+阴影双保底，不给每颗键套盒子。
                Box(Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    // 徽章行在场时压暗带顺延一截，徽章不压在亮画面上。
                    .height((m.scrimTop +
                        if (PlayerControlsRules.showBadgeRow(mode) && (immersiveBadges.isNotEmpty() || codecBadges.isNotEmpty())) 34 else 0).dp)
                    .background(Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = .48f),
                        .55f to Color.Black.copy(alpha = .22f),
                        1f to Color.Transparent)))
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .height(m.scrimBottom.dp)
                    .background(Brush.verticalGradient(
                        0f to Color.Transparent,
                        .45f to Color.Black.copy(alpha = .28f),
                        1f to Color.Black.copy(alpha = .60f))))
                // 底边玻璃条左右下三边贴边：列不再统一横向内缩，
                // 顶栏/进度行各自贴边边距，行动行通栏贴底。
                Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    // 顶栏一行同解剖：返回 / 片名+集名 / 时钟电量
                    // 小字 / 右上角恒更多；顶右不摆切换播放源/
                    // 播放信息（哥哥 2026-12-26）。优化59 路C：全屏也保留左上
                    // 返回键（预览口径）——点它走同一返回链先退全屏
                    // 回分屏，再返回落小窗，不靠系统手势猜出口；
                    // 行动行「退出」保留拇指区同义入口。
                    Row(Modifier.fillMaxWidth().height(m.topBarHeight.dp)
                        .padding(horizontal = m.horizontalPadding.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        // 左上贴最边上（哥哥 2026-12-26，竖横屏一样）：
                        // 返回图标在 48 触控区内靠左对齐，剧名左移贴近，
                        // 边距只剩 horizontalPadding（竖 2 / 横 4）。
                        PlayerIconButton(
                            dev.yingzhou.app.ui.appGlyph("left"),
                            if (fullscreen) "退出全屏" else "返回",
                            { action(onBack) }, target = 48.dp, iconSize = PlayerControlsRules.TOP_ICON_DP.dp,
                            iconAlignment = Alignment.CenterStart)
                        Column(Modifier.weight(1f).padding(start = 2.dp, end = 4.dp)) {
                            // 长剧名单向跑马灯看完整，不省略号截断；
                            // 更多恒右上角不被长标题挤走（标题列 weight）。
                            if (display.showTitle) YzMarqueeText(
                                item?.title?.ifBlank { "正在加载…" } ?: "正在加载…",
                                style = playerTextShadow.copy(
                                    fontSize = m.titleSp.sp,
                                    lineHeight = (m.titleSp + 4).sp),
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                modifier = Modifier.fillMaxWidth())
                            // 非 1x 倍速/字幕开着是状态不是目标：写进
                            // 副行短时可见，不占一级平面目标数。
                            val meta = listOf(
                                PlayerControlsRules.metaLine(
                                    item?.episodeName,
                                    if (display.showResolution) resolution else ""),
                                if (PlayerControlsRules.speedActive(currentSpeed)) {
                                    PlayerLayoutRules.speedDockLabel(currentSpeed)
                                } else {
                                    ""
                                },
                                if (subtitlesOn) "字幕开" else "",
                                // 紧凑档徽章并入副行（不单独成行防重叠）。
                                if (!PlayerControlsRules.showBadgeRow(mode))
                                    (immersiveBadges.map { it.label } + codecBadges)
                                        .distinct().joinToString(" · ") else "",
                            ).filter { it.isNotBlank() }.joinToString("  ·  ")
                            when {
                                compactFeedback && feedback != null -> YzMarqueeText(
                                    feedback,
                                    style = playerTextShadow.copy(
                                        fontSize = 12.sp, lineHeight = 16.sp),
                                    color = Color.White.copy(alpha = .85f),
                                    modifier = Modifier.fillMaxWidth())
                                meta.isNotBlank() -> YzMarqueeText(
                                    meta,
                                    style = playerTextShadow.copy(
                                        fontSize = 11.sp, lineHeight = 14.sp),
                                    color = Color.White.copy(alpha = .75f),
                                    modifier = Modifier.fillMaxWidth())
                            }
                        }
                        val clockBattery = if (PlayerControlsRules.showClockBattery(mode))
                            PlayerControlsRules.clockBatteryLine(
                                if (display.showClock) clock else "",
                                if (display.showBattery) battery else "")
                        else ""
                        if (clockBattery.isNotBlank()) Text(clockBattery,
                            color = Color.White.copy(alpha = .75f), fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace, style = playerTextShadow,
                            maxLines = 1, modifier = Modifier.padding(end = 2.dp))
                        // 更多恒右上角贴最边（哥哥 2026-12-26 定）：
                        // 选集移左下角底边首位，顶右不再被选集长文案挤出屏。
                        PlayerTextAction(
                            iconName = "settings", label = "更多",
                            description = "更多播放功能", seed = "更多",
                            active = false, accent = accent,
                            iconSize = m.actionIcon.dp, labelSp = m.actionLabelSp,
                        ) { action(onOptions) }
                    }
                    // 优化59 路C 横屏全屏沉浸徽章行：压在顶栏渐变
                    // 压暗带内、与片名左对齐（让开返回键宽），玻璃
                    // 小片无面板盒子；无数据整行消失不占高。
                    // 徽章都显示：横滑容纳全部，不截断不折叠。
                    if (PlayerControlsRules.showBadgeRow(mode) && (immersiveBadges.isNotEmpty() || codecBadges.isNotEmpty())) Row(
                        Modifier.fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(start = 36.dp, end = 2.dp, top = 2.dp, bottom = 2.dp)
                            .semantics {
                                contentDescription = immersiveBadges
                                    .joinToString("，") { it.label }
                            },
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        // 真实轨道徽章在场时文本画质/编码让位，同名不重复摆。
                        immersiveBadges.filter { badge ->
                            PlayerReferenceChromeRules.keepImmersiveKind(
                                badge.kind.name, codecBadges.size) &&
                                badge.label !in codecBadges
                        }.forEach { badge ->
                            ImmersiveBadgeChip(badge, accent)
                        }
                        codecBadges.forEach { label ->
                            ImmersiveBadgeChip(
                                PlayerImmersiveBadgeRules.Badge(
                                    label, PlayerImmersiveBadgeRules.Kind.CODEC), accent)
                        }
                        if ((buffering || loading) && netSpeed.isNotBlank()) Text(
                            netSpeed, color = Color.White.copy(alpha = .8f),
                            fontSize = 11.5.sp, fontFamily = FontFamily.Monospace,
                            style = playerTextShadow, maxLines = 1)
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
                                discSize = PlayerControlsRules.centerDiscDp(mode, false).dp,
                                discAlpha = if (canPrevious) .30f else .14f, haptic = true)
                            Spacer(Modifier.width(m.centerGap.dp))
                            PlayerIconButton(
                                if (playing) dev.yingzhou.app.ui.appGlyph("pause-filled")
                                else dev.yingzhou.app.ui.appGlyph("play-filled"),
                                if (playing) "暂停" else "播放",
                                { action { if (player.playWhenReady) player.pause() else player.play() } },
                                target = m.playDisc.dp, iconSize = m.playIcon.dp,
                                discSize = PlayerControlsRules.centerDiscDp(mode, true).dp,
                                solid = true, haptic = true)
                            Spacer(Modifier.width(m.centerGap.dp))
                            PlayerIconButton(dev.yingzhou.app.ui.appGlyph("next-filled"),
                                "下一集", { action(onNext) }, enabled = canNext,
                                target = m.skipTarget.dp, iconSize = m.skipIcon.dp,
                                discSize = PlayerControlsRules.centerDiscDp(mode, false).dp,
                                discAlpha = if (canNext) .30f else .14f, haptic = true)
                        }
                    }
                    // 进度行：时间合并左侧（已播白/总长淡），进度条吃满
                    // 剩余宽度；总长未知只显已播，不编造。
                    if (display.showProgress || display.showTime) Row(
                        Modifier.fillMaxWidth().height(m.progressRowHeight.dp)
                            .padding(horizontal = m.horizontalPadding.dp),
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
                            bufferedFraction = PlayerControlsRules.bufferedFraction(
                                buffered, duration,
                                PlayerControlsRules.progressFraction(position, duration)),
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
                        // 剩余时长靠右（紧凑档隐藏保拖动行程）：一眼知还剩多久。
                        if (display.showTime &&
                            PlayerControlsRules.showRemaining(mode) && duration > 0) Text(
                            PlayerControlsRules.remainingLabel(preview, duration) {
                                videoTime(it)
                            },
                            color = Color.White.copy(alpha = .75f), fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace, style = playerTextShadow,
                            maxLines = 1, modifier = Modifier.padding(start = 12.dp))
                    }
                    // 行动行底边（哥哥 2026-12-26 定）：左下选集/-10/+10/弹幕
                    // 贴左边界；竖屏右倍速/全屏，横屏右组补字幕/定时
                    // 再倍速/退出，更多恒右上角；
                    // 底边液态玻璃条贴底边，两组分贴左右、中间留空。
                    // 贴边玻璃条：上两角圆、下两角直贴屏幕底边。
                    val glassShape = RoundedCornerShape(
                        topStart = 16.dp, topEnd = 16.dp,
                        bottomStart = 0.dp, bottomEnd = 0.dp)
                    Row(Modifier.fillMaxWidth().height(m.actionRowHeight.dp)
                        .clip(glassShape)
                        .background(Brush.verticalGradient(listOf(
                            Color.White.copy(alpha = .14f),
                            Color.Black.copy(alpha = .30f),
                            Color.Black.copy(alpha = .46f))))
                        .background(yzLiquidSheenBrush())
                        .border(1.dp, yzLiquidEdgeBrush(
                            MaterialTheme.colorScheme), glassShape)
                        .padding(horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        // 选集恒左下角首位（哥哥 2026-12-26 定），紧贴左边界；
                        // 其后 -10s/+10s/弹幕真功能，左下不再空着。
                        PlayerTextAction(
                            iconName = "list",
                            label = if (isLive) "线路"
                            else if (PlayerControlsRules
                                    .compactEpisodeDockLabel(
                                        controlsMaxWidth.value, fullscreen)) "选集"
                            else PlayerLayoutRules.episodeDockLabel(
                                item?.episodeName.orEmpty(),
                                item?.groups?.getOrNull(item.groupIndex)
                                    ?.episodes?.size ?: 0),
                            description = if (isLive) "切换线路" else "选集与线路",
                            seed = if (isLive) "线路" else "选集",
                            active = false, accent = accent,
                            iconSize = m.actionIcon.dp, labelSp = m.actionLabelSp,
                            // 选集恒左下：长集名限宽跑马灯，不挤走
                            // -10/+10/弹幕/倍速/全屏（横屏宽一档）。
                            maxLabelWidth = if (fullscreen) 180.dp else 118.dp,
                        ) { action(onEpisodes) }
                        if (!isLive) run {
                            PlayerTextAction(iconName = null, label = "-10s",
                                description = "快退10秒", active = false, accent = accent,
                                iconSize = m.actionIcon.dp, labelSp = m.actionLabelSp,
                                enabled = seekable) {
                                action { player.seekTo(PlayerReferenceChromeRules
                                    .seekStepTargetMs(player.currentPosition,
                                        player.duration, false)) } }
                            PlayerTextAction(iconName = null, label = "+10s",
                                description = "快进10秒", active = false, accent = accent,
                                iconSize = m.actionIcon.dp, labelSp = m.actionLabelSp,
                                enabled = seekable) {
                                action { player.seekTo(PlayerReferenceChromeRules
                                    .seekStepTargetMs(player.currentPosition,
                                        player.duration, true)) } }
                        }
                        run {
                            PlayerTextAction(
                                iconName = if (danmakuOn) "danmaku" else "danmaku-off",
                                label = "弹幕",
                                description = if (danmakuOn) "关闭弹幕" else "开启弹幕",
                                seed = "弹幕", active = danmakuOn, accent = accent,
                                iconSize = m.actionIcon.dp, labelSp = m.actionLabelSp,
                            ) { action(onDanmaku) }
                        }
                        Spacer(Modifier.weight(1f))
                        // 横屏独有（竖屏收进更多面板保底边精简）：
                        // 字幕开关/定时真回调，宽度够才摆。
                        if (fullscreen) {
                            PlayerTextAction(
                                iconName = "subtitle", label = "字幕",
                                description = if (subtitlesOn) "关闭字幕" else "开启字幕",
                                seed = "字幕", active = subtitlesOn, accent = accent,
                                iconSize = m.actionIcon.dp, labelSp = m.actionLabelSp,
                                enabled = subtitlesAvailable,
                            ) { action(onSubtitle) }
                            PlayerTextAction(
                                iconName = "timer",
                                label = if (timerLabel.isBlank() || timerLabel == "未设置") "定时" else timerLabel,
                                description = "定时关闭", seed = "定时",
                                active = timerLabel.isNotBlank() &&
                                    timerLabel != "未设置",
                                accent = accent,
                                iconSize = m.actionIcon.dp, labelSp = m.actionLabelSp,
                            ) { action(onTimer) }
                        }
                        if (!isLive) PlayerTextAction(
                            iconName = "speed",
                            label = PlayerLayoutRules.speedDockLabel(currentSpeed),
                            seed = "倍速", description = "播放速度，当前 ${PlayerLayoutRules.speedDockLabel(currentSpeed)}",
                            active = PlayerControlsRules.speedActive(currentSpeed),
                            accent = accent,
                            iconSize = m.actionIcon.dp, labelSp = m.actionLabelSp,
                        ) { action(onSpeed) }
                        PlayerTextAction(
                            iconName = if (fullscreen) "fullscreen-exit" else "fullscreen",
                            label = if (fullscreen) "退出" else "全屏",
                            description = fullscreenDescription, seed = "全屏",
                            active = false, accent = accent, emphasized = true,
                            iconSize = m.actionIcon.dp, labelSp = m.actionLabelSp,
                        ) { action(onFullscreen) }
                    }
                }
                // 参考左右侧键（仅全屏）：左比例、右锁屏，浮层不占流内高。
                if (PlayerReferenceChromeRules.showSideKeys(fullscreen)) {
                    PlayerIconButton(dev.yingzhou.app.ui.appGlyph("crop"),
                        "画面比例，当前 $ratioLabel", { action(onRatio) },
                        Modifier.align(Alignment.CenterStart)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                            .padding(start = 2.dp),
                        target = 48.dp, iconSize = 22.dp, discAlpha = .30f)
                    PlayerIconButton(dev.yingzhou.app.ui.appGlyph("unlock"),
                        "锁定控件", { locked = true; interaction++ },
                        Modifier.align(Alignment.CenterEnd)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                            .padding(end = 2.dp),
                        target = 48.dp, iconSize = 22.dp, discAlpha = .30f)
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
                        color = Color.White, fontSize = PlayerControlsRules.FEEDBACK_SP.sp,
                        fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.BottomStart)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                            .padding(
                                start = (controlsMaxWidth *
                                    PlayerControlsRules.previewBubbleCenterFraction(seek!!) -
                                    84.dp).coerceAtLeast(8.dp),
                                bottom = (m.progressRowHeight + m.actionRowHeight +
                                    m.bottomPadding + 18).dp)
                            .background(Color.Black.copy(alpha = .62f), playerPill)
                            .padding(horizontal = 14.dp, vertical = 8.dp))
                }
            }
        }
        if (progressAlwaysVisible && !visible && duration > 0) {
            val fraction = PlayerControlsRules.progressFraction(position, duration)
            ProgressLine(fraction, accent,
                Modifier.align(Alignment.BottomCenter).height(2.dp)
                    .progressSemantics(fraction),
                bufferedFraction = PlayerControlsRules.bufferedFraction(
                    buffered, duration, fraction))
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
    bufferedFraction: Float = 0f,
    interactions: MutableInteractionSource,
    onChange: (Float) -> Unit, onFinish: () -> Unit, modifier: Modifier = Modifier,
    active: Boolean = false, barHeight: Dp = 44.dp
) {
    val focused by interactions.collectIsFocusedAsState()
    val thumbSize by animateDpAsState(
        PlayerControlsRules.seekThumbDp(active).dp,
        tween(PlayerControlsRules.SEEK_SIZE_MS), label = "seekThumb")
    val trackSize by animateDpAsState(
        PlayerControlsRules.seekTrackDp(active).dp,
        tween(PlayerControlsRules.SEEK_SIZE_MS), label = "seekTrack")
    Slider(
        value = fraction, onValueChange = onChange, onValueChangeFinished = onFinish,
        enabled = enabled, interactionSource = interactions,
        modifier = modifier.height(barHeight).semantics {
            contentDescription = "播放进度"
            stateDescription = description
        },
        thumb = {
            Box(Modifier.wrapContentSize().size(thumbSize)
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
                Modifier.wrapContentHeight().height(trackSize),
                enabled = enabled, bufferedFraction = bufferedFraction)
        }
    )
}

@Composable
private fun ProgressLine(fraction: Float, accent: Color, modifier: Modifier,
    enabled: Boolean = true, bufferedFraction: Float = 0f) {
    // 三段一条线：已播强调色 / 已缓冲白 48% / 未缓冲白 24%，
    // 缓冲到哪一眼可辨（真实 bufferedPosition，不编造）。
    Box(modifier.fillMaxWidth().clip(playerPill)
        .background(Color.White.copy(alpha = if (enabled) .24f else .14f))) {
        if (bufferedFraction > fraction) Box(
            Modifier.fillMaxHeight()
                .fillMaxWidth(bufferedFraction.coerceIn(0f, 1f)).clip(playerPill)
                .background(Color.White.copy(alpha = if (enabled) .48f else .28f)))
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f))
            .clip(playerPill)
            .background(accent.copy(alpha = if (enabled) 1f else .5f)))
    }
}

/**
 * 横屏全屏徽章小片（优化59 路C）：高 24dp 玻璃描边，与详情沉浸
 * 头部徽章同语言——金=评分、强调色=画质/编码、玻璃=线路；
 * 只展示不可点，不抢控件触控。
 */
@Composable
private fun ImmersiveBadgeChip(
    badge: PlayerImmersiveBadgeRules.Badge, accent: Color,
) {
    val (fg, fill, stroke) = when (badge.kind) {
        PlayerImmersiveBadgeRules.Kind.RATING -> Triple(
            Color(0xFFD8B978), Color(0xFFC5A477).copy(alpha = .16f),
            Color(0xFFC5A477).copy(alpha = .50f))
        PlayerImmersiveBadgeRules.Kind.QUALITY,
        PlayerImmersiveBadgeRules.Kind.CODEC -> Triple(
            accent, accent.copy(alpha = .14f), accent.copy(alpha = .45f))
        PlayerImmersiveBadgeRules.Kind.SPEC,
        PlayerImmersiveBadgeRules.Kind.AREA,
        PlayerImmersiveBadgeRules.Kind.LINE -> Triple(
            Color.White.copy(alpha = .88f), Color.White.copy(alpha = .10f),
            Color.White.copy(alpha = .28f))
    }
    val shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.badge)
    Box(
        Modifier.height(PlayerControlsRules.BADGE_HEIGHT_DP.dp).clip(shape)
            .background(fill)
            .border(1.dp, stroke, shape)
            .padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(badge.label, color = fg, fontSize = PlayerControlsRules.BADGE_SP.sp, lineHeight = 12.sp,
            fontWeight = FontWeight.Medium, style = playerTextShadow,
            maxLines = 1, softWrap = false)
    }
}

/**
 * 行动行功能键：彩色渐变图标块+文字同行，键面显真实状态（当前
 * 集名/当前倍速/当前内核名）；开着的状态图标块光晕+强调色粗体，
 * 其余白字。触控高 48。配色走 YzIconKind（seed=功能名归位）。
 */
@Composable
private fun PlayerTextAction(
    iconName: String?, label: String, description: String, seed: String = label,
    active: Boolean, accent: Color, modifier: Modifier = Modifier,
    emphasized: Boolean = false, alignStart: Boolean = false,
    iconSize: Dp = 20.dp, labelSp: Int = 13, enabled: Boolean = true,
    maxLabelWidth: Dp? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val tint = when {
        !enabled -> Color.White.copy(alpha = .34f)
        active -> accent
        emphasized -> Color.White
        else -> Color.White.copy(alpha = .88f)
    }
    Row(
        modifier.heightIn(min = 48.dp)
            .yzPressScale(interaction, .94f)
            .semantics { contentDescription = description }
            .clickable(
                enabled = enabled,
                interactionSource = interaction, indication = null,
                role = androidx.compose.ui.semantics.Role.Button,
                onClickLabel = description) { onClick() }
            .padding(horizontal = 3.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (alignStart) Arrangement.Start else Arrangement.Center,
    ) {
        if (iconName != null) {
            // 行动行功能键彩色渐变图标块（每功能固定配色+白图形），
            // 开着的状态光晕满饱和；块宽=图标规格+8，行高不变。
            dev.yingzhou.app.ui.YzGlassIconTile(
                glyph = iconName, seed = seed,
                size = iconSize + 8.dp, active = active, enabled = enabled)
            Spacer(Modifier.width(6.dp))
        }
        if (maxLabelWidth != null) YzMarqueeText(
            label,
            style = playerTextShadow.copy(fontSize = labelSp.sp),
            fontWeight = if (active || emphasized) FontWeight.Bold
                else FontWeight.Medium,
            color = tint,
            modifier = Modifier.widthIn(max = maxLabelWidth),
        ) else Text(label, color = tint, fontSize = labelSp.sp,
            fontWeight = if (active || emphasized) FontWeight.Bold else FontWeight.Medium,
            style = playerTextShadow,
            maxLines = 1, softWrap = false)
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
    discAlpha: Float = 0f, solid: Boolean = false, haptic: Boolean = false,
    discSize: Dp = target,
    // 顶栏边缘键图标靠边对齐（触控区不变、视觉贴边）。
    iconAlignment: Alignment = Alignment.Center
) {
    val tint = if (solid) Color(0xFF14181F)
        else Color.White.copy(alpha = if (enabled) 1f else .32f)
    val interaction = remember { MutableInteractionSource() }
    val tapHaptic = rememberYzTapHaptic()
    IconButton(
        onClick = { if (haptic) tapHaptic(); click() },
        enabled = enabled, interactionSource = interaction,
        modifier = modifier.size(target)
            .yzPressScale(interaction, if (solid || discAlpha > 0f) .93f else .88f)) {
        // 盘面可小于触控 target（紧凑档收盘面不收热区）。
        Box(Modifier.size(discSize).then(when {
                solid -> Modifier.shadow(12.dp, CircleShape)
                    .background(Color.White, CircleShape)
                discAlpha > 0f -> Modifier
                    .background(Brush.verticalGradient(listOf(
                        Color.White.copy(alpha = .20f),
                        Color.Black.copy(alpha = discAlpha + .14f))), CircleShape)
                    .border(1.dp, Color.White.copy(alpha = .38f), CircleShape)
                else -> Modifier
            }), contentAlignment = iconAlignment) {
            Icon(icon, label, Modifier.size(iconSize), tint = tint)
        }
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
        YzMarqueeText(text,
            style = playerTextShadow.copy(fontSize = 12.sp),
            color = Color.White,
            modifier = Modifier.widthIn(max = 280.dp))
    }
}

private fun videoTime(ms: Long): String = PlaybackChainRules.clock(ms)
