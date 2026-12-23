package dev.yingzhou.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.yingzhou.app.themes.LibraryTheme
import dev.yingzhou.app.ui.home.HomeLayoutSpec
import dev.yingzhou.app.ui.home.HomeViewModel

/** Only an explicit tap on Apply can commit a package. Day/night is local to this window. */
@Composable
internal fun ThemePreviewDialog(
    entry: LibraryTheme?, homeVm: HomeViewModel, onDismiss: () -> Unit,
    layout: HomeLayoutSpec? = null, busy: Boolean = false, onApply: (() -> Unit)? = null,
    applied: Boolean = false, startWithSource: Boolean = false, focus: String? = null, initialDark: Boolean? = null,
    onEdit: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val theme = entry?.manifest
    val canApply = layout == null && entry != null && onApply != null
    val currentDark = initialDark ?: dev.yingzhou.app.ui.LocalThemeDark.current
    var dark by rememberSaveable(currentDark, entry?.key) { mutableStateOf(currentDark) }
    var source by rememberSaveable { mutableStateOf(startWithSource && canApply) }
    val holder = rememberSaveableStateHolder()
    val busyEscape = dev.yingzhou.app.ui.rememberBusyEscape(busy)
    Dialog(onDismissRequest = { if (!busy || busyEscape) onDismiss() }, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
        dismissOnBackPress = !busy || busyEscape, dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxSize(), color = colors.surface) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 3.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss, enabled = !busy || busyEscape) {
                        Icon(dev.yingzhou.app.ui.appGlyph("arrow"), "退出预览")
                    }
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(theme?.name ?: "默认主题", style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (!canApply) "当前布局预览" else if (source) "主题源码 · 只读" else "首页预览 · 配色与底栏全局生效",
                            style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                        if (busyEscape) dev.yingzhou.app.ui.BusyEscapeHint()
                    }
                    if (canApply) {
                        Button(enabled = !busy && !applied, onClick = { onApply?.invoke() },
                            contentPadding = PaddingValues(horizontal = 15.dp, vertical = 10.dp)) {
                            if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            else Icon(dev.yingzhou.app.ui.appGlyph("check"), null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (applied) "已应用" else "应用主题", style = MaterialTheme.typography.labelLarge)
                        }
                    } else TextButton(onClick = onDismiss) { Text("继续调整", style = MaterialTheme.typography.labelLarge) }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!source) {
                        StudioSwitch(listOf("浅色", "深色"), if (dark) 1 else 0, Modifier.widthIn(max = 168.dp).weight(1f)) {
                            dark = it == 1
                        }
                    } else {
                        Text("theme.json", Modifier.weight(1f), fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    }
                    if (canApply && onEdit != null && !source) {
                        TextButton(enabled = !busy, onClick = onEdit) {
                            Icon(dev.yingzhou.app.ui.appGlyph("palette"), null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("以此为底制作", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    if (canApply) {
                        Spacer(Modifier.weight(.08f))
                        TextButton(enabled = !busy || busyEscape, onClick = { source = !source }) {
                            Icon(if (source) dev.yingzhou.app.ui.appGlyph("eye") else dev.yingzhou.app.ui.appGlyph("code"), null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (source) "返回预览" else "查看源码", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                    holder.SaveableStateProvider(if (source) "source" else "live") {
                        if (source && theme != null) ThemeSource(theme.original)
                        else LiveHomePreview(entry = entry, homeVm = homeVm, dark = dark, layout = layout, focus = focus)
                    }
                }
            }
        }
    }
}

/** Preserve the exact manifest (including whitespace). Lazy lines allow scrolling long files. */
@Composable
private fun ThemeSource(original: String) {
    val colors = MaterialTheme.colorScheme
    val lines = remember(original) { original.lines() }
    LazyColumn(Modifier.fillMaxSize().background(colors.background), contentPadding = PaddingValues(vertical = 14.dp)) {
        itemsIndexed(lines, key = { index, _ -> index }) { index, line ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                Text((index + 1).toString().padStart(lines.size.toString().length), fontSize = 12.sp,
                    lineHeight = 21.sp, color = colors.onSurfaceVariant, fontFamily = FontFamily.Monospace)
                Spacer(Modifier.width(14.dp))
                SelectionContainer(Modifier.weight(1f)) {
                    Text(line, color = if (line.contains(": ")) colors.onBackground else colors.primary,
                        style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace, lineHeight = 21.sp)
                }
            }
        }
    }
}
