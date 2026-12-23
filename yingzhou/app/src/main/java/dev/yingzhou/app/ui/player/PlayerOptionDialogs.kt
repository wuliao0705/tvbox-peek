package dev.yingzhou.app.ui.player

import dev.yingzhou.app.ui.yzOutlinedTextFieldColors

import dev.yingzhou.app.ui.YzShape

import dev.yingzhou.app.ui.YzChip

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.player.PlaybackSpeedRules
import dev.yingzhou.app.player.kernel.KernelCapability

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlaybackSpeedDialog(current: Float, hold: Boolean, onApply: (Float) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(current.toString()) }
    val parsed = PlaybackSpeedRules.parse(text)
    PlayerSettingsDialog(onDismissRequest = onDismiss,
        title = { Text(if (hold) "长按加速倍速" else "播放速度") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(if (hold) "长按画面时应用，松开后恢复原速度。" else "预设或输入 0.25～8 之间的速度。")
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PlaybackSpeedRules.choices.forEach { value ->
                    YzChip(PlaybackSpeedRules.label(value), selected = parsed == value, onClick = { text = value.toString() })
                }
            }
            OutlinedTextField(text, { text = it.take(12) }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("自定义倍速（0.25～8）") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), isError = parsed == null,
                supportingText = { if (parsed == null) Text("输入有效的 0.25～8 倍速度") }, colors = yzOutlinedTextFieldColors(), shape = YzShape.prowControl)
        } },
        confirmButton = { TextButton(onClick = { parsed?.let(onApply) }, enabled = parsed != null) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

@Composable
fun PlaybackKernelDialog(current: String, capabilities: List<KernelCapability>, onSelect: (String) -> Unit, onDismiss: () -> Unit) {
    PlayerSettingsDialog(onDismissRequest = onDismiss, title = { Text("播放内核") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("切换时保留当前集、进度、速度和请求头。", style = MaterialTheme.typography.bodySmall)
            capabilities.forEach { capability ->
                Surface(shape = MaterialTheme.shapes.medium,
                    color = if (capability.id == current || (capability.id == "exo" && current == "exo-media3"))
                        MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant) {
                    TextButton(onClick = { onSelect(capability.id) }, enabled = capability.usable,
                        modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(capability.title)
                            Text(when { !capability.enabled -> "内核插件已停用，在插件中心启用后可选"; capability.available -> capability.detail; else -> "运行依赖暂未就绪" },
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
}
