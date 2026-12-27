package dev.yingzhou.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * 视频区内加载指示与失败态（哥哥定：点视频直接进播放界面，
 * 不要中间加载过程）。加载中只在视频区中央一个小转圈+小字胶囊，
 * 背景透明，海报/当前画面与下方标题选集照常可见，不摆片名/集数/
 * 线路黑区、不整页转圈。失败才在视频区内半透明面板给人话诊断+
 * 重试/换线/选集/返回。stageOverride 只承载带真实进度的文案
 * （磁力下载进度/自动重试）。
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
    if (PlaybackLoadingRules.presentation(problem) ==
        PlaybackLoadingPresentation.SMALL_INDICATOR) {
        Box(modifier.semantics { contentDescription = loadingLabel },
            contentAlignment = Alignment.Center) {
            Row(
                Modifier.background(Color.Black.copy(alpha = .45f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(color = Color.White,
                    strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                Text(loadingLabel, color = Color.White,
                    style = MaterialTheme.typography.labelMedium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        }
        return
    }
    BoxWithConstraints(modifier.background(Color.Black.copy(alpha = .72f))
        .semantics { contentDescription = problem ?: loadingLabel }) {
        val compact = maxHeight < 340.dp
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp, vertical = if (compact) 6.dp else 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            Text("播放失败", color = Color.White, style = MaterialTheme.typography.titleMedium)
            Text(problem.orEmpty(), color = Color.White.copy(alpha = .88f),
                style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                maxLines = if (compact) 3 else 6, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp).widthIn(max = 560.dp))
            Spacer(Modifier.height(if (compact) 10.dp else 20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (onRetry != null) Button(onClick = onRetry,
                    shape = RoundedCornerShape(999.dp), modifier = Modifier.heightIn(min = 44.dp)) {
                    Text("重试")
                }
                if (onSwitchLine != null && alternativeLineName != null)
                    FilledTonalButton(onClick = onSwitchLine,
                        shape = RoundedCornerShape(999.dp), modifier = Modifier.heightIn(min = 44.dp)) {
                        Text("换线 · $alternativeLineName", maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                if (onEpisodes != null) OutlinedButton(onClick = onEpisodes,
                    shape = RoundedCornerShape(999.dp), modifier = Modifier.heightIn(min = 44.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) {
                    Text("选集/线路")
                }
                if (onCancel != null) TextButton(onClick = onCancel,
                    modifier = Modifier.heightIn(min = 44.dp),
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = Color.White.copy(alpha = .85f))) {
                    Text("返回")
                }
            }
        }
    }
}
