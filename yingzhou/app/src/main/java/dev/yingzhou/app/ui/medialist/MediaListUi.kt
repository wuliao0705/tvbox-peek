package dev.yingzhou.app.ui.medialist

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import dev.yingzhou.app.ui.YzRadius
import dev.yingzhou.app.ui.YzSpace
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
    val style = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface)
    BasicTextField(
        value = value, onValueChange = onChange, singleLine = true,
        modifier = modifier.fillMaxWidth().semantics { contentDescription = hint }
            .clip(RoundedCornerShape(YzRadius.control))
            .background(yzQuietBrush(colors.surfaceContainerHigh, colors.surfaceContainer))
            .border(1.dp, colors.outlineVariant.copy(alpha = YzAlpha.border),
                RoundedCornerShape(YzRadius.control)),
        textStyle = style, cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(imeAction = if (onSubmit == null) ImeAction.Done else ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { if (canSubmit) onSubmit?.invoke() },
            onDone = { focus.clearFocus() }),
        decorationBox = { input ->
            Row(Modifier.fillMaxWidth().heightIn(min = YzIcon.touch).padding(start = YzSpace.rowGap),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(dev.yingzhou.app.ui.appGlyph("search"), null, Modifier.size(YzIcon.standard), tint = colors.onSurfaceVariant)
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
