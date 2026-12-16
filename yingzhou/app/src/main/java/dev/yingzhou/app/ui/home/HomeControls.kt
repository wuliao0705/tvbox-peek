package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.compose.foundation.background
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.Color
import dev.yingzhou.app.ui.SvgIcon

/** Compact category pill with a quiet selected fill; visual size stays independent of M3 defaults. */
@Composable
fun HomeCategoryPill(label: String, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val d = LocalHomeLayout.current.detail
    val style = d.s("tagStyle")
    val plain = d.tint("tagFill",c.surfaceVariant.copy(alpha = .55f))
    val accent = d.tint("activeFill", if(style=="fill") c.onSurface else c.onSurface)
    val fill = if(selected && style=="fill") accent else plain
    val stroke = d.tint("tagStroke", c.outlineVariant.copy(.55f))
    val width = d.n("tagBorderDp").dp
    val edge = if(selected && style=="outline") accent else stroke
    val ink = (if (selected) d.tint("activeInk",if(style=="fill") c.surface else c.onSurface) else d.tint("tagInk",c.onSurfaceVariant)).legibleOn(fill)
    Surface(onClick=onClick, modifier=Modifier.widthIn(min=48.dp,max=240.dp), shape=RoundedCornerShape(d.n("tagRadiusDp").dp),
        color=fill,contentColor=ink,shadowElevation=d.n("tagShadowDp").dp,
        border=if(width>0.dp && style!="underline") androidx.compose.foundation.BorderStroke(width,edge) else null) {
        Box(Modifier.heightIn(min=maxOf(48f,d.n("tagHeightDp")).dp).padding(horizontal=d.n("tagPaddingDp").dp),contentAlignment=Alignment.Center) {
            Text(label, Modifier.padding(vertical=5.dp),fontSize=d.n("tagSp").sp,lineHeight=(d.n("tagSp")*1.35f).sp,
                fontWeight=if(selected) FontWeight.SemiBold else FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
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

/**
 * 首页快捷入口：右靠胶囊聚簇（筛选/历史/收藏/接口/刷新/直播/推送），全部可见、不用猜图标。
 * 用户定：下方功能键多位于右方、不要平铺——不再整宽等分拉开，每键自然宽收进
 * 右侧一枚胶囊，左侧留白；搜索只留顶部圆钮一处，筛选在分类模式下占簇首并带选中态。
 */
@Composable
fun HomeSourceToolbar(source: String, group: String, count: Int,
    filterVisible: Boolean, hasFilters: Boolean,
    onToggleFilter: () -> Unit, onSite: () -> Unit, onInterface: () -> Unit,
    onSearch: () -> Unit, onPush: () -> Unit, onHistory: () -> Unit,
    onFavorites: () -> Unit, onRefresh: () -> Unit, onLive: () -> Unit = {},
    showSource: Boolean = true) {
    val d = LocalHomeLayout.current.detail
    val liveVisible = dev.yingzhou.app.convenience.ZoneVisibilityStore(
        androidx.compose.ui.platform.LocalContext.current)
        .visible(dev.yingzhou.app.convenience.Zones.LIVE)
    Column(Modifier.fillMaxWidth()) {
        if (showSource) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onSite)
                .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                    Text(source, modifier = Modifier.semantics { contentDescription = "当前站源：$source，点击切换并查看完整名称" },
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = d.n("sourceSp").sp, lineHeight = (d.n("sourceSp") * 1.32f).sp),
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("切换站源 · $count 部", style = MaterialTheme.typography.labelSmall.copy(fontSize = d.n("sourceMetaSp").sp, lineHeight = (d.n("sourceMetaSp") * 1.36f).sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                SvgIcon("down", null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // 右靠聚簇：格宽取自然值（≤52dp），键多/屏窄时等比收窄但不低于 44dp 触摸下限。
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val keyCount = 5 + (if (hasFilters) 1 else 0) + (if (liveVisible) 1 else 0)
            val cell = minOf(52.dp, (maxWidth - 8.dp) / keyCount).coerceAtLeast(44.dp)
            Row(Modifier.align(Alignment.CenterEnd)
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .38f))
                .padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                if (hasFilters) dev.yingzhou.app.ui.YzQuickAction(
                    "filter", "筛选", onToggleFilter, Modifier.width(cell), selected = filterVisible,
                    description = if (filterVisible) "收起二级分类" else "展开二级分类", compact = true)
                // 按常用排：历史/收藏/接口/刷新在前，直播/推送低频靠后，不堆键。
                dev.yingzhou.app.ui.YzQuickAction("history", "历史", onHistory, Modifier.width(cell), compact = true)
                dev.yingzhou.app.ui.YzQuickAction("heart", "收藏", onFavorites, Modifier.width(cell), compact = true)
                dev.yingzhou.app.ui.YzQuickAction("interfaces", "接口", onInterface, Modifier.width(cell),
                    description = "切换接口：$group", compact = true)
                dev.yingzhou.app.ui.YzQuickAction("refresh", "刷新", onRefresh, Modifier.width(cell),
                    description = "刷新当前站源", compact = true)
                if (liveVisible) dev.yingzhou.app.ui.YzQuickAction("live", "直播", onLive, Modifier.width(cell),
                    description = "直播专区", compact = true)
                dev.yingzhou.app.ui.YzQuickAction("push", "推送", onPush, Modifier.width(cell),
                    description = "推送播放", compact = true)
            }
        }
    }
}
