package dev.yingzhou.app.ui.player

import dev.yingzhou.app.ui.YzChip
import dev.yingzhou.app.ui.YzShape
import dev.yingzhou.app.ui.yzOutlinedTextFieldColors

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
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
fun PlaybackKernelDialog(current: String, capabilities: List<KernelCapability>, onSelect: (String) -> Unit, onDismiss: () -> Unit,
    // 落盘首选（auto/exo/mpv/ijk）：自动档选中态靠它判定，
    // 当前实际内核另以「当前」徽标标在具体核行。
    selection: String = current) {
    val colors = MaterialTheme.colorScheme
    PlayerSettingsDialog(onDismissRequest = onDismiss, title = { Text("播放内核") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("切换时保留当前集、进度、速度和请求头。",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant)
            // 自动档：按片源选核（直播/老格式 IJK、MKV/ASS MPV、其余
            // Media3），失败走回退链；选中态与具体核的「当前」徽标分开。
            PlayerSelectionRow(
                title = "自动",
                subtitle = "按片源自动选 Media3 / MPV / IJK，失败自动换下一个",
                selected = dev.yingzhou.app.player.kernel.KernelSelectionRules
                    .isAuto(selection),
                badgeLabel = if (dev.yingzhou.app.player.kernel
                        .KernelSelectionRules.isAuto(selection))
                    "当前选择" else null,
            ) { onSelect(dev.yingzhou.app.player.kernel.KernelSelectionRules.AUTO) }
            if (capabilities.isEmpty()) Text("暂无可用内核",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp))
            // 优化53：当前内核实心主色+「✓ 当前」徽标（旧版浅底描边），
            // 与轨道/顺序/解码同一单选语言；不可用行降透明并写明原因。
            capabilities.forEach { capability ->
                val isCurrent = FunctionPanelRules.isCurrentKernel(capability.id, current)
                val isSelected = !dev.yingzhou.app.player.kernel
                    .KernelSelectionRules.isAuto(selection) &&
                    FunctionPanelRules.isCurrentKernel(capability.id, selection)
                PlayerSelectionRow(
                    title = capability.title,
                    subtitle = FunctionPanelRules.kernelDetail(
                        capability.enabled, capability.available, capability.detail),
                    selected = isSelected,
                    enabled = capability.usable,
                    badgeLabel = when {
                        isCurrent && !dev.yingzhou.app.player.kernel
                            .KernelSelectionRules.isAuto(selection) -> "当前"
                        isCurrent -> "正在使用"
                        else -> null
                    },
                ) { onSelect(capability.id) }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
}
