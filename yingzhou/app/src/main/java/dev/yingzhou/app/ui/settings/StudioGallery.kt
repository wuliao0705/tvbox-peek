package dev.yingzhou.app.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.themes.LibraryTheme
import dev.yingzhou.app.ui.home.HomeThemeOptions
import dev.yingzhou.app.ui.yingzhouThemeColorScheme
import dev.yingzhou.app.ui.yzPressScale
import dev.yingzhou.app.ui.appearance.pageAppearanceColor

@Composable
internal fun StudioCurrent(current: LibraryTheme?, enabled: Boolean, onStop: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    StudioPanel {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.control)).background(colors.surfaceContainerHigh.copy(alpha = .55f)),
                contentAlignment = Alignment.Center) {
                if (current != null) CoverArt(current)
                else Icon(dev.yingzhou.app.ui.appGlyph("image"), null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(current?.manifest?.name ?: "默认主题", style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // 路F：当前主题露真实简介两行（与卡片同口径），默认主题才报通用说明。
                if (current == null) StudioNote("首页使用默认配色与纯色背景")
                else Text(SettingsVisualRules.themeCardDescription(
                        current.manifest.description, current.manifest.author),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    minLines = SettingsVisualRules.THEME_DESCRIPTION_LINES,
                    maxLines = SettingsVisualRules.THEME_DESCRIPTION_LINES,
                    overflow = TextOverflow.Ellipsis)
            }
            if (current != null) TextButton(onClick = onStop, enabled = enabled) {
                Text("停用主题", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
internal fun StudioSearch(query: String, onQuery: (String) -> Unit, labels: List<String>, selected: Int,
    onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(query, { onQuery(it.take(128)) }, Modifier.fillMaxWidth(), singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            textStyle = MaterialTheme.typography.bodyLarge,
            leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("search"), null, Modifier.size(22.dp)) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { onQuery("") }) {
                    Icon(dev.yingzhou.app.ui.appGlyph("close"), "清空搜索", Modifier.size(20.dp))
                }
            },
            placeholder = { Text("搜索主题、作者或关键词", style = MaterialTheme.typography.bodyLarge) },
            shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card),
            colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = colors.outlineVariant,
                unfocusedContainerColor = dev.yingzhou.app.ui.appearance.pageAppearanceColor(dense = true, surface = colors.surface),
                focusedContainerColor = dev.yingzhou.app.ui.appearance.pageAppearanceColor(dense = true, surface = colors.surface)))
        StudioPanel { StudioSwitch(labels, selected, onSelect = onSelect) }
    }
}

/** Palette swatch only: theme wallpaper artwork is never rendered. */
@Composable
private fun CoverArt(entry: LibraryTheme) {
    val theme = entry.manifest
    val dark = dev.yingzhou.app.ui.LocalThemeDark.current
    val swatch = remember(theme, dark) {
        yingzhouThemeColorScheme(theme, dark, wallpaperRequested = false)
    }
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(
        listOf(swatch.primary, swatch.primaryContainer, swatch.surface))))
}

@Composable
internal fun StudioCoverCard(entry: LibraryTheme, builtin: Boolean, active: Boolean, enabled: Boolean,
    preview: () -> Unit, source: () -> Unit, export: () -> Unit, delete: () -> Unit, stop: () -> Unit,
    edit: () -> Unit = {}) {
    var expanded by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val theme = entry.manifest
    val pressSource = remember { MutableInteractionSource() }
    val hero = HomeThemeOptions.heroes.firstOrNull { it.value == theme.home.heroStyle }?.label.orEmpty()
    val view = when (theme.home.cardStyle) {
        "list" -> "信息列表"
        "landscape" -> "双列横卡"
        "square" -> "方形封面"
        "overlay" -> "图内片名"
        "magazine" -> "杂志编排"
        else -> "${theme.home.effectiveColumns} 列海报"
    }
    Surface(shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card), color = colors.surfaceContainerLow.copy(alpha = .92f),
        border = if (active) BorderStroke(2.dp, colors.primary) else null) {
        Column(Modifier.fillMaxWidth().semantics { selected = active }
            .yzPressScale(pressSource, .985f)
            .clickable(pressSource, indication = ripple(), enabled = enabled,
                onClickLabel = "预览主题", role = Role.Button, onClick = preview)) {
            Box(Modifier.fillMaxWidth().aspectRatio(1.42f)) {
                CoverArt(entry)
                Surface(modifier = Modifier.align(Alignment.TopStart).padding(9.dp),
                    color = if (active) colors.primary else Color.Black.copy(alpha = .6f),
                    contentColor = if (active) colors.onPrimary else Color.White, shape = RoundedCornerShape(8.dp)) {
                    Row(Modifier.padding(horizontal = 7.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        if (active) Icon(dev.yingzhou.app.ui.appGlyph("check"), null, Modifier.size(14.dp))
                        Text(SettingsVisualRules.selectedBadgeLabel(active, "使用中", if (builtin) "内置" else "我的"),
                            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
                Box(Modifier.align(Alignment.TopEnd)) {
                    IconButton(onClick = { expanded = true }, enabled = enabled) {
                        Box(Modifier.size(29.dp).background(Color.Black.copy(alpha = .54f), CircleShape),
                            contentAlignment = Alignment.Center) {
                            Icon(dev.yingzhou.app.ui.appGlyph("more"), "管理${theme.name}", Modifier.size(18.dp), tint = Color.White)
                        }
                    }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        DropdownMenuItem(text = { Text("以此为底制作") }, leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("palette"), null) },
                            onClick = { expanded = false; edit() })
                        DropdownMenuItem(text = { Text("查看源码") }, leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("code"), null) },
                            onClick = { expanded = false; source() })
                        DropdownMenuItem(text = { Text("导出主题文件") }, leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("upload"), null) },
                            onClick = { expanded = false; export() })
                        if (active) DropdownMenuItem(text = { Text("停用主题") },
                            leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("image"), null) }, onClick = { expanded = false; stop() })
                        else if (!builtin) DropdownMenuItem(text = { Text("删除主题", color = colors.error) },
                            leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("delete"), null, tint = colors.error) },
                            onClick = { expanded = false; delete() })
                    }
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(theme.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
                        color = if (active) colors.primary else colors.onSurface,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(dev.yingzhou.app.ui.appGlyph("chevron"), null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                }
                Text("$hero · $view", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                // 路F 主题简介两行：manifest.description 此前卡上根本不露，
                // 9 套内置简介白写；固定两行占位，网格卡等高、扫读可比。
                Text(SettingsVisualRules.themeCardDescription(theme.description, theme.author),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    minLines = SettingsVisualRules.THEME_DESCRIPTION_LINES,
                    maxLines = SettingsVisualRules.THEME_DESCRIPTION_LINES,
                    overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
