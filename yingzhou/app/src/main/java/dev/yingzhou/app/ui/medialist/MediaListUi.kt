package dev.yingzhou.app.ui.medialist

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun MediaAction(
    image: ImageVector,
    label: String,
    enabled: Boolean = true,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp),
        colors = IconButtonDefaults.iconButtonColors(contentColor = tint)) {
        Icon(image, label, Modifier.size(22.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MediaTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    count: Int? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val panel = Color.Transparent
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(containerColor = panel,
            scrolledContainerColor = panel),
        navigationIcon = {
            if (onBack != null) MediaAction(dev.yingzhou.app.ui.appGlyph("arrow"), "返回", onClick = onBack)
        },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (count != null) Text(count.toString(), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        actions = actions,
    )
}

@Composable
internal fun MediaDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(modifier, thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .4f))
}

/**
 * 文字页签：与 YzTextTabs 同式（下划线主色）。
 * 调用方已给 16dp 页边距，这里不再叠一层——旧版双重内边距使页签与内容左缘对不齐。
 */
@Composable
internal fun MediaTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().selectableGroup().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        labels.forEachIndexed { index, label ->
            val active = index == selected
            Box(Modifier.heightIn(min = 48.dp)
                .selectable(active, role = Role.Tab, onClick = { onSelect(index) }),
                contentAlignment = Alignment.Center) {
                Text(label, Modifier.padding(vertical = 12.dp), maxLines = 1,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (active) androidx.compose.ui.text.font.FontWeight.Bold
                                 else androidx.compose.ui.text.font.FontWeight.Medium,
                    color = if (active) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.onSurfaceVariant)
                if (active) Spacer(Modifier.align(Alignment.BottomCenter).width(22.dp).height(3.dp)
                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)))
            }
        }
    }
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
            .background(colors.surfaceVariant.copy(alpha = .45f), RoundedCornerShape(12.dp)),
        textStyle = style, cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(imeAction = if (onSubmit == null) ImeAction.Done else ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { if (canSubmit) onSubmit?.invoke() },
            onDone = { focus.clearFocus() }),
        decorationBox = { input ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(dev.yingzhou.app.ui.appGlyph("search"), null, Modifier.size(22.dp), tint = colors.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    if (value.isEmpty()) Text(hint, style = style, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    input()
                }
                if (value.isNotEmpty()) MediaAction(dev.yingzhou.app.ui.appGlyph("close"), "清空输入") { onChange("") }
                if (onSubmit != null) TextButton(onClick = onSubmit, enabled = canSubmit,
                    modifier = Modifier.heightIn(min = 48.dp)) { Text("搜索") }
            }
        },
    )
}
