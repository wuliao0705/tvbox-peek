package dev.yingzhou.app.ui.medialist

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

@Composable
internal fun MediaPoster(pic: String, title: String, modifier: Modifier,
    badges: List<String> = emptyList()) {
    BoxWithConstraints(modifier.aspectRatio(2f / 3f).clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.xs))
        .background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        Text(title.take(2), style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        if (pic.isNotBlank()) {
            val context = LocalContext.current
            var attempt by remember(pic) { mutableIntStateOf(0) }
            AsyncImage(model = remember(context, pic, attempt) {
                    dev.yingzhou.app.ui.imaging.CoverUrl.request(context, pic, attempt = attempt,
                        onError = { if (attempt == 0) attempt = 1 })
                },
                contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        if (badges.isNotEmpty()) {
            // 窄缩略图(60dp 列表)只放一枚且限宽，避免双角标溢出被裁、盖满封面顶部。
            // maxWidth 是 BoxWithConstraintsScope 的，进 Row 后隐式接收者冲突，先捕获。
            val posterMaxWidth = maxWidth
            Row(Modifier.align(Alignment.TopStart).padding(6.dp).fillMaxWidth(.92f),
                horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                badges.take(if (posterMaxWidth < 90.dp) 1 else 2).forEach { badge ->
                    Text(badge, style = MaterialTheme.typography.labelSmall,
                        color = androidx.compose.ui.graphics.Color.White,
                        modifier = Modifier.weight(1f, fill = false)
                            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = .55f),
                                RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.badge)).padding(horizontal = 5.dp, vertical = 2.dp),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
internal fun MediaTitle(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun MediaCaption(text: String) {
    if (text.isNotBlank()) Text(text, Modifier.padding(top = 3.dp), style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
}
