package dev.yingzhou.app.ui.player

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.player.kernel.*

@Composable
fun ExoDecoderDialog(onApply: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val store = remember { KernelOptionsStore(context) }
    var options by remember { mutableStateOf(store.read()) }
    PlayerSettingsDialog(onDismissRequest = onDismiss, title = { Text("解码与缓冲") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("Exo / Media3", style = MaterialTheme.typography.titleSmall)
            DecoderMode.entries.forEach { mode ->
                Row {
                    RadioButton(options.decoderMode == mode, { options = options.copy(decoderMode = mode, hardwareDecoding = mode != DecoderMode.SOFTWARE) })
                    Column(Modifier.weight(1f).padding(top = 10.dp)) {
                        Text(mode.title); Text(mode.detail, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("缓冲预设", style = MaterialTheme.typography.titleSmall)
            BufferPreset.entries.forEach { preset -> Row {
                RadioButton(options.buffer == preset, { options = options.copy(buffer = preset) })
                Text(preset.title, Modifier.padding(top = 12.dp))
            } }
        } }, confirmButton = { TextButton(onClick = { store.write(options); onApply() }) { Text("保存并应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}
