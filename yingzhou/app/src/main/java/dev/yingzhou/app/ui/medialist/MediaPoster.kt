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
    Box(modifier.aspectRatio(.70f).clip(RoundedCornerShape(4.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        Text(title.take(2), style = MaterialTheme.typography.titleMedium,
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
            Row(Modifier.align(Alignment.TopStart).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                badges.take(2).forEach { badge ->
                    Text(badge, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = .88f),
                            RoundedCornerShape(3.dp)).padding(horizontal = 4.dp, vertical = 1.dp),
                        maxLines = 1)
                }
            }
        }
    }
}

@Composable
internal fun MediaTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun MediaCaption(text: String) {
    if (text.isNotBlank()) Text(text, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
}
