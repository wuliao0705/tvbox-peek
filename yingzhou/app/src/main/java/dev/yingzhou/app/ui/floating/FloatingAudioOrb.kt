package dev.yingzhou.app.ui.floating

import android.content.Context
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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.yingzhou.app.ui.SvgIcon
import kotlin.math.roundToInt

// 作者：无聊
// 听书/听歌退出专区后的悬浮小圆框：可拖拽贴边、位置持久化、进度环、
// 点开面板可选「继续播放/暂停」「回专区」「关闭」（听歌另有下一首）。
// 显隐判定见 AudioOrbRules.visible，宿主在 AppNavigation 根层。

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
)

private const val ORB_DP = 56
private const val MARGIN_DP = 12
private const val PANEL_WIDTH_DP = 252
private const val PANEL_EST_HEIGHT_DP = 176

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
) {
    val context = LocalContext.current
    val prefs = remember(context) {
        context.getSharedPreferences("yingzhou_audio_orb", Context.MODE_PRIVATE)
    }
    var fx by remember(content.kind) {
        mutableFloatStateOf(prefs.getFloat("${content.kind.name}_fx", 1f).coerceIn(0f, 1f))
    }
    var fy by remember(content.kind) {
        mutableFloatStateOf(prefs.getFloat("${content.kind.name}_fy", 0.72f).coerceIn(0f, 1f))
    }
    var expanded by remember(content.kind) { mutableStateOf(false) }
    // 内容消失/换曲时收起面板，避免面板指向旧内容。
    LaunchedEffect(content.title) { expanded = false }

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
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn() + scaleIn(initialScale = 0.92f),
            exit = fadeOut() + scaleOut(targetScale = 0.92f),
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
            OrbPanel(content, onToggle, onClose, onReturnZone, onNext) { expanded = false }
        }

        // ---- 圆框本体 ----
        // 无条件 remember（播放状态切换不挪动槽位），仅播放时用脉冲值。
        val transition = rememberInfiniteTransition(label = "orbPulse")
        val pulseValue = transition.animateFloat(
            initialValue = 1f, targetValue = 1.1f,
            animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
            label = "orbPulseScale",
        ).value
        val pulse = if (content.playing) pulseValue else 1f
        Box(
            Modifier
                .offset { IntOffset(orbX.roundToInt(), orbY.roundToInt()) }
                .size(ORB_DP.dp)
                .semantics {
                    contentDescription = "${content.kind.zoneLabel}小圆框：${content.title}，" +
                        if (content.playing) "播放中，点开可选暂停、回专区或关闭"
                        else "已暂停，点开可选继续播放、回专区或关闭"
                }
                .pointerInput(content.kind, availW, availH) {
                    var dragTotal = 0f
                    detectDragGestures(
                        onDragStart = { dragTotal = 0f },
                        onDragEnd = {
                            if (dragTotal < 24f) {
                                expanded = !expanded
                            } else {
                                val (sx, sy) = AudioOrbRules.snapToEdge(fx, fy)
                                fx = sx; fy = sy
                                prefs.edit()
                                    .putFloat("${content.kind.name}_fx", fx)
                                    .putFloat("${content.kind.name}_fy", fy)
                                    .apply()
                            }
                        },
                        onDragCancel = { },
                    ) { change, dragAmount ->
                        change.consume()
                        dragTotal += kotlin.math.abs(dragAmount.x) + kotlin.math.abs(dragAmount.y)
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
                    Modifier.size(ORB_DP.dp).scale(pulse).clip(CircleShape)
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
                        AsyncImage(
                            content.cover, content.title, Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                    } else {
                        SvgIcon(
                            if (content.kind == AudioOrbKind.MUSIC) "headphones" else "book",
                            null, Modifier.size(24.dp),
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
    onDismiss: () -> Unit,
) {
    Card(
        Modifier.width(PANEL_WIDTH_DP.dp),
        shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (content.progressLabel.isNotBlank()) {
                Text(
                    content.progressLabel, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(onClick = onToggle, modifier = Modifier.heightIn(min = 48.dp)) {
                    SvgIcon(
                        if (content.playing) "pause" else "play", null,
                        Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(AudioOrbRules.toggleLabel(content.playing))
                }
                OutlinedButton(onClick = onReturnZone, modifier = Modifier.heightIn(min = 48.dp)) { Text("回专区") }
                if (onNext != null) {
                    IconButton(onClick = onNext) {
                        SvgIcon("next", "下一首", Modifier.size(22.dp))
                    }
                }
            }
            TextButton(
                onClick = onClose,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp),
            ) {
                SvgIcon("stop", null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("关闭播放")
            }
        }
    }
}
