package dev.yingzhou.app.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.yingzhou.app.player.PlaybackConnection
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.player.PlaybackService
import dev.yingzhou.app.player.kernel.KernelVideoSurface
import dev.yingzhou.app.ui.SvgIcon
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// 作者：无聊
/**
 * 优化58 路1 应用内悬浮小窗：播放页返回落小窗续播（不停播），
 * 可拖拽吸附、关闭真停、点开/放大回播放页无缝续播。
 *
 * 与系统 PiP 分工（设计裁决）：小窗管 App 内浏览（选集/搜索/逛
 * 首页时继续看），PiP 管离开 App；PiP 入口与自动进入保留原样，
 * 进 PiP 时小窗隐藏只留系统窗口，不双窗抢同一渲染面。
 *
 * 保活原理：播放器由 PlaybackService 持有（已 startService +
 * MediaSession 前台），落小窗只解绑播放页的连接、不 stopAndClose，
 * 小窗宿主自带一条 PlaybackConnection 绑同一服务换渲染面
 * （KernelVideoSurface 重绑同一内核 Player，不重建解码器、
 * 不重新取址、进度/倍速/字幕全保留）。放大回播放页走
 * PlaybackNavigation.target + PlayerViewModel.restore(active)
 * 既有通道，accept 对同身份条目早退不重 prepare。
 */
object MiniPlayerSession {

    data class Request(
        val sourceId: String,
        val vodId: String,
        val groupIndex: Int,
        val episodeIndex: Int,
        val title: String,
        val episodeName: String,
        /** 落小窗时的真实视频比例（未出画为 null，宿主绑服务后自测）。 */
        val aspect: Float?,
    )

    private val _request = MutableStateFlow<Request?>(null)
    val request: StateFlow<Request?> = _request.asStateFlow()

    fun show(item: PlaybackItem, aspect: Float?) {
        _request.value = Request(
            sourceId = item.sourceId, vodId = item.vodId,
            groupIndex = item.groupIndex, episodeIndex = item.episodeIndex,
            title = item.title, episodeName = item.episodeName,
            aspect = aspect,
        )
    }

    /** 自动下一集等同片换集：同步集信息，比例沿用（同剧画幅一致）。 */
    fun syncEpisode(item: PlaybackItem) {
        val current = _request.value ?: return
        if (current.groupIndex == item.groupIndex &&
            current.episodeIndex == item.episodeIndex &&
            current.title == item.title &&
            current.episodeName == item.episodeName) return
        _request.value = current.copy(
            groupIndex = item.groupIndex, episodeIndex = item.episodeIndex,
            title = item.title, episodeName = item.episodeName,
        )
    }

    fun clear() { _request.value = null }
}

/**
 * 小窗宿主：挂在导航根（底栏之后绘制，层级高于页面、低于抽屉/
 * 键盘——抽屉是 Dialog 天然在上）。[visible] 为 false（在播放页/
 * 系统 PiP 中）时整窗不组合、渲染面交还播放页/PiP，连接解绑
 * 但不停播；会话保留，回浏览页自动再现。
 */
