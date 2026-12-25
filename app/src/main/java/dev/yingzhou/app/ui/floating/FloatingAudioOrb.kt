package dev.yingzhou.app.ui.floating

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.SvgIcon
import dev.yingzhou.app.ui.YzMotion
import dev.yingzhou.app.ui.rememberYzReducedMotion
import kotlin.math.roundToInt
import dev.yingzhou.app.data.getFloatSafe

// 作者：无聊
// 听书/听歌退出专区后的悬浮小圆框：可拖拽贴边、位置持久化、进度环、
// 单击直接暂停/继续（用户原话：圆形按钮暂停无效加切歌），长按点开
// 面板（上一首/下一首切歌、回专区、关闭）。不挂双击：detectTapGestures
// 挂 onDoubleTap 会让单击等双击判定窗口，暂停又变迟钝。
// 显隐判定见 AudioOrbRules.visible，宿主在根层。

data class AudioOrbContent(
    val kind: AudioOrbKind,
    val title: String,
    val subtitle: String,
    val cover: String = "",
    val playing: Boolean = false,
    val loading: Boolean = false,
    /** 0..1，0 表示未知不画进度环。 */
    val progress: Float = 0f,
    val progressLabel: String = "",
    val error: String = "",
    val shuffle: Boolean = false,
)

private const val ORB_DP = AudioOrbRules.ORB_DP
private const val MARGIN_DP = 12
private const val PANEL_WIDTH_DP = AudioOrbRules.PANEL_WIDTH_DP
private const val PANEL_EST_HEIGHT_DP = AudioOrbRules.PANEL_EST_HEIGHT_DP

/**
 * 单个小圆框。须放在 fillMaxSize 的 Box 内（宿主层），自身按分数坐标定位；
 * [stackIndex] 用于听歌+听书双框错位。点圆框展开/收起面板，拖动移位松手贴边。
 */
