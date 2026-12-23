package dev.yingzhou.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SheetState
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 弹层/反馈共享件（优化23 美观线补漏）。
 *
 * 审计证据：全 App 27 处 ModalBottomSheet 只有 14 处带船头形、8 处给
 * 容器色、1 处自绘把手，其余裸用 M3 默认（surfaceContainerLow 实色面、
 * 对称 28dp 顶角、48dp 高默认把手占屏），与详情/推送弹层（船头形 +
 * 不透明 surface，优化05/09 口径）不是一张脸；5 处 SnackbarHost 全裸用
 * M3 默认（inverseSurface 平涂 + 贴边无边距）；44 处转圈尺寸 10 种、
 * 只有 3 处带轨道色；93 处 OutlinedTextField 只有 3 处配色、24 处给
 * 形状，其余默认描边/直角容器与玻璃卡语言脱节。
 * 这里收敛为唯一口径，页面只传回调与内容，不再自配：
 * - 底弹层：船头形 + 不透明 surface（自定义主题不透底叠字）+ 紧凑
 *   水痕把手（20dp 高，替代默认 48dp 死区，与紧凑页头同口径）；
 *   默认 skipPartiallyExpanded（与现存 19/27 处一致，不留半展开档），
 *   需要半展开/自控状态的调用方传自己的 sheetState。
 * - 特殊底色（短剧 Slate、阅读纸色）走 containerColor 覆写，形状与
 *   把手仍统一，不再整套自绘。
 * - Snackbar：玻璃面 + 船头形 + 发丝描边 + 水痕标记，行动主色字；
 *   边距走页边距，不贴屏边、不压玻璃 dock 的视觉层级。
 * - 转圈：主色弧 + 主色发丝轨道，尺寸只留三档语义（行内 18 / 标准
 *   28 / 大面 36），描边随档走，不再各页手写 size/strokeWidth 组合。
 * - 输入框配色：玻璃容器 + 发丝描边、聚焦主色描边 + 容器提亮，
 *   与玻璃卡/分段控件同一材质；形状由调用方配 YzShape.prowControl。
 */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YzBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState? = null,
    containerColor: Color? = null,
    contentColor: Color? = null,
    showDragHandle: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        // 横屏/平板限宽 640 居中不拉满（优化53）；竖屏可用宽不足 640 时用满。
        // 面色恒不透明 surface（containerColor 覆写也须传不透明色，透底叠字
        // 是自定义主题下弹层难读的根因），把手恒 YzSheetDragHandle 一套。
        modifier = modifier.widthIn(max = YzInnerSpec.sheetMaxWidth),
        sheetState = sheetState
            ?: rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = YzShape.prowSheet,
        containerColor = containerColor ?: c.surface,
        contentColor = contentColor ?: c.onSurface,
        dragHandle = if (showDragHandle) {
            { YzSheetDragHandle() }
        } else {
            null
        },
        content = content,
    )
}

/**
 * 紧凑水痕把手：船头形小条 + 主色向右渐隐（与页头/卡片水痕同源），
 * 总高 20dp。把手只是可拖信号、拖拽手势在整个弹层上，读屏不念它。
 */
@Composable
fun YzSheetDragHandle(modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Box(
        modifier.fillMaxWidth().height(YzInnerSpec.sheetHandleHeight)
            .clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.width(YzInnerSpec.sheetHandleWidth).height(4.dp)
                .clip(YzShape.prowBadge)
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            c.primary.copy(alpha = .65f),
                            c.outlineVariant.copy(alpha = YzAlpha.border),
                        ),
                    ),
                ),
        )
    }
}

/**
 * 底部弹层标题行（优化53 路F）：水痕锚点 + 标题/真实状态副题 + 右侧动作，
 * 与内页页头/分组标题同语言。弹层内容第一行用它，不再各弹层手写
 * titleMedium 大字 + 自配内边距。横向内边距走页边距，与弹层内行左缘对齐；
 * subtitle 只传真实状态（如当前已选值），无真数据留空。
 */
@Composable
fun YzSheetHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    actions: @Composable () -> Unit = {},
) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth()
            .padding(start = YzSpace.page, end = YzSpace.rowGap,
                top = YzSpace.chipGap, bottom = YzSpace.itemGap),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(YzSpace.itemGap),
    ) {
        YzWakeMark(height = 18.dp)
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            if (subtitle.isNotBlank()) Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = c.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        actions()
    }
}

