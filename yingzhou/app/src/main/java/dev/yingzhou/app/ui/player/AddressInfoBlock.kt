package dev.yingzhou.app.ui.player

import android.content.ClipData
import android.content.ClipboardManager
import android.os.PersistableBundle
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

/**
 * 播放地址信息常驻块（用户定：不要隐藏）。播放页显示当前线路/选集/实际地址，
 * 详情页显示所选线路/选集原始地址；全文可选、每行可复制，不打码不折叠。
 */
@Composable
internal fun AddressInfoBlock(
    title: String,
    lineName: String,
    episodeName: String,
    actualUrl: String,
    originalUrl: String = "",
    actualLabel: String = "实际播放地址",
    extra: String = "",
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var feedback by remember(actualUrl, originalUrl) { mutableStateOf("") }
    fun copy(label: String, value: String) {
        feedback = if (runCatching {
                val clip = ClipData.newPlainText(label, value)
                clip.description.extras = PersistableBundle().apply {
                    putBoolean("android.content.extra.IS_SENSITIVE", true)
                }
                checkNotNull(context.getSystemService(ClipboardManager::class.java))
                    .setPrimaryClip(clip)
            }.isSuccess) "已复制：$label" else "复制失败"
    }
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(dev.yingzhou.app.ui.appGlyph("link"), null,
                Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(6.dp))
            Text(title, style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f))
            if (feedback.isNotBlank()) Text(feedback,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary)
        }
        val line = listOf(lineName, episodeName).filter { it.isNotBlank() }
            .joinToString(" · ")
        if (extra.isNotBlank()) Text(extra,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (line.isNotBlank()) Text("线路：$line",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        AddressLine(actualLabel, actualUrl) { copy(actualLabel, actualUrl) }
        if (originalUrl.isNotBlank() && originalUrl != actualUrl) {
            AddressLine("原始链接", originalUrl) { copy("原始链接", originalUrl) }
        }
    }
}

@Composable
private fun AddressLine(label: String, value: String, onCopy: () -> Unit) {
    Row(Modifier.fillMaxWidth()
        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .38f),
            RoundedCornerShape(10.dp))
        .padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            SelectionContainer {
                Text(value.ifBlank { "（空）" },
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurface)
            }
        }
        IconButton(onClick = onCopy, enabled = value.isNotBlank(),
            modifier = Modifier.size(48.dp)) {
            Icon(dev.yingzhou.app.ui.appGlyph("copy"), "复制$label",
                Modifier.size(20.dp),
                tint = if (value.isBlank()) MaterialTheme.colorScheme.outline
                    else MaterialTheme.colorScheme.primary)
        }
    }
}
