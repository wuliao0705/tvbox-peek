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
fun ExoDecoderDialog(onApply: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val store = remember { KernelOptionsStore(context) }
    var options by remember { mutableStateOf(store.read()) }
    PlayerSettingsDialog(onDismissRequest = onDismiss, title = { Text("解码与缓冲") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Exo / Media3", style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold)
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
                    selected = options.buffer == preset,
                ) { options = options.copy(buffer = preset) }
            }
        } }, confirmButton = { TextButton(onClick = { store.write(options); onApply() }) { Text("保存并应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}