@Composable
fun MiniPlayerHost(
    visible: Boolean,
    bottomInsetDp: Float,
    onExpand: (PlaybackItem) -> Unit,
) {
    val request by MiniPlayerSession.request.collectAsStateWithLifecycle()
    val session = request ?: return
    if (!visible) return
    val context = LocalContext.current
    val serviceState by PlaybackService.uiState.collectAsStateWithLifecycle(
        initialValue = dev.yingzhou.app.player.PlaybackStateRules
            .withoutProgress(PlaybackService.state.value))
    val serviceItem = serviceState.item
    // 会话处置：停播/换片清窗，自动下一集同步（纯规则判定）。
    val action = PlayerFormRules.miniSessionAction(
        session.sourceId, session.vodId,
        serviceItem?.sourceId, serviceItem?.vodId)
    LaunchedEffect(action, serviceItem?.identity) {
        when (action) {
            PlayerFormRules.MiniSessionAction.CLEAR -> MiniPlayerSession.clear()
            PlayerFormRules.MiniSessionAction.SYNC_EPISODE ->
                serviceItem?.let(MiniPlayerSession::syncEpisode)
            PlayerFormRules.MiniSessionAction.KEEP -> Unit
        }
    }
    if (action == PlayerFormRules.MiniSessionAction.CLEAR) return
    val item = serviceItem ?: return

    val connection = remember(context) { PlaybackConnection(context) }
    val playback by connection.service.collectAsStateWithLifecycle()
    DisposableEffect(connection) {
        runCatching { connection.bind() }
        // 解绑不停播：关闭键才 stopAndClose（见下方 onClose）。
        onDispose { connection.close() }
    }
    // 真实比例：落窗时带入优先，绑上服务后以视频尺寸校正
    // （未出画落窗/换集画幅变化时小窗跟着保形，不拉伸）。
    var aspect by remember(session.vodId) { mutableStateOf(session.aspect) }
    LaunchedEffect(playback) {
        val service = playback ?: return@LaunchedEffect
        while (true) {
            val size = service.kernel.exoPlayer().videoSize
            if (size.width > 0 && size.height > 0) {
                val measured = size.width.toFloat() / size.height.toFloat()
                if (aspect == null || kotlin.math.abs(measured - aspect!!) > 0.01f) {
                    aspect = measured
                }
            }
            kotlinx.coroutines.delay(500L)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val screenW = maxWidth.value
        val screenH = maxHeight.value
        val size = PlayerFormRules.miniSize(aspect, screenW)
        val density = LocalDensity.current
        val scope = rememberCoroutineScope()
        // 位置以 dp 存 Animatable：拖拽 snapTo 跟手，松手 animateTo
        // 吸附最近安全边（180–240ms 不弹跳，设计动效令牌）。
        val offsetX = remember { Animatable(0f) }
        val offsetY = remember { Animatable(0f) }
        var placed by remember { mutableStateOf(false) }
        LaunchedEffect(screenW, screenH, size, bottomInsetDp) {
            if (!placed) {
                val start = PlayerFormRules.snapMini(
                    screenW, screenH, size, screenW, screenH, bottomInsetDp)
                offsetX.snapTo(start.xDp); offsetY.snapTo(start.yDp)
                placed = true
            } else {
                val clamped = PlayerFormRules.clampMiniDrag(
                    offsetX.value, offsetY.value, size, screenW, screenH, bottomInsetDp)
                offsetX.snapTo(clamped.xDp); offsetY.snapTo(clamped.yDp)
            }
        }
        if (!placed) return@BoxWithConstraints
        Surface(
            modifier = Modifier
                .offset { IntOffset(
                    with(density) { offsetX.value.dp.roundToPx() },
                    with(density) { offsetY.value.dp.roundToPx() }) }
                .size(size.widthDp.dp, size.heightDp.dp)
                .pointerInput(screenW, screenH, size, bottomInsetDp) {
                    detectDragGestures(
                        onDragEnd = {
                            val snapped = PlayerFormRules.snapMini(
                                offsetX.value, offsetY.value, size,
                                screenW, screenH, bottomInsetDp)
                            scope.launch {
                                launch { offsetX.animateTo(snapped.xDp, tween(200)) }
                                launch { offsetY.animateTo(snapped.yDp, tween(200)) }
                            }
                        },
                    ) { change, dragAmount ->
                        change.consume()
                        val next = PlayerFormRules.clampMiniDrag(
                            offsetX.value + dragAmount.x / density.density,
                            offsetY.value + dragAmount.y / density.density,
                            size, screenW, screenH, bottomInsetDp)
                        scope.launch {
                            offsetX.snapTo(next.xDp); offsetY.snapTo(next.yDp)
                        }
                    }
                }
                .pointerInput(item.identity) {
                    // 点画面放大回播放页；拖拽超触控斜率时 tap 自动取消。
                    detectTapGestures(onTap = {
                        MiniPlayerSession.clear()
                        onExpand(item)
                    })
                },
            shape = dev.yingzhou.app.ui.YzShape.prow,
            color = Color.Black,
            shadowElevation = dev.yingzhou.app.ui.YzElevation.raised,
        ) {
            Box(Modifier.fillMaxSize()) {
                val service = playback?.takeUnless { it.isStopped }
                if (service != null) {
                    KernelVideoSurface(service.kernel, Modifier.fillMaxSize())
                } else {
                    // 绑服务间隙：暗底 + 片名，不闪白不摆破图。
                    Box(Modifier.fillMaxSize().background(Color(0xFF0B0E13)),
                        contentAlignment = Alignment.Center) {
                        Text(item.title, color = Color.White.copy(alpha = .8f),
                            fontSize = 13.sp, maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp))
                    }
                }
                // 底部控件带：播放/暂停 + 片名集名 + 放大；关闭在右上。
                // 只留三控件（设计裁决），不堆上下集/进度。
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = .72f))))
                    .padding(start = 2.dp, end = 2.dp, top = 10.dp, bottom = 2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MiniControlButton(
                            glyph = if (serviceState.playing) "pause-filled" else "play-filled",
                            description = if (serviceState.playing) "暂停" else "播放",
                        ) {
                            val service2 = playback?.takeUnless { it.isStopped }
                            if (service2 != null) {
                                if (serviceState.playing) service2.kernel.pause()
                                else service2.kernel.play()
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            Text(item.title, color = Color.White, fontSize = 12.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (item.episodeName.isNotBlank()) Text(
                                item.episodeName,
                                color = Color.White.copy(alpha = .75f), fontSize = 11.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        MiniControlButton(glyph = "fullscreen", description = "放大回播放页") {
                            MiniPlayerSession.clear()
                            onExpand(item)
                        }
                    }
                }
                Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                    MiniControlButton(glyph = "close", description = "关闭小窗并停止播放") {
                        // 关闭才真停：停服务 + 清会话，不留后台出声。
                        MiniPlayerSession.clear()
                        connection.stopAndClose()
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniControlButton(
    glyph: String,
    description: String,
    onClick: () -> Unit,
) {
    Box(
        Modifier.size(48.dp)
            .background(Color.Black.copy(alpha = .45f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        SvgIcon(glyph, description, tint = Color.White, size = dev.yingzhou.app.ui.YzIcon.standard)
    }
}
