package dev.yingzhou.app.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.player.kernel.BufferPreset
import dev.yingzhou.app.player.kernel.DecoderMode
import dev.yingzhou.app.player.kernel.KernelOptionsStore

// 优化53 路A：旧版只有单选圆点可点、文字区点了没反应，选中只靠
// 圆点；新版整行统一单选行（实心主色+✓徽标），分组头层级统一。
@Composable
fun ExoDecoderDialog(onApply: () -> Unit, onDismiss: () -> Unit,
    kernelId: String = "exo") {
    val context = LocalContext.current
    val store = remember { KernelOptionsStore(context) }
    var options by remember { mutableStateOf(store.read()) }
    PlayerSettingsDialog(onDismissRequest = onDismiss, title = { Text("解码与缓冲") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // 硬软解/缓冲对三核都真应用（Media3 解码器排序+LoadControl、
            // IJK mediacodec+max-buffer-size、MPV hwdec+demuxer 缓存），
            // 保存后按新选项重建当前内核、保留进度，不拽回首选核。
            Text("当前内核：${FunctionPanelRules.kernelDisplayLabel(kernelId)}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold)
            Text("保存后立即应用到当前内核并保留进度；直播走直播小缓冲，不套点播预设。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            DecoderMode.entries.forEach { mode ->
                PlayerSelectionRow(
                    title = mode.title, subtitle = mode.detail,
                    selected = options.decoderMode == mode,
                ) {
                    options = options.copy(decoderMode = mode,
                        hardwareDecoding = mode != DecoderMode.SOFTWARE)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("缓冲预设", style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold)
            BufferPreset.entries.forEach { preset ->
                PlayerSelectionRow(
                    title = preset.title,
                    subtitle = "起播攒 ${preset.startMs / 1000.0} 秒 · 缓冲 ${preset.minMs / 1000}–${preset.maxMs / 1000} 秒 · 卡顿恢复攒 ${preset.rebufferMs / 1000.0} 秒",
                    selected = options.buffer == preset,
                ) { options = options.copy(buffer = preset) }
            }
        } }, confirmButton = { TextButton(onClick = { store.write(options); onApply() }) { Text("保存并应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}
