package dev.yingzhou.app.ui.player

import dev.yingzhou.app.ui.yzOutlinedTextFieldColors

import dev.yingzhou.app.ui.YzShape

import dev.yingzhou.app.ui.YzChip

import dev.yingzhou.app.ui.YzSlider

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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.player.advanced.PlaybackAdvancedOptions
import dev.yingzhou.app.player.advanced.PlaybackBehaviorRules
import dev.yingzhou.app.player.advanced.PlaybackOrder
import dev.yingzhou.app.player.advanced.SkipSegments
import dev.yingzhou.app.player.advanced.SleepTimerMode
import dev.yingzhou.app.player.advanced.SubtitleSizeTiers
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Deadline and the service timer must both use SystemClock.elapsedRealtime().
 * Draft edits and dismissal never cancel a running timer. Only the explicit button does.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdvancedTimerDialog(currentDeadline: Long, currentMode: SleepTimerMode,
    onSetMinutes: (Int) -> Unit, onSetEndOfEpisode: () -> Unit,
    onCancelTimer: () -> Unit, onDismiss: () -> Unit,
    // 服务保存的所选分钟：已设定时时输入框/快捷档显原档，不恒显 30。
    currentMinutes: Int = 0) {
    var text by remember { mutableStateOf(
        if (currentMode == SleepTimerMode.MINUTES && currentMinutes in 1..720)
            currentMinutes.toString() else "30") }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(currentDeadline) {
        while (true) { now = SystemClock.elapsedRealtime(); delay(1000L) }
    }
    val minutes = text.toIntOrNull()?.takeIf { it in 1..720 }
    PlayerSettingsDialog(onDismissRequest = onDismiss, title = { Text("定时关闭") }, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(when {
                currentMode == SleepTimerMode.END_OF_EPISODE ->
                    "已设置：播完本集后暂停，不自动播放下一集"
                currentDeadline <= 0L -> "当前未设置定时关闭"
                PlaybackBehaviorRules.timerRemainingMs(currentDeadline, now) > 0L ->
                    "已设置 $currentMinutes 分钟 · 剩余 ${PlaybackBehaviorRules.timerRemainingLabel(currentDeadline, now)}，到期直接暂停"
                else -> "计时已到期"
            })
            // 播完本集（学 MyDouyin）：点即按当前集设置并关闭对话框，
            // 与分钟定时互斥；手动切到别的集自动取消。
            // 优化53：已按本集设置时实心主色+✓，未设置 tonal 次级，
            // 与全内页选中语言一致；行高 ≥52 拇指可达。
            if (currentMode == SleepTimerMode.END_OF_EPISODE) {
                Button(onClick = { onSetEndOfEpisode(); onDismiss() },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    shape = YzShape.prowButton) {
                    Text("✓ 已按本集设置 · 播完本集后暂停")
                }
            } else {
                FilledTonalButton(onClick = { onSetEndOfEpisode(); onDismiss() },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    shape = YzShape.prowButton) {
                    Text("播完本集后暂停")
                }
            }
            Text("播完当前集后直接暂停，不自动播放下一集；手动切到别的集会自动取消。" +
                "分钟定时到期同样直接暂停。",
                style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(15, 30, 60, 90).forEach { value ->
                    YzChip("$value 分钟", selected = minutes == value, onClick = { text = value.toString() })
                }
            }
            OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth(),
                singleLine = true, label = { Text("自定义分钟（1～720）") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), isError = minutes == null,
                supportingText = { if (minutes == null) Text("请输入 1～720 的整数") }, colors = yzOutlinedTextFieldColors(), shape = YzShape.prowControl)
            if (currentDeadline > 0L || currentMode != SleepTimerMode.OFF)
                TextButton(onClick = { onCancelTimer(); onDismiss() }) { Text("关闭当前计时") }
        }
    }, confirmButton = { TextButton(enabled = minutes != null, onClick = { minutes?.let { onSetMinutes(it); onDismiss() } }) { Text("开始计时") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("返回") } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SkipSegmentsDialog(current: SkipSegments, onApply: (SkipSegments) -> Unit, onDismiss: () -> Unit) {
    val initial = remember { current.normalized() }
    var intro by remember { mutableStateOf(initial.introSeconds.toString()) }
    var outro by remember { mutableStateOf(initial.outroSeconds.toString()) }
    val introValue = intro.toIntOrNull()?.takeIf { it in 0..3600 }
    val outroValue = outro.toIntOrNull()?.takeIf { it in 0..3600 }
    PlayerSettingsDialog(onDismissRequest = onDismiss, title = { Text("跳过片头片尾") }, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("对当前来源的这部影片生效并按剧记忆；0 表示不跳过。应用后立即生效：当前位置在片头内会当场跳过，已进片尾区会当场进下一集/暂停。")
            Text("片头快捷", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0, 30, 60, 90).forEach { value ->
                    YzChip(if (value == 0) "不跳" else "$value 秒",
                        selected = introValue == value,
                        onClick = { intro = value.toString() })
                }
            }
            Text("片尾快捷", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0, 30, 60, 90).forEach { value ->
                    YzChip(if (value == 0) "不跳" else "$value 秒",
                        selected = outroValue == value,
                        onClick = { outro = value.toString() })
                }
            }
            OutlinedTextField(intro, { intro = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("片头秒数（0～3600）") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                isError = introValue == null, supportingText = { if (introValue == null) Text("请输入 0～3600 的整数") }, colors = yzOutlinedTextFieldColors(), shape = YzShape.prowControl)
            OutlinedTextField(outro, { outro = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("片尾秒数（0～3600）") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                isError = outroValue == null, supportingText = { if (outroValue == null) Text("请输入 0～3600 的整数") }, colors = yzOutlinedTextFieldColors(), shape = YzShape.prowControl)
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
            Text("字号档位：${SubtitleSizeTiers.label(draft.subtitleSizeSp)}" +
                "（${SubtitleSizeTiers.spText(draft.subtitleSizeSp)} sp，默认 100%）")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SubtitleSizeTiers.percents.forEach { percent ->
                    YzChip("$percent%", selected = SubtitleSizeTiers.percentFor(draft.subtitleSizeSp) == percent, onClick = { draft = draft.copy(subtitleSizeSp = SubtitleSizeTiers.spFor(percent)) })
                }
            }
            // 滑杆细调保留（0.5sp 步进，75%/125% 半档值不被取整吃掉）。
            YzSlider(value = draft.subtitleSizeSp,
                onValueChange = { draft = draft.copy(subtitleSizeSp = (it * 2f).roundToInt() / 2f) },
                valueRange = 10f..48f, steps = 75)
            Text("字幕位置（距底部 ${(draft.subtitleBottomPadding * 100f).roundToInt()}%）")
            // 学 OneFilm 字幕位置预设：底部 / 抬高 / 居中一键到位，滑杆微调保留。
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("底部" to .08f, "抬高" to .20f, "居中" to .45f).forEach { (name, padding) ->
                    YzChip(name, selected = kotlin.math.abs(draft.subtitleBottomPadding - padding) < .005f, onClick = { draft = draft.copy(subtitleBottomPadding = padding) })
                }
            }
            YzSlider(value = draft.subtitleBottomPadding, onValueChange = { draft = draft.copy(subtitleBottomPadding = it) },
                valueRange = 0f..0.5f)
            Text("文字颜色", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("白色" to -1, "黄色" to 0xFFFFEB3B.toInt(), "绿色" to 0xFF80E27E.toInt(),
                    "青色" to 0xFF80DEEA.toInt(), "粉色" to 0xFFF48FB1.toInt()).forEach { (name, color) ->
                    YzChip(name, selected = draft.subtitleColor == color, onClick = { draft = draft.copy(subtitleColor = color) })
                }
            }
            Text("背景样式", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("透明" to 0, "半透明黑底" to 0x99000000.toInt(), "黑底" to 0xFF000000.toInt()).forEach { (name, color) ->
                    YzChip(name, selected = draft.subtitleBackground == color, onClick = { draft = draft.copy(subtitleBackground = color) })
                }
            }
            Text("应用后使用描边文字，并覆盖字幕内置的字号与颜色。位置对未指定位置的字幕生效。", style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { draft = draft.copy(
                subtitleSizeSp = SubtitleSizeTiers.spFor(SubtitleSizeTiers.DEFAULT_PERCENT),
                subtitleBottomPadding = .08f, subtitleColor = -1, subtitleBackground = 0) }) {
                Text("恢复默认")
            }
        }
    }, confirmButton = { TextButton(onClick = { onApply(draft.normalized()); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

@Composable
fun PlaybackOrderDialog(order: PlaybackOrder, onSelect: (PlaybackOrder) -> Unit, onDismiss: () -> Unit) {
    var draft by remember { mutableStateOf(order) }
    PlayerSettingsDialog(onDismissRequest = onDismiss, title = { Text("播放顺序") }, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PlaybackOrder.entries.forEach { candidate ->
                PlayerSelectionRow(candidate.label,
                    selected = draft == candidate) { draft = candidate }
            }
            Text("顺序播放到最后一集后暂停。", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }, confirmButton = { TextButton(onClick = { onSelect(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

/** 视频书签（MisaTV「找回一个镜头」）：添加当前镜头、点条目跳回、删除。 */
@Composable
fun VideoBookmarksDialog(
    bookmarks: List<dev.yingzhou.app.player.advanced.VideoBookmark>,
    currentLabel: String,
    onAdd: () -> Unit,
    onJump: (dev.yingzhou.app.player.advanced.VideoBookmark) -> Unit,
    onRemove: (dev.yingzhou.app.player.advanced.VideoBookmark) -> Unit,
    onDismiss: () -> Unit,
) {
    PlayerSettingsDialog(onDismissRequest = onDismiss, title = { Text("视频书签") }, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("记住这一集的这个镜头，下次点书签直接跳回。", style = MaterialTheme.typography.bodySmall)
            if (bookmarks.isEmpty()) Text("还没有书签，看到想留住的镜头点下方添加。")
            bookmarks.forEach { bookmark ->
                Row(Modifier.fillMaxWidth()
                    .clip(YzShape.prowControl)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .clickable { onJump(bookmark) }
                    .heightIn(min = PlayerFunctionLayoutRules
                        .SELECTION_ROW_MIN_HEIGHT.dp)
                    .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(bookmark.episodeName.ifBlank { "第 ${bookmark.episodeIndex + 1} 集" })
                        Text(dev.yingzhou.app.player.advanced.VideoBookmarks.timeLabel(bookmark.positionMs),
                            style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = { onRemove(bookmark) },
                        modifier = Modifier.heightIn(min = 48.dp)) { Text("删除") }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onAdd) { Text("添加当前镜头 $currentLabel") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("返回") } })
}
