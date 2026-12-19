package dev.yingzhou.app.ui.medialist

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.YzAlpha
import dev.yingzhou.app.ui.YzGhostButton
import dev.yingzhou.app.ui.YzHairline
import dev.yingzhou.app.ui.YzIcon
import dev.yingzhou.app.ui.YzIconButton
import dev.yingzhou.app.ui.LocalThemeDark
import dev.yingzhou.app.ui.YzElevation
import dev.yingzhou.app.ui.YzShape
import dev.yingzhou.app.ui.YzSpace
import dev.yingzhou.app.ui.yzEdgeBrush
import dev.yingzhou.app.ui.YzSubPageHeader
import dev.yingzhou.app.ui.YzTextTabs
import dev.yingzhou.app.ui.yzQuietBrush

/**
 * 媒体列表共享件：只做签名适配，视觉全部委托设计系统共享组件
 * （YzIconButton/YzSubPageHeader/YzHairline/YzTextTabs），不再自绘一套。
 */
@Composable
internal fun MediaAction(
    image: ImageVector,
    label: String,
    enabled: Boolean = true,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onClick: () -> Unit,
) {
    YzIconButton(image, label, onClick, enabled = enabled, tint = tint)
}

@Composable
internal fun MediaTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    count: Int? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    YzSubPageHeader(title = title, count = count, onBack = onBack, actions = actions)
}

@Composable
internal fun MediaDivider(modifier: Modifier = Modifier) {
    YzHairline(modifier)
}

/**
 * 文字页签：委托 YzTextTabs。调用方已给页边距，这里传 0 不再叠一层，
 * 页签与内容左缘对齐。
 */
@Composable
internal fun MediaTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    YzTextTabs(labels, selected, onSelect, horizontalPadding = 0.dp)
}

@Composable
internal fun MediaQuery(
    value: String,
    onChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
    onSubmit: (() -> Unit)? = null,
    submitEnabled: Boolean = true,
) {
    val focus = LocalFocusManager.current
    val canSubmit = submitEnabled && value.isNotBlank()
    val colors = MaterialTheme.colorScheme
    // 焦点层级：聚焦时描边升主色 2dp + 色影加深，输入态一眼可辨。
    var focused by remember { mutableStateOf(false) }
    val style = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface)
    BasicTextField(
        value = value, onValueChange = onChange, singleLine = true,
        modifier = modifier.fillMaxWidth().semantics { contentDescription = hint }
            .onFocusChanged { focused = it.isFocused }
            .shadow(if (focused) YzElevation.raised else YzElevation.card,
                YzShape.prowControl, clip = false,
                ambientColor = colors.primary.copy(
                    alpha = if (focused) YzAlpha.glow else .14f),
                spotColor = colors.primary.copy(
                    alpha = if (focused) YzAlpha.glow else .10f))
            .clip(YzShape.prowControl)
            .background(yzQuietBrush(colors.surfaceContainerHigh, colors.surfaceContainer))
            .border(if (focused) 2.dp else 1.dp,
                if (focused) Brush.linearGradient(
                    listOf(colors.primary, colors.tertiary))
                else yzEdgeBrush(LocalThemeDark.current, colors.primary,
                    colors.outlineVariant),
                YzShape.prowControl),
        textStyle = style, cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(imeAction = if (onSubmit == null) ImeAction.Done else ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { if (canSubmit) onSubmit?.invoke() },
            onDone = { focus.clearFocus() }),
        decorationBox = { input ->
            Row(Modifier.fillMaxWidth().heightIn(min = YzIcon.touch).padding(start = YzSpace.rowGap),
                verticalAlignment = Alignment.CenterVertically) {
                // 搜索图标进船头小座，聚焦时座面转主色容器，与描边同步升层级。
                Box(Modifier.size(34.dp).clip(YzShape.prowBadge)
                    .background(if (focused)
                        colors.primaryContainer.copy(alpha = .85f)
                        else colors.surfaceContainerHigh.copy(alpha = .55f)),
                    contentAlignment = Alignment.Center) {
                    Icon(dev.yingzhou.app.ui.appGlyph("search"), null,
                        Modifier.size(YzIcon.inline),
                        tint = if (focused) colors.primary
                            else colors.onSurfaceVariant)
                }
                Spacer(Modifier.width(YzSpace.chipGap))
                Box(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    if (value.isEmpty()) Text(hint, style = style, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    input()
                }
                if (value.isNotEmpty()) MediaAction(dev.yingzhou.app.ui.appGlyph("close"), "清空输入") { onChange("") }
                if (onSubmit != null) YzGhostButton("搜索", onSubmit, enabled = canSubmit)
            }
        },
    )
}
