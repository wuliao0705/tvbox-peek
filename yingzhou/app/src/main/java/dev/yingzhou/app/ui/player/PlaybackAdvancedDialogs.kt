package dev.yingzhou.app.ui.player

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.player.advanced.PlaybackAdvancedOptions
import dev.yingzhou.app.player.advanced.PlaybackBehaviorRules
import dev.yingzhou.app.player.advanced.PlaybackOrder
import dev.yingzhou.app.player.advanced.SkipSegments
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Deadline and the service timer must both use SystemClock.elapsedRealtime().
 * Draft edits and dismissal never cancel a running timer. Only the explicit button does.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdvancedTimerDialog(currentDeadline: Long, onSetMinutes: (Int) -> Unit,
    onCancelTimer: () -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("30") }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(currentDeadline) {
        while (true) { now = SystemClock.elapsedRealtime(); delay(1000L) }
    }
    val minutes = text.toIntOrNull()?.takeIf { it in 1..720 }
    PlayerSettingsDialog(onDismissRequest = onDismiss, title = { Text("定时关闭") }, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(when {
                currentDeadline <= 0L -> "当前未设置定时关闭"
                PlaybackBehaviorRules.timerRemainingMs(currentDeadline, now) > 0L ->
                    "剩余 ${PlaybackBehaviorRules.timerRemainingLabel(currentDeadline, now)}"
                else -> "计时已到期"
            })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(15, 30, 60, 90).forEach { value ->
                    FilterChip(selected = minutes == value, onClick = { text = value.toString() }, label = { Text("$value 分钟") })
                }
            }
            OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth(),
                singleLine = true, label = { Text("自定义分钟（1～720）") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), isError = minutes == null,
                supportingText = { if (minutes == null) Text("请输入 1～720 的整数") })
            if (currentDeadline > 0L) TextButton(onClick = { onCancelTimer(); onDismiss() }) { Text("关闭当前计时") }
        }
    }, confirmButton = { TextButton(enabled = minutes != null, onClick = { minutes?.let { onSetMinutes(it); onDismiss() } }) { Text("开始计时") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("返回") } })
}

@Composable
fun SkipSegmentsDialog(current: SkipSegments, onApply: (SkipSegments) -> Unit, onDismiss: () -> Unit) {
    val initial = remember { current.normalized() }
    var intro by remember { mutableStateOf(initial.introSeconds.toString()) }
    var outro by remember { mutableStateOf(initial.outroSeconds.toString()) }
    val introValue = intro.toIntOrNull()?.takeIf { it in 0..3600 }
    val outroValue = outro.toIntOrNull()?.takeIf { it in 0..3600 }
    PlayerSettingsDialog(onDismissRequest = onDismiss, title = { Text("跳过片头片尾") }, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("对当前来源的这部影片生效；0 表示不跳过。")
            OutlinedTextField(intro, { intro = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("片头秒数（0～3600）") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                isError = introValue == null, supportingText = { if (introValue == null) Text("请输入 0～3600 的整数") })
            OutlinedTextField(outro, { outro = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("片尾秒数（0～3600）") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                isError = outroValue == null, supportingText = { if (outroValue == null) Text("请输入 0～3600 的整数") })
            Text("时长未知或跳过过长时不执行；至少保留 10 秒且不少于全片的一半。", style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { intro = "0"; outro = "0" }) { Text("清空草稿") }
        }
    }, confirmButton = { TextButton(enabled = introValue != null && outroValue != null,
        onClick = { if (introValue != null && outroValue != null) { onApply(SkipSegments(introValue, outroValue)); onDismiss() } }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SubtitleStyleDialog(options: PlaybackAdvancedOptions, onApply: (PlaybackAdvancedOptions) -> Unit, onDismiss: () -> Unit) {
    var draft by remember { mutableStateOf(options.normalized()) }
    PlayerSettingsDialog(onDismissRequest = onDismiss, title = { Text("字幕样式") }, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.fillMaxWidth().background(Color(0xFF20232B)).padding(16.dp), contentAlignment = Alignment.Center) {
                Text("字幕效果预览", color = Color(draft.subtitleColor), fontSize = draft.subtitleSizeSp.sp,
                    modifier = Modifier.background(Color(draft.subtitleBackground)).padding(horizontal = 6.dp, vertical = 2.dp))
            }
            Text("字号：${draft.subtitleSizeSp.roundToInt()} sp")
            Slider(value = draft.subtitleSizeSp, onValueChange = { draft = draft.copy(subtitleSizeSp = it.roundToInt().toFloat()) },
                valueRange = 10f..48f, steps = 37)
            Text("距底部：${(draft.subtitleBottomPadding * 100f).roundToInt()}%")
            Slider(value = draft.subtitleBottomPadding, onValueChange = { draft = draft.copy(subtitleBottomPadding = it) },
                valueRange = 0f..0.5f)
            Text("文字颜色", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("白色" to -1, "黄色" to 0xFFFFEB3B.toInt(), "绿色" to 0xFF80E27E.toInt(),
                    "青色" to 0xFF80DEEA.toInt(), "粉色" to 0xFFF48FB1.toInt()).forEach { (name, color) ->
                    FilterChip(selected = draft.subtitleColor == color, onClick = { draft = draft.copy(subtitleColor = color) }, label = { Text(name) })
                }
            }
            Text("背景样式", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("透明" to 0, "半透明黑底" to 0x99000000.toInt(), "黑底" to 0xFF000000.toInt()).forEach { (name, color) ->
                    FilterChip(selected = draft.subtitleBackground == color, onClick = { draft = draft.copy(subtitleBackground = color) }, label = { Text(name) })
                }
            }
            Text("应用后使用描边文字，并覆盖字幕内置的字号与颜色。位置对未指定位置的字幕生效。", style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { draft = draft.copy(subtitleSizeSp = 18f, subtitleBottomPadding = .08f,
                subtitleColor = -1, subtitleBackground = 0) }) { Text("恢复默认草稿") }
        }
    }, confirmButton = { TextButton(onClick = { onApply(draft.normalized()); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

@Composable
fun PlaybackOrderDialog(order: PlaybackOrder, onSelect: (PlaybackOrder) -> Unit, onDismiss: () -> Unit) {
    var draft by remember { mutableStateOf(order) }
    PlayerSettingsDialog(onDismissRequest = onDismiss, title = { Text("播放顺序") }, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            PlaybackOrder.entries.forEach { candidate ->
                Row(Modifier.fillMaxWidth().clickable { draft = candidate }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = draft == candidate, onClick = null)
                    Spacer(Modifier.width(8.dp)); Text(candidate.label)
                }
            }
            Text("顺序播放到最后一集后暂停。", style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = { TextButton(onClick = { onSelect(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}
