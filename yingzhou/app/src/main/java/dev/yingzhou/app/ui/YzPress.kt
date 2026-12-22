package dev.yingzhou.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role

/**
 * 37 按键交互层（详情/播放/阅读入口共用，一处定义不再各页手写）：
 * 按压即缩 + 微透，松手回弹。付费 App 的手感来自「按下立刻有形变」，
 * 只有涟漪时手指落点被手指本身挡住、等于没有反馈。
 *
 * 分级口径（调用方按按键体量选，不许全用一档）：
 * 主行动大键 .97~.98（形变克制、显稳重）、次行动/选集格 .94~.96、
 * 图标小键 .88~.92（小键形变要放大才看得见）、整行行项 .985
 * （整行大缩会显得飘，只给一口气）。
 */
/** 焦点放大档：只浮起一口气（1.03），网格里不挤邻居、不引起跳行。 */
internal const val YZ_FOCUS_SCALE = 1.03f

@Composable
fun Modifier.yzPressScale(
    interaction: InteractionSource,
    pressedScale: Float = .965f,
): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    // 焦点（遥控/键盘）轻放大：学 OneFilm/MyDouyin 焦点可预测——一格一格走、
    // 焦点件浮起一档不用猜落点；与按压收缩叠加时按压优先（按下即确认）。
    // 此前只有描边变色，TV/键盘下大面积看不清焦点在哪。
    val focused by interaction.collectIsFocusedAsState()
    // 系统关动画（移除动画）时形变停：反馈改靠面色/描边等静态变化，不强迫动效。
    val reducedMotion = rememberYzReducedMotion()
    // 按下快跟手、松手慢回弹，不对称才有弹性（时长走 YzMotion 令牌）。
    // 优化17：缩放值只在图层阶段读。此前 `by` 在组合阶段读，调用方
    // （选集格/按键行）每次按压动画逐帧整块重组。
    val scaleState = animateFloatAsState(
        targetValue = when {
            reducedMotion -> 1f
            pressed -> pressedScale
            focused -> YZ_FOCUS_SCALE
            else -> 1f
        },
        animationSpec = tween(if (pressed) YzMotion.pressIn else YzMotion.pressOut),
        label = "yzPressScale",
    )
    return this.graphicsLayer {
        val scale = scaleState.value
        scaleX = scale
        scaleY = scale
        // 透明度随收缩联动：缩得越多越透；焦点放大不透（浮起要更实）。
        alpha = if (scale < 1f) 1f - (1f - scale) * 1.4f else 1f
    }
}

/**
 * 自绘按键（Box/Row/Column + clickable）的统一按压接线：
 * 形变反馈替代涟漪（indication=null，涟漪与缩放叠加显脏），
 * haptic 只给主行动/选集落点这类「已生效」确认，普通导航键不震。
 */
@Composable
fun Modifier.yzPressable(
    onClick: () -> Unit,
    enabled: Boolean = true,
    role: Role? = Role.Button,
    onClickLabel: String? = null,
    pressedScale: Float = .965f,
    haptic: Boolean = false,
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    return this.yzPressScale(interaction, pressedScale)
        .clickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            role = role,
            onClickLabel = onClickLabel,
        ) {
            if (haptic) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            onClick()
        }
}

/** Material 按钮（Button/IconButton/Surface 等自带 interactionSource 参数）
 *  的轻触感确认：调用方在 onClick 里先 invoke 再走原逻辑，逻辑不变。 */
@Composable
fun rememberYzTapHaptic(): () -> Unit {
    val haptics = LocalHapticFeedback.current
    return remember(haptics) {
        { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    }
}
