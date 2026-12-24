package dev.yingzhou.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * 起播遮罩（点集到出画）与失败态共用：简洁加载——片名/集数/线路 +
 * 转圈 + 一句「正在加载…」，不展示取址/解析/缓冲/出画流程，
 * 不摆阶段步进、已等待秒数与提示小字。取消与一键换线入口常驻。
 * stageOverride 只承载带真实进度的文案（磁力下载进度/自动重试）。
 * problem 非空时切换为失败态：人话诊断 + 重试/一键换线/选集线路。
 */
@Composable
internal fun PlaybackLoadingOverlay(
    title: String,
    episodeName: String,
    lineName: String,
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
    val loadingLabel = PlaybackLoadingRules.loadingLabel(stage, stageOverride)
    BoxWithConstraints(modifier.background(Brush.verticalGradient(listOf(Color(0xFF10151D), Color(0xFF0B0F16))))
        .semantics { contentDescription = problem ?: loadingLabel }) {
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
            Spacer(Modifier.height(if (compact) 10.dp else 20.dp))
            if (problem != null) {
                Text("播放失败", color = Color.White, style = MaterialTheme.typography.titleMedium)
                Text(problem, color = Color.White.copy(alpha = .88f),
                    style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                    maxLines = if (compact) 3 else 6, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp).widthIn(max = 560.dp))
            } else {
                CircularProgressIndicator(color = Color(0xFFA9C7FF),
                    modifier = Modifier.size(if (compact) 28.dp else 36.dp))
                Text(loadingLabel, color = Color.White,
                    style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 12.dp).widthIn(max = 560.dp))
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
