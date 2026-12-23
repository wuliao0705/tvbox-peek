package dev.yingzhou.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * 全 App 弹窗共享件（优化21 全页审计补漏）。
 *
 * 此前各页裸用 M3 AlertDialog：默认圆角/实色面/右下小字按钮，与玻璃卡、
 * 船头形、拇指行动条（主行动恒右且更宽）全不对齐，危险操作也只是红字
 * TextButton，层级与误触防护都弱。这里收敛为唯一弹窗语言：
 * - 壳：YzGlassCard elevated（玻璃发丝描边 + 水痕光），宽上限 YzInnerSpec.dialogMaxWidth（420dp，横屏居中不拉满）；
 * - 头：水痕标记 + 标题（与页头同锚点），副标题弱化一行；
 * - 行动：底部拇指行动条，取消左窄、确认右宽；危险确认走 error 描边
 *   静默面（只染描边与字，不平涂），与选中态克制口径一致；
 * - 动效：入场 YzMotion.enter 轻缩放+淡入，系统关动画时直接落位；
 * - 触觉：确认落点轻触（与开关/滑杆同档），取消不震。
 * 页面只传文案与回调，不再自绘弹窗。dismissible=false 用于强制更新等
 * 不可跳过场景（点外/返回都不关，行动仍在弹窗内给出）。
 */
@Composable
fun YzDialog(
    onDismissRequest: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    dismissible: Boolean = true,
    content: @Composable ColumnScope.() -> Unit = {},
    actions: @Composable ColumnScope.() -> Unit = {},
) {
    val c = MaterialTheme.colorScheme
    val reducedMotion = rememberYzReducedMotion()
    val enter = remember { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!reducedMotion) enter.animateTo(1f, YzMotion.enter(YzMotion.medium1))
    }
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            dismissOnBackPress = dismissible,
            dismissOnClickOutside = dismissible,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Box(
            Modifier.fillMaxWidth().padding(horizontal = YzSpace.page),
            contentAlignment = Alignment.Center,
        ) {
            YzGlassCard(
                modifier.widthIn(max = YzInnerSpec.dialogMaxWidth).fillMaxWidth()
                    .alpha(enter.value)
                    .scale(0.96f + 0.04f * enter.value),
                contentPadding = YzSpace.statePadding,
                elevated = true,
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(YzSpace.itemGap),
                    ) {
                        YzWakeMark(height = 20.dp)
                        Column(Modifier.weight(1f)) {
                            Text(
                                title,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.semantics { heading() },
                            )
                            if (subtitle.isNotBlank()) Text(
                                subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = c.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.height(YzSpace.cardGap))
                    content()
                    actions()
                }
            }
        }
    }
}

/**
 * 确认弹窗：正文 + 可选附加内容（输入框/说明行）+ 拇指行动条。
 * cancelLabel 传空串则只有确认（纯告知）；confirmEnabled=false 时确认
 * 置灰但弹窗不关（忙碌/输入未就绪场景，取消仍可达）。
 */
@Composable
fun YzConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    cancelLabel: String = "取消",
    destructive: Boolean = false,
    confirmEnabled: Boolean = true,
    cancelEnabled: Boolean = true,
    // 取消键与点外/返回语义不同时单独给（如更新弹窗：跳过此版本 vs 以后再说）。
    onCancel: (() -> Unit)? = null,
    dismissible: Boolean = true,
    extraContent: @Composable ColumnScope.() -> Unit = {},
) {
    val c = MaterialTheme.colorScheme
    val tapHaptic = rememberYzTapHaptic()
    YzDialog(
        onDismissRequest = onDismiss,
        title = title,
        dismissible = dismissible,
        content = {
            if (body.isNotBlank()) Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = c.onSurfaceVariant,
            )
            extraContent()
        },
        actions = {
            Spacer(Modifier.height(YzSpace.heroGap))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(YzSpace.actionGap),
            ) {
                if (cancelLabel.isNotBlank()) {
                    YzTonalButton(
                        cancelLabel, onCancel ?: onDismiss,
                        Modifier.weight(1f), enabled = cancelEnabled,
                    )
                }
                if (destructive) {
                    YzDangerButton(
                        confirmLabel,
                        onClick = { tapHaptic(); onConfirm() },
                        modifier = Modifier.weight(1.4f),
                        enabled = confirmEnabled,
                    )
                } else {
                    YzPrimaryButton(
                        confirmLabel,
                        onClick = { tapHaptic(); onConfirm() },
                        modifier = Modifier.weight(1.4f),
                        enabled = confirmEnabled,
                    )
                }
            }
        },
    )
}

/**
 * 危险行动钮：与 YzTonalButton 同高同船头形，error 只染描边与字、
 * 面保持静默玻璃——危险靠颜色语义与文案，不靠整块红平涂抢眼。
 */
@Composable
fun YzDangerButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = MaterialTheme.colorScheme
    val shape = YzShape.prowButton
    val source = remember { MutableInteractionSource() }
    val focused = source.yzFocused()
    Box(
        modifier.heightIn(min = 52.dp)
            .then(if (enabled) Modifier.yzPressScale(source, YzPressTier.primary) else Modifier)
            .alpha(if (enabled) 1f else YzAlpha.disabledSurface)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        c.errorContainer.copy(alpha = .38f),
                        c.surfaceContainer.copy(alpha = .55f),
                    ),
                ),
            )
            .border(
                if (focused && enabled) 2.dp else 1.dp,
                Brush.linearGradient(
                    listOf(
                        c.error.copy(alpha = if (focused && enabled) .95f else .55f),
                        c.error.copy(alpha = .35f),
                    ),
                ),
                shape,
            )
            .clickable(
                interactionSource = source, indication = null,
                enabled = enabled, role = Role.Button, onClick = onClick,
            )
            .padding(horizontal = 16.dp, vertical = YzSpace.rowGap),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = if (enabled) c.error
                else c.onSurfaceVariant.copy(alpha = YzAlpha.disabled),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}
