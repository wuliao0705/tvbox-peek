package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.data.VodFilter
import dev.yingzhou.app.ui.appearance.pageAppearanceColor
import dev.yingzhou.app.ui.PosterPlaceholder

val LocalHomeLayout = staticCompositionLocalOf { HomeLayoutSpec() }

/** Local palette only: no background is painted over the user's wallpaper. */
@Composable
fun HomeThemeScope(spec: HomeLayoutSpec, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalHomeLayout provides spec, content = content)
}

@Composable
fun HomeThemeVodCard(vod: Vod, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val spec = LocalHomeLayout.current
    val shape = RoundedCornerShape(spec.radiusDp.dp)
    val colors = MaterialTheme.colorScheme
    val outline = if (spec.borderWidthDp > 0f) Modifier.border(spec.borderWidthDp.dp, colors.outlineVariant.copy(alpha = .34f), shape) else Modifier
    val title = MaterialTheme.typography.bodySmall.let { it.copy(fontSize = it.fontSize * spec.fontScale, lineHeight = it.lineHeight * spec.fontScale, fontWeight = FontWeight.Medium) }
    val remark = vod.vodRemarks.ifBlank { vod.subtitle }
    if (spec.cardStyle == "list") {
        Row(modifier.fillMaxWidth().clip(shape).background(pageAppearanceColor(true, colors.surface))
            .clickable(onClick = onClick).padding(7.dp), verticalAlignment = Alignment.CenterVertically) {
            HomeCardImage(vod, Modifier.width(69.dp).height(96.dp).clip(RoundedCornerShape((spec.radiusDp - 3).coerceAtLeast(5).dp)))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(vod.vodName, style = title, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (remark.isNotBlank()) Text(remark, style = MaterialTheme.typography.labelSmall,
                    color = colors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val description = vod.vodContent.replace(Regex("<[^>]*>"), "").trim()
                val detail = description.ifBlank { listOf(vod.typeName, vod.vodYear, vod.vodArea).filter { it.isNotBlank() }.joinToString(" · ") }
                if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    } else {
        Column(modifier.clip(shape).background(pageAppearanceColor(true, colors.surface)).clickable(onClick = onClick)) {
            Box(Modifier.fillMaxWidth().aspectRatio(if (spec.cardStyle == "landscape") 16f / 9f else 2f / 3f)
                .clip(shape).then(outline)) {
                HomeCardImage(vod, Modifier.fillMaxSize())
                val badges = HomeRules.posterBadges(vod, limit = 2)
                val strip = (badges + listOf(remark).filter { it.isNotBlank() && it !in badges })
                    .joinToString("  ")
                if (strip.isNotBlank()) Box(Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(0f to Color.Transparent, .33f to Color.Black.copy(alpha = .60f), 1f to Color.Black.copy(alpha = .76f)))
                    .padding(start = 6.dp, end = 6.dp, top = 15.dp, bottom = 5.dp)) {
                    Text(strip, color = Color.White, style = MaterialTheme.typography.labelSmall.copy(shadow = androidx.compose.ui.graphics.Shadow.None),
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Text(vod.vodName, Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 5.dp), style = title,
                color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun HomeCardImage(vod: Vod, modifier: Modifier) {
    if (vod.vodPic.isBlank()) PosterPlaceholder(modifier, vod.vodName.take(4))
    else AsyncImage(model = vod.vodPic, contentDescription = vod.vodName, contentScale = ContentScale.Crop, modifier = modifier)
}

/** Legacy style values remain importable; the app renders one coherent chooser. */
@Composable
fun HomeThemeFilters(filters: List<VodFilter>, selected: Map<String, String>,
    onPick: (String, String) -> Unit, onReset: () -> Unit, style: String) {
    VideoFilterPanel(filters, selected, onPick, onReset)
}