/** Snackbar 宿主：全 App 一张脸，页面只给 hostState。 */
@Composable
fun YzSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    SnackbarHost(
        hostState = hostState,
        modifier = modifier.padding(
            horizontal = YzSpace.page,
            vertical = YzSpace.rowGap,
        ),
    ) { data ->
        Snackbar(
            modifier = Modifier.border(
                1.dp,
                yzEdgeBrush(LocalThemeDark.current, c.primary, c.outlineVariant),
                YzShape.prowCard,
            ),
            shape = YzShape.prowCard,
            containerColor = c.surfaceContainerHigh,
            contentColor = c.onSurface,
            action = data.visuals.actionLabel?.let { label ->
                {
                    TextButton(onClick = { data.performAction() }) {
                        Text(label, color = c.primary)
                    }
                }
            },
            dismissAction = if (data.visuals.withDismissAction) {
                {
                    TextButton(onClick = { data.dismiss() }) {
                        Text("关闭", color = c.onSurfaceVariant)
                    }
                }
            } else {
                null
            },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                YzWakeMark(height = 16.dp)
                Spacer(Modifier.width(YzSpace.itemGap))
                Text(
                    data.visuals.message,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

/** 转圈三档：行内/按钮内、标准状态面、大面等待。 */
object YzSpinnerSize {
    val inline = 18.dp
    val standard = 28.dp
    val large = 36.dp
}

/**
 * 统一转圈：主色弧 + 发丝轨道（轨道让等待有「槽位」感，不是一根孤弧
 * 在空白里转）。视频面等固定深底场景传 color 覆写（如白色），轨道
 * 仍按同色发丝派生，不再各页手配 trackColor。
 */
@Composable
fun YzLoadingSpinner(
    modifier: Modifier = Modifier,
    size: Dp = YzSpinnerSize.standard,
    color: Color? = null,
) {
    val arc = color ?: MaterialTheme.colorScheme.primary
    CircularProgressIndicator(
        modifier = modifier.size(size),
        color = arc,
        trackColor = arc.copy(alpha = .16f),
        strokeWidth = if (size >= YzSpinnerSize.standard) 2.5.dp else 2.dp,
    )
}

/**
 * 输入框配色（配 shape = YzShape.prowControl 使用）：静默玻璃容器 +
 * 发丝描边，聚焦时主色描边、容器提亮一档、标签转主色——聚焦信号
 * 靠描边与面色，不靠平涂。错误态只染描边/标签/光标，容器不红平涂。
 */
@Composable
fun yzOutlinedTextFieldColors(): TextFieldColors {
    val c = MaterialTheme.colorScheme
    return OutlinedTextFieldDefaults.colors(
        focusedTextColor = c.onSurface,
        unfocusedTextColor = c.onSurface,
        disabledTextColor = c.onSurface.copy(alpha = YzAlpha.disabled),
        errorTextColor = c.onSurface,
        focusedContainerColor = c.surfaceContainerHigh.copy(alpha = .55f),
        unfocusedContainerColor = c.surfaceContainer.copy(alpha = .45f),
        disabledContainerColor = c.surfaceContainer.copy(alpha = .30f),
        errorContainerColor = c.surfaceContainer.copy(alpha = .45f),
        cursorColor = c.primary,
        errorCursorColor = c.error,
        focusedBorderColor = c.primary,
        unfocusedBorderColor = c.outlineVariant.copy(alpha = YzAlpha.border),
        disabledBorderColor = c.outlineVariant.copy(alpha = YzAlpha.disabled),
        errorBorderColor = c.error,
        focusedLabelColor = c.primary,
        unfocusedLabelColor = c.onSurfaceVariant,
        disabledLabelColor = c.onSurfaceVariant.copy(alpha = YzAlpha.disabled),
        errorLabelColor = c.error,
        focusedPlaceholderColor = c.onSurfaceVariant.copy(alpha = .70f),
        unfocusedPlaceholderColor = c.onSurfaceVariant.copy(alpha = .70f),
        disabledPlaceholderColor = c.onSurfaceVariant.copy(alpha = YzAlpha.disabled),
        focusedSupportingTextColor = c.onSurfaceVariant,
        unfocusedSupportingTextColor = c.onSurfaceVariant,
        errorSupportingTextColor = c.error,
        focusedLeadingIconColor = c.primary,
        unfocusedLeadingIconColor = c.onSurfaceVariant,
        disabledLeadingIconColor = c.onSurfaceVariant.copy(alpha = YzAlpha.disabled),
        errorLeadingIconColor = c.error,
        focusedTrailingIconColor = c.onSurfaceVariant,
        unfocusedTrailingIconColor = c.onSurfaceVariant,
        disabledTrailingIconColor = c.onSurfaceVariant.copy(alpha = YzAlpha.disabled),
        errorTrailingIconColor = c.error,
    )
}
