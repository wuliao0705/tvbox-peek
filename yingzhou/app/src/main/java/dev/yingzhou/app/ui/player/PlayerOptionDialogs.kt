package dev.yingzhou.app.ui.player

import dev.yingzhou.app.ui.YzChip
import dev.yingzhou.app.ui.YzShape
import dev.yingzhou.app.ui.appGlyph
import dev.yingzhou.app.ui.yzOutlinedTextFieldColors
import dev.yingzhou.app.ui.yzPressable

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.player.PlaybackSpeedRules
import dev.yingzhou.app.player.kernel.KernelCapability

// 作者：无聊
// 优化41 播放页重做·功能区：倍速/内核弹窗。
// 倍速旧版：预设 chip 点了只填输入框、还要再点应用，两步一件事；
// 输入框初值带多余零（1.0）。新版预设点按即生效（与功能面板快捷
// 档同口径），自定义保留输入+应用，当前值在窗内大字可见。
// 内核旧版：TextButton 塞 Surface，当前内核只靠底色、无勾选标记，
// 不可用行点了没反应也不说为何。新版整行单选、当前带勾+徽标、
// 不可用降透明并写明原因。回调签名不变。

@Composable
fun PlaybackSpeedDialog(current: Float, hold: Boolean, onApply: (Float) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(FunctionPanelRules.speedInputText(current)) }
    val parsed = PlaybackSpeedRules.parse(text)
    PlayerSettingsDialog(onDismissRequest = onDismiss,
        title = { Text(if (hold) "长按加速倍速" else "播放速度") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (hold) "长按画面时应用，松开恢复原速度" else "点预设即生效",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f))
                Text("当前 ${PlaybackSpeedRules.label(current)}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary)
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PlaybackSpeedRules.choices.chunked(4).forEach { rowValues ->
                    Row(Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowValues.forEach { value ->
                            YzChip(PlaybackSpeedRules.label(value),
                                selected = FunctionPanelRules.isSpeedSelected(current, value),
                                modifier = Modifier.weight(1f),
                                onClick = { onApply(value) })
                        }
                        repeat(4 - rowValues.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .35f))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(text, { text = it.take(12) },
                    modifier = Modifier.weight(1f), singleLine = true,
                    label = { Text("自定义倍速（0.25～8）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = parsed == null,
                    supportingText = { if (parsed == null) Text("输入有效的 0.25～8 倍速度") },
                    colors = yzOutlinedTextFieldColors(), shape = YzShape.prowControl)
                Button(onClick = { parsed?.let(onApply) }, enabled = parsed != null,
                    shape = YzShape.prowButton,
                    modifier = Modifier.heightIn(min = 56.dp)) { Text("应用") }
            }
        } },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
}

@Composable
fun PlaybackKernelDialog(current: String, capabilities: List<KernelCapability>, onSelect: (String) -> Unit, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    PlayerSettingsDialog(onDismissRequest = onDismiss, title = { Text("播放内核") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("切换时保留当前集、进度、速度和请求头。",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant)
            if (capabilities.isEmpty()) Text("暂无可用内核",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp))
            capabilities.forEach { capability ->
                val isCurrent = FunctionPanelRules.isCurrentKernel(capability.id, current)
                Row(Modifier.fillMaxWidth().clip(YzShape.prowCard)
                    .background(if (isCurrent) colors.primaryContainer.copy(alpha = .55f)
                                else colors.surfaceContainerLow)
                    .border(1.dp, if (isCurrent) colors.primary.copy(alpha = .55f)
                                  else colors.outlineVariant.copy(alpha = .4f),
                        YzShape.prowCard)
                    .alpha(if (capability.usable || isCurrent) 1f else .55f)
                    .yzPressable(onClick = { onSelect(capability.id) },
                        enabled = capability.usable, pressedScale = .98f)
                    .semantics {
                        selected = isCurrent
                        contentDescription = capability.title +
                            if (isCurrent) "，当前内核" else ""
                    }
                    .heightIn(min = 64.dp)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(appGlyph(if (isCurrent) "check-circle" else "kernel"), null,
                        Modifier.size(24.dp),
                        tint = if (isCurrent) colors.primary else colors.onSurfaceVariant)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(capability.title, style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        Text(FunctionPanelRules.kernelDetail(
                                capability.enabled, capability.available, capability.detail),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                    }
                    if (isCurrent) Box(Modifier.clip(RoundedCornerShape(8.dp, 3.dp, 8.dp, 3.dp))
                        .background(colors.primary)
                        .padding(horizontal = 8.dp, vertical = 3.dp)) {
                        Text("当前", style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold, color = colors.onPrimary)
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
}
