package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.compose.foundation.background
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.data.VodFilter
import dev.yingzhou.app.ui.appearance.pageAppearanceColor
import dev.yingzhou.app.ui.SvgIcon

/** Compact category pill with a quiet selected fill; visual size stays independent of M3 defaults. */
@Composable
fun HomeCategoryPill(label: String, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val d = LocalHomeLayout.current.detail
    val style = d.s("tagStyle")
    val plain = d.tint("tagFill",pageAppearanceColor(true,c.surface))
    val accent = d.tint("activeFill", if(style=="fill") c.primaryContainer else c.primary)
    val fill = if(selected && style=="fill") accent else plain
    val stroke = d.tint("tagStroke", c.outlineVariant.copy(.55f))
    val width = d.n("tagBorderDp").dp
    val edge = if(selected && style=="outline") accent else stroke
    val ink = (if (selected) d.tint("activeInk",if(style=="fill") c.onPrimaryContainer else c.primary) else d.tint("tagInk",c.onSurface)).legibleOn(fill)
    Surface(onClick=onClick, modifier=Modifier.widthIn(min=48.dp,max=240.dp), shape=RoundedCornerShape(d.n("tagRadiusDp").dp),
        color=fill,contentColor=ink,shadowElevation=d.n("tagShadowDp").dp,
        border=if(width>0.dp && style!="underline") androidx.compose.foundation.BorderStroke(width,edge) else null) {
        Box(Modifier.heightIn(min=maxOf(48f,d.n("tagHeightDp")).dp).padding(horizontal=d.n("tagPaddingDp").dp),contentAlignment=Alignment.Center) {
            Text(label, Modifier.padding(vertical=5.dp),fontSize=d.n("tagSp").sp,lineHeight=(d.n("tagSp")*1.35f).sp,
                fontWeight=if(selected) FontWeight.Bold else FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
            if (style=="underline" && selected) Spacer(Modifier.align(Alignment.BottomCenter).width(22.dp).height(width+1.dp).background(accent))
        }
    }
}

/** Compatibility entry for older homepage callers. */
@Composable
fun InlineFilterPanel(filters: List<VodFilter>, selected: Map<String, String>,
    onPick: (String, String) -> Unit, onReset: () -> Unit) {
    VideoFilterPanel(filters, selected, onPick, onReset)
}

/** The source name never scrolls; only the independent tool strip can move sideways. */
@Composable
fun HomeSourceToolbar(source: String, group: String, count: Int,
    filterVisible: Boolean, hasFilters: Boolean,
    onToggleFilter: () -> Unit, onSite: () -> Unit, onInterface: () -> Unit,
    onSearch: () -> Unit, onPush: () -> Unit, onHistory: () -> Unit,
    onFavorites: () -> Unit, onRefresh: () -> Unit, onLive: () -> Unit = {},
    showSource: Boolean = true) {
    val d = LocalHomeLayout.current.detail
    Surface(Modifier.fillMaxWidth(), color = pageAppearanceColor(true, MaterialTheme.colorScheme.surface),
        contentColor = MaterialTheme.colorScheme.onSurface, shape = RoundedCornerShape(8.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (showSource) {
                Box(Modifier.width(2.dp).height(28.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.primary))
                Column(Modifier.weight(.43f).heightIn(min = 48.dp).clickable(onClick = onSite).padding(start = 8.dp),
                    verticalArrangement = Arrangement.Center) {
                    Text(source, modifier = Modifier.semantics { contentDescription = "当前站源：$source，点击切换并查看完整名称" }, style = MaterialTheme.typography.titleSmall.copy(fontSize=d.n("sourceSp").sp,lineHeight=(d.n("sourceSp")*1.32f).sp), fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("切换站源 · $count 部", style = MaterialTheme.typography.labelSmall.copy(fontSize=d.n("sourceMetaSp").sp,lineHeight=(d.n("sourceMetaSp")*1.36f).sp),
                        color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(8.dp))
            } else {
                Text("工具", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 8.dp))
                Spacer(Modifier.weight(1f))
            }
            LazyRow(if (showSource) Modifier.weight(.57f) else Modifier,
                horizontalArrangement = Arrangement.spacedBy(1.dp),
                contentPadding = PaddingValues(end = 8.dp)) {
                if (hasFilters) item { ToolPill("filter", if (filterVisible) "收起二级分类" else "展开二级分类", onToggleFilter, filterVisible) }
                item { ToolPill("interfaces", "切换接口：$group", onInterface) }
                item { ToolPill("search", "搜索", onSearch) }
                item { ToolPill("push", "推送播放", onPush) }
                item { ToolPill("history", "历史", onHistory) }
                item { ToolPill("heart", "收藏", onFavorites) }
                if (dev.yingzhou.app.convenience.ZoneVisibilityStore(
                        androidx.compose.ui.platform.LocalContext.current)
                        .visible(dev.yingzhou.app.convenience.Zones.LIVE))
                    item { ToolPill("play-circle", "直播专区", onLive) }
                item { ToolPill("refresh", "刷新当前站源", onRefresh) }
            }
        }
    }
}

@Composable
private fun ToolPill(icon: String, description: String, onClick: () -> Unit, selected: Boolean = false) {
    // Quiet visual glyphs retain full 48dp touch targets.
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 48.dp) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick),
            contentAlignment = Alignment.Center) {
            val c = MaterialTheme.colorScheme
            if (selected) Box(Modifier.size(34.dp).background(c.primaryContainer, RoundedCornerShape(10.dp)))
            SvgIcon(icon, description, Modifier.size(19.dp), tint = if (selected) c.onPrimaryContainer else c.onSurface)
        }
    }
}
