package dev.yingzhou.app.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * 加载前界面（点集到出画）与失败态共用遮罩：
 * 海报背景 + 片名/集数/线路 + 阶段文案（取址/解析/缓冲）+ 已等待秒数，
 * 取消与一键换线入口常驻，不白屏不黑屏干等。
 * problem 非空时切换为失败态：人话诊断 + 重试/一键换线/选集线路。
 */
@Composable
internal fun PlaybackLoadingOverlay(
    title: String,
    episodeName: String,
    lineName: String,
    posterUrl: String,
    stage: PlaybackLoadStage?,
    stageOverride: String? = null,
    problem: String? = null,
    alternativeLineName: String? = null,
    onCancel: (() -> Unit)? = null,
    onSwitchLine: (() -> Unit)? = null,
    onRetry: (() -> Unit)? = null,
    onEpisodes: (() -> Unit)? = null,
    episodeInfo: EpisodeCardInfo? = null,
    modifier: Modifier = Modifier,
) {
    var elapsed by remember(title, episodeName, lineName, problem == null) { mutableLongStateOf(0L) }
    LaunchedEffect(title, episodeName, lineName, problem == null) {
        elapsed = 0L
        while (isActive && problem == null) { delay(1_000); elapsed++ }
    }
    // 内嵌进度：不再全屏海报转圈，只在视频区内半透明压暗 + 紧凑进度。
    BoxWithConstraints(modifier.background(Brush.verticalGradient(listOf(Color(0xFF10151D), Color(0xFF0B0F16))))
        .semantics { contentDescription = problem ?: stageOverride ?: stage?.label ?: "正在加载" }) {
        // 竖屏 16:9 视频区高度小：紧凑排版防按钮被裁出画面。
        val compact = maxHeight < 340.dp
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp, vertical = if (compact) 6.dp else 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            if (title.isNotBlank()) Text(title, color = Color.White,
                style = if (compact) MaterialTheme.typography.titleMedium
                    else MaterialTheme.typography.titleLarge, maxLines = if (compact) 1 else 2,
                overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            val sub = listOf(episodeName, lineName).filter { it.isNotBlank() }.joinToString(" · ")
            if (sub.isNotBlank()) Text(sub, color = Color.White.copy(alpha = .78f),
                style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            // 每集信息：剧照小图 + E编号/集名/介绍/时长（缺失自动收起，不空白）
            if (!compact) episodeInfo?.let { info ->
                Row(Modifier.padding(top = if (compact) 6.dp else 14.dp).widthIn(max = 560.dp)
                    .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 8.dp, bottomEnd = 22.dp, bottomStart = 8.dp))
                    .background(Color.White.copy(alpha = .07f))
                    .border(1.dp, Color.White.copy(alpha = .14f),
                        RoundedCornerShape(topStart = 22.dp, topEnd = 8.dp, bottomEnd = 22.dp, bottomStart = 8.dp))
                    .padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (info.stillUrl.isNotBlank()) AsyncImage(info.stillUrl, "本集剧照",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(width = if (compact) 72.dp else 104.dp, height = if (compact) 42.dp else 60.dp)
                            .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 5.dp, bottomEnd = 14.dp, bottomStart = 5.dp)))
                    Column(Modifier.padding(start = 12.dp).weight(1f)) {
                        Text(listOf(info.label, info.title).filter { it.isNotBlank() }.joinToString(" · "),
                            color = Color.White, style = MaterialTheme.typography.titleSmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val meta = listOf(info.runtimeLabel, info.airDateLabel).filter { it.isNotBlank() }.joinToString(" · ")
                        if (meta.isNotBlank()) Text(meta, color = Color(0xFFA9C7FF),
                            style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 2.dp))
                        if (!compact && info.overview.isNotBlank()) Text(info.overview,
                            color = Color.White.copy(alpha = .72f), style = MaterialTheme.typography.bodySmall,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
                    }
                    if (lineName.isNotBlank()) Surface(shape = RoundedCornerShape(999.dp),
                        color = Color(0xFFA9C7FF).copy(alpha = .16f)) {
                        Text(lineName, color = Color(0xFFA9C7FF), style = MaterialTheme.typography.labelSmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp))
                    }
                }
            }
            Spacer(Modifier.height(if (compact) 8.dp else 18.dp))
            if (problem != null) {
                Text("播放失败", color = Color.White, style = MaterialTheme.typography.titleMedium)
                Text(problem, color = Color.White.copy(alpha = .88f),
                    style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                    maxLines = if (compact) 3 else 6, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp).widthIn(max = 560.dp))
            } else {
                val (step, fraction) = EpisodeInfoRules.stageStep(stage)
                val animated by animateFloatAsState(fraction,
                    dev.yingzhou.app.ui.YzMotion.inPlace(dev.yingzhou.app.ui.YzMotion.long4),
                    label = "loadProgress")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    EpisodeInfoRules.stageLabels.forEachIndexed { i, label ->
                        Surface(shape = RoundedCornerShape(999.dp),
                            color = if (i <= step) Color(0xFFA9C7FF) else Color.White.copy(alpha = .14f)) {
                            Text(label, color = if (i <= step) Color(0xFF10151D) else Color.White.copy(alpha = .6f),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                        }
                        if (i < EpisodeInfoRules.stageLabels.lastIndex)
                            Box(Modifier.size(width = 14.dp, height = 2.dp)
                                .background(if (i < step) Color(0xFFA9C7FF) else Color.White.copy(alpha = .2f)))
                    }
                }
                LinearProgressIndicator(progress = { animated },
                    modifier = Modifier.padding(top = 14.dp).widthIn(max = 320.dp).fillMaxWidth(.75f),
                    color = Color(0xFFA9C7FF), trackColor = Color.White.copy(alpha = .18f))
                Text(stageOverride ?: stage?.label ?: "正在加载…", color = Color.White,
                    style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 14.dp))
                val hint = stage?.hint.orEmpty()
                if (!compact && hint.isNotBlank() && stageOverride == null) Text(hint,
                    color = Color.White.copy(alpha = .66f), style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
                if (!compact && elapsed >= 3) Text("已等待 $elapsed 秒",
                    color = Color.White.copy(alpha = .66f), style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 6.dp))
                if (!compact) PlaybackLoadingRules.slowHint(elapsed, alternativeLineName != null)?.let {
                    Text(it, color = Color(0xFFFFD54F), style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
                }
            }
            Spacer(Modifier.height(if (compact) 10.dp else 20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (problem != null && onRetry != null) Button(onClick = onRetry,
                    shape = RoundedCornerShape(999.dp), modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("重试")
                }
                if (onSwitchLine != null && alternativeLineName != null) {
                    if (problem != null) FilledTonalButton(onClick = onSwitchLine,
                        shape = RoundedCornerShape(999.dp), modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("换线 · $alternativeLineName", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else OutlinedButton(onClick = onSwitchLine,
                        shape = RoundedCornerShape(999.dp), modifier = Modifier.heightIn(min = 48.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) {
                        Text("换线 · $alternativeLineName", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (problem != null && onEpisodes != null) OutlinedButton(onClick = onEpisodes,
                    shape = RoundedCornerShape(999.dp), modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) {
                    Text("选集/线路")
                }
                if (onCancel != null) TextButton(onClick = onCancel,
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = Color.White.copy(alpha = .85f))) {
                    Text(if (problem != null) "返回" else "取消")
                }
            }
        }
    }
}
