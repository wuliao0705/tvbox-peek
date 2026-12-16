package dev.yingzhou.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    modifier: Modifier = Modifier,
) {
    var elapsed by remember(title, episodeName, lineName, problem == null) { mutableLongStateOf(0L) }
    LaunchedEffect(title, episodeName, lineName, problem == null) {
        elapsed = 0L
        while (isActive && problem == null) { delay(1_000); elapsed++ }
    }
    BoxWithConstraints(modifier.background(Color.Black)
        .semantics { contentDescription = problem ?: stageOverride ?: stage?.label ?: "正在加载" }) {
        if (posterUrl.isNotBlank()) AsyncImage(posterUrl, contentDescription = null,
            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color.Black.copy(alpha = .55f),
            .45f to Color.Black.copy(alpha = .78f),
            1f to Color.Black.copy(alpha = .92f),
        )))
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
            Spacer(Modifier.height(if (compact) 8.dp else 18.dp))
            if (problem != null) {
                Text("播放失败", color = Color.White, style = MaterialTheme.typography.titleMedium)
                Text(problem, color = Color.White.copy(alpha = .88f),
                    style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                    maxLines = if (compact) 3 else 6, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp).widthIn(max = 560.dp))
            } else {
                CircularProgressIndicator(Modifier.size(if (compact) 24.dp else 34.dp),
                    color = Color.White, strokeWidth = 3.dp)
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
