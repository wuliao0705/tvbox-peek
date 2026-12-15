package dev.yingzhou.app.ui.player

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.yingzhou.app.player.PlaybackItem
import kotlinx.coroutines.delay
import java.net.URI

@Composable
fun PlaybackAddressDialog(item: PlaybackItem, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val blocks = remember(item) { item.addressBlocks() }
    var revealed by remember(item.identity, blocks) { mutableIntStateOf(-1) }
    var feedback by remember(item.identity, blocks) { mutableStateOf("") }
    var copies by remember { mutableIntStateOf(0) }
    LaunchedEffect(copies) {
        if (copies > 0) {
            delay(2200)
            feedback = ""
        }
    }
    Dialog(onDismissRequest = onDismiss) {
        val colors = MaterialTheme.colorScheme
        Surface(shape = RoundedCornerShape(22.dp), color = colors.surfaceContainerHigh) {
            Column(Modifier.fillMaxWidth().heightIn(max = 680.dp).padding(horizontal = 20.dp, vertical = 10.dp)) {
                Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(dev.yingzhou.app.ui.appGlyph("link"), null, tint = colors.primary)
                    Text("播放地址信息", style = MaterialTheme.typography.titleLarge)
                }
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    blocks.forEachIndexed { index, (label, value) ->
                        val preview = remember(index, value) { addressPreview(index, value) }
                        val masked = preview != value
                        val showing = revealed == index
                        val (icon, tint) = when (index) {
                            0 -> dev.yingzhou.app.ui.appGlyph("label") to Color(0xFFE1992E)
                            1 -> dev.yingzhou.app.ui.appGlyph("external") to Color(0xFF459CEA)
                            2 -> dev.yingzhou.app.ui.appGlyph("play-circle") to Color(0xFF48AD77)
                            else -> dev.yingzhou.app.ui.appGlyph("globe") to colors.tertiary
                        }
                        Column {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Icon(icon, null, Modifier.size(22.dp), tint = tint)
                                Spacer(Modifier.width(8.dp))
                                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                if (masked) IconButton({ revealed = if (showing) -1 else index }, Modifier.size(48.dp)) {
                                    Icon(if (showing) dev.yingzhou.app.ui.appGlyph("eye-off") else dev.yingzhou.app.ui.appGlyph("eye"),
                                        if (showing) "隐藏$label" else "查看$label", Modifier.size(22.dp),
                                        tint = colors.onSurfaceVariant)
                                }
                                IconButton(onClick = {
                                    feedback = if (copyAddress(context, label, value)) "已复制：$label" else "复制失败"
                                    copies++
                                }, modifier = Modifier.size(48.dp), enabled = value.isNotEmpty()) {
                                    Icon(dev.yingzhou.app.ui.appGlyph("copy"), "复制${label}原文", Modifier.size(22.dp),
                                        tint = if (value.isEmpty()) colors.outline else colors.primary)
                                }
                            }
                            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp),
                                color = Color.Transparent, border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = .6f))) {
                                SelectionContainer {
                                    Text(if (showing) value else preview.ifEmpty { "（空）" },
                                        Modifier.fillMaxWidth().padding(12.dp), style = MaterialTheme.typography.bodySmall,
                                        color = if (masked && !showing) colors.onSurfaceVariant else colors.onSurface,
                                        fontFamily = if (index == 0) null else FontFamily.Monospace)
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(feedback, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.labelMedium, color = colors.primary)
                    TextButton(onClick = onDismiss) { Text("关闭") }
                }
            }
        }
    }
}

// Never put credentials, signed paths, opaque play tokens or headers in the default text tree.
private fun addressPreview(index: Int, value: String): String {
    if (value.isEmpty()) return ""
    if (index == 0 && value.none { it in ":=/?@&#\r\n" }) return value
    if (index == 1 || index == 2) {
        val uri = runCatching { URI(value) }.getOrNull()
        if (uri?.host != null && (uri.scheme == "https" || uri.scheme == "http")) {
            val port = if (uri.port >= 0) ":${uri.port}" else ""
            return "${uri.scheme}://${uri.host}$port/••••••"
        }
    }
    return "••••••••"
}

private fun copyAddress(context: Context, label: String, value: String): Boolean = runCatching {
    val clipboard = checkNotNull(context.getSystemService(ClipboardManager::class.java))
    val clip = ClipData.newPlainText(label, value)
    // The platform key is also supported on versions predating the named API 33 constant.
    clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    clipboard.setPrimaryClip(clip)
}.isSuccess
