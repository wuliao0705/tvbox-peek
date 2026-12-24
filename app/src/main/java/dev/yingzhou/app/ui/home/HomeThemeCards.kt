package dev.yingzhou.app.ui.home
import androidx.compose.ui.draw.shadow

// 作者：无聊
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.data.VodFilter
import dev.yingzhou.app.ui.PosterPlaceholder
import dev.yingzhou.app.ui.yzPressable

val LocalHomeLayout = staticCompositionLocalOf { HomeLayoutSpec() }

/** Local palette only: no background is painted over the user's wallpaper. */
@Composable
fun HomeThemeScope(spec: HomeLayoutSpec, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalHomeLayout provides spec, content = content)
}

/**
 * 文件夹角标：vod_tag=folder 的卡（主播/播单/合集）右上角小药丸，
 * 与普通片卡区分——点开是列表不是详情。两套卡片共用。
 */
@Composable
internal fun FolderBadge(modifier: Modifier = Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(topStart = 10.dp, topEnd = 3.dp, bottomEnd = 10.dp, bottomStart = 3.dp))
            .background(Color.Black.copy(alpha = .58f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        dev.yingzhou.app.ui.SvgIcon("folder", null, tint = Color.White, size = 12.dp)
        Text("文件夹", color = Color.White,
            style = MaterialTheme.typography.labelSmall.copy(
                shadow = androidx.compose.ui.graphics.Shadow.None),
            fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
fun HomeThemeVodCard(vod: Vod, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val spec = LocalHomeLayout.current
    // 夜航船头形海报：主题半径派生对角。
    val shape = nightSailShape(spec.radiusDp.dp)
    val colors = MaterialTheme.colorScheme
    val outline = if (spec.borderWidthDp > 0f) Modifier.border(spec.borderWidthDp.dp, colors.outlineVariant.copy(alpha = .55f), shape) else Modifier
    val title = MaterialTheme.typography.bodySmall.let { it.copy(fontSize = it.fontSize * spec.fontScale, lineHeight = it.lineHeight * spec.fontScale, fontWeight = FontWeight.Medium) }
    val displayName = vod.vodName.trim().ifBlank { "未知片名" }
    val remark = vod.vodRemarks.trim().ifBlank { vod.subtitle.trim() }
    if (spec.cardStyle == "list") {
        val listShape = NightSailCardShape
        val listOutline = if (spec.borderWidthDp > 0f) {
            Modifier.border(spec.borderWidthDp.dp, colors.outlineVariant.copy(alpha = .55f), listShape)
        } else {
            Modifier
        }
        Row(
            modifier.fillMaxWidth().heightIn(min = 64.dp)
                .semantics { contentDescription = if (vod.isFolder) "打开文件夹：$displayName" else "打开影片：$displayName" }
                // 按压形变替代纯涟漪：手指挡住落点时涟漪等于无反馈（YzPress 口径）。
                .yzPressable(onClick = onClick, pressedScale = .985f)
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HomeCardImage(vod, Modifier.width(64.dp).aspectRatio(2f / 3f)
                .clip(listShape).then(listOutline))
            Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(displayName, style = title, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (remark.isNotBlank()) Text(remark, style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // 优化46：列表卡简介两行真实数据，无简介不编造。
                val synopsis = CardSynopsisRules.synopsis(vod)
                val synopsisLines = CardSynopsisRules.synopsisLines(spec.detail.s("cardSynopsis"))
                if (synopsisLines > 0 && synopsis.isNotBlank()) Text(synopsis,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant, minLines = synopsisLines,
                    maxLines = synopsisLines, overflow = TextOverflow.Ellipsis)
            }
        }
    } else {
        Column(
            modifier.semantics { contentDescription = if (vod.isFolder) "打开文件夹：$displayName" else "打开影片：$displayName" }
                .yzPressable(onClick = onClick, pressedScale = .965f),
        ) {
            Box(Modifier.fillMaxWidth().aspectRatio(when (spec.cardStyle) { "landscape" -> 16f / 9f; "square" -> 1f; else -> 2f / 3f })
                .shadow(6.dp, shape).clip(shape).then(outline)) {
                HomeCardImage(vod, Modifier.fillMaxSize())
                if (vod.isFolder) FolderBadge(Modifier.align(Alignment.TopEnd).padding(6.dp))
                val badges = HomeRules.posterBadges(vod, limit = 2)
                val strip = (badges + listOf(remark).filter { it.isNotBlank() && it !in badges })
                    .distinct().joinToString("  ")
                // 角标/集数只做左下紧凑药丸：双列横卡封面高约89dp，旧整宽渐变条约35dp 遮近四成封面。
                if (strip.isNotBlank()) Text(strip, color = Color.White,
                    style = MaterialTheme.typography.labelSmall.copy(shadow = androidx.compose.ui.graphics.Shadow.None),
                    fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).fillMaxWidth(.78f)
                        .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 3.dp, bottomEnd = 10.dp, bottomStart = 3.dp)).background(Color.Black.copy(alpha = .58f))
                        .padding(horizontal = 6.dp, vertical = 2.dp))
            }
            Text(displayName, Modifier.fillMaxWidth().padding(top = 8.dp), style = title,
                color = colors.onSurface, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            // 优化46：标题下方元信息一行+简介两行（真实数据，无简介隐藏不编造）。
            val meta = listOf(vod.typeName, vod.vodYear, vod.vodArea)
                .map { it.trim() }.filter { it.isNotBlank() }.distinct().joinToString(" · ")
            if (meta.isNotBlank()) Text(meta, Modifier.fillMaxWidth().padding(top = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val synopsis = CardSynopsisRules.synopsis(vod)
            val synopsisLines = CardSynopsisRules.synopsisLines(spec.detail.s("cardSynopsis"))
            if (synopsisLines > 0 && synopsis.isNotBlank()) Text(synopsis,
                Modifier.fillMaxWidth().padding(top = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant, minLines = synopsisLines,
                maxLines = synopsisLines, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * 海报图（性能审计 P1-3/P0-3 补齐）：走 CoverUrl 统一解析
 * （协议相对/@headers/Referer），按卡形定尺寸解码（网格 360×540
 * 与预取同键、列表缩略图 180×270），列表/网格内关 crossfade；
 * 真图成功后卸占位层，不再每张海报永久多一层绘制；失败自动
 * 去 Referer 重试一次（与 MediaPoster 同口径）。
 */
@Composable
private fun HomeCardImage(vod: Vod, modifier: Modifier) {
    val spec = LocalHomeLayout.current
    val poster = vod.vodPic.trim()
    val context = androidx.compose.ui.platform.LocalContext.current
    var ready by remember(poster) { mutableStateOf(false) }
    var attempt by remember(poster) { mutableIntStateOf(0) }
    val (widthPx, heightPx) = when (spec.cardStyle) {
        "list" -> 180 to 270
        "landscape" -> 540 to 304
        else -> 360 to 540
    }
    Box(modifier) {
        if (!ready) PosterPlaceholder(Modifier.fillMaxSize(),
            vod.vodName.trim().take(4).ifBlank { "影片" })
        if (poster.isNotBlank()) AsyncImage(
            model = remember(context, poster, vod.vodPicHeaders, attempt, widthPx, heightPx) {
                dev.yingzhou.app.ui.imaging.CoverUrl.request(
                    context, poster, vod.vodPicHeaders, attempt = attempt,
                    onError = { if (attempt == 0) attempt = 1 },
                ).newBuilder().size(widthPx, heightPx).crossfade(false).build()
            },
            contentDescription = vod.vodName.trim().ifBlank { "影片海报" },
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
            onSuccess = { ready = true },
        )
    }
}

/**
 * 二级筛选入口：布局由主题裁决（detail.filterLayout 优先，旧顶层
 * filterStyle 兼容映射 compact/expanded/chips → rows/wrap/grid），
 * 此前 style 参数被忽略、主题选了筛选样式等于没选，现真接面板。
 */
@Composable
fun HomeThemeFilters(filters: List<VodFilter>, selected: Map<String, String>,
    onPick: (String, String) -> Unit, onReset: () -> Unit, style: String) {
    val spec = LocalHomeLayout.current
    val layout = CategoryDisplayRules.filterLayout(
        if (spec.filterStyle == style) spec else spec.copy(filterStyle = style))
    VideoFilterPanel(filters, selected, onPick, onReset, layout = layout)
}
