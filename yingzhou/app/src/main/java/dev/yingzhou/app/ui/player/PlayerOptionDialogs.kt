package dev.yingzhou.app.ui.player

import dev.yingzhou.app.ui.YzChip
import dev.yingzhou.app.ui.YzShape
import dev.yingzhou.app.ui.yzOutlinedTextFieldColors

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
            verticalArrangement = Arrangement.spacedBy(9.dp)) {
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
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PlaybackSpeedRules.choices.chunked(4).forEach { rowValues ->
                    Row(Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(text, { text = it.take(12) },
                    modifier = Modifier.weight(1f), singleLine = true,
                    label = { Text("自定义倍速（0.25～8）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = parsed == null,
                    supportingText = { if (parsed == null) Text("输入有效的 0.25～8 倍速度") },
                    colors = yzOutlinedTextFieldColors(), shape = YzShape.prowControl)
                Button(onClick = { parsed?.let(onApply) }, enabled = parsed != null,
                    shape = YzShape.prowButton,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary.copy(alpha = .92f),
                        contentColor = MaterialTheme.colorScheme.onPrimary),
                    border = BorderStroke(1.dp,
                        androidx.compose.ui.graphics.Color.White.copy(alpha = .5f)),
                    modifier = Modifier.heightIn(min = 52.dp)) { Text("应用") }
            }
        } },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
}

/**
 * 内核小下拉（哥哥 2026-12-26）：点播放区内核名只弹锚定在键下的
 * 小筛选（自动/Media3/MPV/IJK），不跳转页面、不弹整页对话框；
 * 宽 148dp、每项 40dp，比参考小下拉再小一档。选中当场切
 * （调用方走 selectKernelSelection：落盘首选+保留进度，失败
 * 首选与内核双回滚）；不可用核置灰并标「不可用」，不摆假键。
 * 勾=当前选择（自动档勾自动），「使用中」=此刻实际在跑的核。
 */
@Composable
fun KernelSmallDropdown(expanded: Boolean, current: String,
    capabilities: List<KernelCapability>, selection: String,
    onSelect: (String) -> Unit, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val rules = dev.yingzhou.app.player.kernel.KernelSelectionRules
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss,
        modifier = Modifier.width(PlayerControlsRules.KERNEL_DROPDOWN_WIDTH_DP.dp),
        containerColor = colors.surfaceContainer.copy(alpha = .97f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, dev.yingzhou.app.ui.yzLiquidEdgeBrush(colors))) {
        rules.SELECTIONS.forEach { id ->
            val capability = capabilities.firstOrNull { it.id == id }
            val usable = id == rules.AUTO || capability?.usable == true
            val selected = rules.normalizeSelection(selection) == id
            val inUse = id != rules.AUTO &&
                FunctionPanelRules.isCurrentKernel(id, current)
            DropdownMenuItem(
                text = { Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(rules.selectionTitle(id),
                        fontSize = PlayerControlsRules.KERNEL_DROPDOWN_SP.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        color = when {
                            !usable -> colors.onSurfaceVariant.copy(alpha = .5f)
                            selected -> colors.primary
                            else -> colors.onSurface
                        },
                        modifier = Modifier.weight(1f))
                    when {
                        !usable -> Text("不可用", fontSize = 10.sp,
                            color = colors.onSurfaceVariant.copy(alpha = .6f))
                        selected -> Text("✓", fontSize = 13.sp,
                            fontWeight = FontWeight.Bold, color = colors.primary)
                        inUse -> Text("使用中", fontSize = 10.sp,
                            color = colors.onSurfaceVariant)
                    }
                } },
                enabled = usable,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier.height(
                    PlayerControlsRules.KERNEL_DROPDOWN_ITEM_DP.dp),
                onClick = { onDismiss(); onSelect(id) })
        }
    }
}