@Composable
fun FloatingAudioOrb(
    content: AudioOrbContent,
    stackIndex: Int,
    onToggle: () -> Unit,
    onClose: () -> Unit,
    onReturnZone: () -> Unit,
    onNext: (() -> Unit)? = null,
    onPrevious: (() -> Unit)? = null,
    onToggleShuffle: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val prefs = remember(context) {
        context.getSharedPreferences("yingzhou_audio_orb", Context.MODE_PRIVATE)
    }
    var fx by remember(content.kind) {
        mutableFloatStateOf(prefs.getFloatSafe("${content.kind.name}_fx", 1f).coerceIn(0f, 1f))
    }
    var fy by remember(content.kind) {
        mutableFloatStateOf(prefs.getFloatSafe("${content.kind.name}_fy", 0.72f).coerceIn(0f, 1f))
    }
    var expanded by remember(content.kind) { mutableStateOf(false) }
    // 内容消失/换曲时收起面板，避免面板指向旧内容。
    LaunchedEffect(content.title) { expanded = false }
    // 面板展开时系统返回先收面板，不误退当前页面（与弹窗/抽屉口径一致）。
    BackHandler(enabled = expanded) { expanded = false }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val orbPx = with(density) { ORB_DP.dp.toPx() }
        val marginPx = with(density) { MARGIN_DP.dp.toPx() }
        val availW = (constraints.maxWidth - orbPx - marginPx * 2).coerceAtLeast(0f)
        val availH = (constraints.maxHeight - orbPx - marginPx * 2).coerceAtLeast(0f)
        val stackPx = with(density) {
            AudioOrbRules.stackOffsetDp(stackIndex, fy, ORB_DP).dp.toPx()
        }
        val orbX = marginPx + fx * availW
        val orbY = (marginPx + fy * availH + stackPx)
            .coerceIn(marginPx, marginPx + availH)

        // ---- 展开面板（先画，圆框压在其上） ----
        // 面板从圆框侧浮现（缩放 .92→1 + 淡入）；系统关动画时只淡入，
        // 播放脉冲一并停（装饰性循环动效，减少动效下必须停）。
        val reducedMotion = rememberYzReducedMotion()
        AnimatedVisibility(
            visible = expanded,
            enter = if (reducedMotion) fadeIn(YzMotion.inPlace(YzMotion.short2))
                else fadeIn(YzMotion.inPlace()) + scaleIn(
                    YzMotion.enter(YzMotion.medium1), initialScale = 0.92f),
            exit = if (reducedMotion) fadeOut(YzMotion.inPlace(YzMotion.short2))
                else fadeOut(YzMotion.inPlace()) + scaleOut(
                    YzMotion.exit(), targetScale = 0.92f),
            modifier = Modifier.offset {
                val panelW = with(density) { PANEL_WIDTH_DP.dp.toPx() }
                val panelH = with(density) { PANEL_EST_HEIGHT_DP.dp.toPx() }
                val gap = with(density) { 8.dp.toPx() }
                val rawX = if (AudioOrbRules.panelOpensLeft(fx)) orbX - gap - panelW
                    else orbX + orbPx + gap
                val rawY = if (AudioOrbRules.panelOpensUp(fy)) orbY - gap - panelH
                    else orbY + orbPx + gap
                IntOffset(
                    rawX.coerceIn(marginPx, (constraints.maxWidth - panelW - marginPx)
                        .coerceAtLeast(marginPx)).roundToInt(),
                    rawY.coerceIn(marginPx, (constraints.maxHeight - panelH - marginPx)
                        .coerceAtLeast(marginPx)).roundToInt(),
                )
            },
        ) {
            OrbPanel(content, onToggle, onClose, onReturnZone, onNext, onPrevious, onToggleShuffle) {
                expanded = false
            }
        }

        // ---- 圆框本体 ----
        // 无条件 remember（播放状态切换不挪动槽位），仅播放时用脉冲值。
        // 优化17：脉冲值只在图层阶段读。此前 .value 在组合阶段读，圆框
        // 只要挂在屏幕上（哪怕暂停）整个组件逐帧重组，与当前页滚动抢帧。
        val transition = rememberInfiniteTransition(label = "orbPulse")
        val pulseState = transition.animateFloat(
            initialValue = 1f, targetValue = 1.1f,
            animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
            label = "orbPulseScale",
        )
        val pulseEnabled = content.playing && !reducedMotion
        Box(
            Modifier
                .offset { IntOffset(orbX.roundToInt(), orbY.roundToInt()) }
                .size(ORB_DP.dp)
                .semantics {
                    contentDescription = "${content.kind.zoneLabel}小圆框：${content.title}，" +
                        if (content.playing) "播放中，单击暂停，长按打开面板切歌、回专区或关闭"
                        else "已暂停，单击继续播放，长按打开面板切歌、回专区或关闭"
                    // 手势 detector 不产生读屏动作：显式给 onClick/onLongClick，TalkBack 才能激活。
                    role = Role.Button
                    onClick(label = if (content.playing) "暂停" else "继续播放") { onToggle(); true }
                    onLongClick(label = "打开面板") { expanded = !expanded; true }
                }
                // 单击/长按与拖拽分开两个 detector：旧实现只挂
                // detectDragGestures 并在 onDragEnd 里判「小位移=点击」，
                // 但拖拽要过 touch slop 才启动，正常单击根本进不了
                // onDragEnd —— 圆框点了没反应、面板打不开、暂停无从点起。
                .pointerInput(content.kind) {
                    detectTapGestures(
                        onTap = { onToggle() },
                        onLongPress = { expanded = !expanded },
                    )
                }
                .pointerInput(content.kind, availW, availH) {
                    detectDragGestures(
                        onDragEnd = {
                            val (sx, sy) = AudioOrbRules.snapToEdge(fx, fy)
                            fx = sx; fy = sy
                            prefs.edit()
                                .putFloat("${content.kind.name}_fx", fx)
                                .putFloat("${content.kind.name}_fy", fy)
                                .apply()
                        },
                        // 手势被系统取消也要吸边+保存，旧版圆钮停在半空
                        // 且位置不落盘、重建后跳回旧处。
                        onDragCancel = {
                            val (sx, sy) = AudioOrbRules.snapToEdge(fx, fy)
                            fx = sx; fy = sy
                            prefs.edit()
                                .putFloat("${content.kind.name}_fx", fx)
                                .putFloat("${content.kind.name}_fy", fy)
                                .apply()
                        },
                    ) { change, dragAmount ->
                        change.consume()
                        val next = AudioOrbRules.fraction(
                            fx * availW + dragAmount.x,
                            fy * availH + dragAmount.y,
                            availW, availH,
                        )
                        fx = next.first; fy = next.second
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            if (content.playing) {
                Box(
                    Modifier.size(ORB_DP.dp).graphicsLayer {
                        val s = if (pulseEnabled) pulseState.value else 1f
                        scaleX = s; scaleY = s
                    }.clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                )
            }
            if (content.progress > 0f) {
                CircularProgressIndicator(
                    progress = { content.progress.coerceIn(0f, 1f) },
                    modifier = Modifier.size(ORB_DP.dp),
                    strokeWidth = 3.dp,
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                )
            }
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = 6.dp,
                modifier = Modifier.size(48.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (content.cover.isNotBlank()) {
                        // 走封面候选组件：死链/防盗链先 Referer 重试，
                        // 仍失败显示占位图标，不再留一块空白圆。
                        dev.yingzhou.app.ui.music.MusicCoverImage(
                            listOf(content.cover), content.title,
                            Modifier.fillMaxSize(),
                            placeholderIcon = if (content.kind ==
                                AudioOrbKind.MUSIC) "headphones" else "book",
                            placeholderSize = dev.yingzhou.app.ui.YzIcon.standard)
                    } else {
                        SvgIcon(
                            if (content.kind == AudioOrbKind.MUSIC) "headphones" else "book",
                            null, Modifier.size(dev.yingzhou.app.ui.YzIcon.standard),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            // 右下角状态徽标：播放中=暂停形，暂停=播放形，加载=转圈。
            Box(
                Modifier.align(Alignment.BottomEnd).size(20.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                if (content.loading) {
                    CircularProgressIndicator(
                        Modifier.size(12.dp), strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    SvgIcon(
                        if (content.playing) "pause" else "play",
                        if (content.playing) "播放中" else "已暂停",
                        Modifier.size(12.dp),
                        tint = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
        }
    }
}

@Composable
private fun OrbPanel(
    content: AudioOrbContent,
    onToggle: () -> Unit,
    onClose: () -> Unit,
    onReturnZone: () -> Unit,
    onNext: (() -> Unit)?,
    onPrevious: (() -> Unit)?,
    onToggleShuffle: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    Card(
        Modifier.width(PANEL_WIDTH_DP.dp),
        shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        elevation = CardDefaults.cardElevation(defaultElevation = dev.yingzhou.app.ui.YzElevation.raised),
    ) {
        Column(Modifier.padding(dev.yingzhou.app.ui.YzSpace.cardPadding), verticalArrangement = Arrangement.spacedBy(dev.yingzhou.app.ui.YzSpace.itemGap)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SvgIcon(
                    if (content.kind == AudioOrbKind.MUSIC) "music-note" else "speaker",
                    null, Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    "${content.kind.zoneLabel} · ${if (content.playing) "播放中" else "已暂停"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    SvgIcon("close", "收起面板", Modifier.size(18.dp))
                }
            }
            Text(
                content.title, style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                content.error.ifBlank { content.subtitle },
                style = MaterialTheme.typography.bodySmall,
                color = if (content.error.isNotBlank()) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                // 错误原因给三行：单行截断会把「为什么播不了」切掉，
                // 只剩半句，用户无从判断是重试还是换源。
                maxLines = if (content.error.isNotBlank()) 3 else 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (content.progressLabel.isNotBlank()) {
                Text(
                    content.progressLabel, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (onPrevious != null) {
                    IconButton(onClick = onPrevious, modifier = Modifier.size(48.dp)) {
                        SvgIcon("previous", "上一首", Modifier.size(dev.yingzhou.app.ui.YzIcon.standard))
                    }
                }
                dev.yingzhou.app.ui.YzPrimaryButton(
                    AudioOrbRules.toggleLabel(content.playing),
                    onClick = onToggle,
                    modifier = Modifier.weight(1f),
                    icon = if (content.playing) "pause" else "play")
                if (onNext != null) {
                    IconButton(onClick = onNext, modifier = Modifier.size(48.dp)) {
                        SvgIcon("next", "下一首", Modifier.size(dev.yingzhou.app.ui.YzIcon.standard))
                    }
                }
                if (onToggleShuffle != null) {
                    IconButton(onClick = onToggleShuffle,
                        modifier = Modifier.size(48.dp)
                            .clip(CircleShape)
                            .background(if (content.shuffle)
                                MaterialTheme.colorScheme.primary.copy(alpha = .16f)
                            else Color.Transparent)) {
                        SvgIcon("repeat", AudioOrbRules.shuffleLabel(content.shuffle),
                            Modifier.size(dev.yingzhou.app.ui.YzIcon.standard),
                            tint = if (content.shuffle)
                                MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Text("单击圆框暂停/继续 · 长按切歌与随机",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                dev.yingzhou.app.ui.YzTonalButton(
                    "回专区", onClick = onReturnZone,
                    modifier = Modifier.weight(1f))
                dev.yingzhou.app.ui.YzDangerButton(
                    "关闭播放", onClick = onClose,
                    modifier = Modifier.weight(1f))
            }
        }
    }
}
