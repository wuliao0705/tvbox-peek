package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.ui.SvgIcon

/** Compact category pill with a quiet selected fill; visual size stays independent of M3 defaults. */
@Composable
fun HomeCategoryPill(label: String, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val d = LocalHomeLayout.current.detail
    val style = d.s("tagStyle")
    val plain = d.tint("tagFill",c.surfaceVariant.copy(alpha = .55f))
    val accent = d.tint("activeFill", c.onSurface)
    val fill = if(selected && style=="fill") accent else plain
    val stroke = d.tint("tagStroke", c.outlineVariant.copy(alpha = .55f))
    val configuredWidth = d.n("tagBorderDp").dp
    val width = if (selected && style == "outline") {
        maxOf(1.dp, configuredWidth)
    } else {
        configuredWidth
    }
    val edge = if(selected && style=="outline") accent else stroke
    val displayLabel = label.trim().ifBlank { "未命名分类" }
    val configuredInk = if (selected) {
        d.tint("activeInk", if (style == "fill") c.surface else c.onSurface)
    } else {
        d.tint("tagInk", c.onSurfaceVariant)
    }
    val background = fill.compositeOver(c.surface)
    val ink = remember(configuredInk, background) {
        configuredInk.legibleOn(background)
    }
    // 夜航：分类胶囊船头形（主题半径派生对角一大一小）。
    val shape = remember(d) { nightSailShape(d.n("tagRadiusDp").dp) }
    Surface(onClick=onClick, modifier=Modifier.widthIn(min=48.dp,max=240.dp)
        .semantics {
            this.selected = selected
            contentDescription = displayLabel
        }, shape=shape,
        color=fill,contentColor=ink,shadowElevation=d.n("tagShadowDp").dp,
        border=if(width>0.dp && style!="underline") androidx.compose.foundation.BorderStroke(width,edge) else null) {
        Box(Modifier.heightIn(min=maxOf(48f,d.n("tagHeightDp")).dp).padding(horizontal=d.n("tagPaddingDp").dp),contentAlignment=Alignment.Center) {
            // 选中实心/描边之外带 ✓（主题 underline 档也一眼可辨）。
            Text(dev.yingzhou.app.ui.medialist.InnerPageRules.selectedLabel(displayLabel, selected),
                Modifier.padding(vertical=5.dp),fontSize=d.n("tagSp").sp,lineHeight=(d.n("tagSp")*1.35f).sp,
                fontWeight=if(selected) FontWeight.SemiBold else FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
            if (style=="underline" && selected) {
                Spacer(
                    Modifier.align(Alignment.BottomCenter)
                        .width(22.dp)
                        .height(maxOf(2.dp, width + 1.dp))
                        .background(accent, RoundedCornerShape(2.dp)),
                )
            }
        }
    }
}

/**
 * 首页船舱菜单（大升级 32）：旧七键快捷行（筛选/搜索/推送/接口/刷新/
 * 收藏/历史）整行占首屏，是「工具占首屏、片目被推后」的元凶之一。
 * 新骨架里搜索恒在分类轨右端、站源压大图下沿，其余低频动作收进
 * 分类轨右端的船舱菜单一处，深滑后仍可达（分类轨吸顶）。
 * 菜单项与旧快捷行一一对应，功能一个不丢；筛选只在分类模式有
 * 筛选维度时出现，文案随展开状态切换。预览模式按钮可见但禁用，
 * 保证布局预览与真首页同构。
 */
@Composable
fun HomeCabinButton(
    source: String,
    group: String,
    filterVisible: Boolean,
    hasFilters: Boolean,
    onToggleFilter: () -> Unit,
    onSite: () -> Unit,
    onInterface: () -> Unit,
    onPush: () -> Unit,
    onHistory: () -> Unit,
    onFavorites: () -> Unit,
    onRefresh: () -> Unit,
    // 优化38 插件中心特色区块显眼入口：船舱菜单首位，不藏设置深处。
    onPluginCenter: () -> Unit = {},
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    val sourceName = dev.yingzhou.app.data.FriendlySourceName.label(source, "未命名站源")
    val groupName = dev.yingzhou.app.data.FriendlySourceName.label(group, "当前接口")
    Box(modifier) {
        Box(
            Modifier.size(48.dp).clip(CircleShape)
                .background(c.surfaceContainerHigh.copy(alpha = .92f))
                .border(1.dp, c.outlineVariant.copy(alpha = .45f), CircleShape)
                .clickable(role = Role.Button, enabled = enabled) { expanded = true }
                .semantics { contentDescription = "船舱菜单：插件中心、站源、接口、推送、刷新、收藏、历史" },
            contentAlignment = Alignment.Center,
        ) {
            SvgIcon("more", null, tint = c.onSurface, size = 20.dp)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = c.surfaceContainerHigh,
        ) {
            // 优化38 特色区块恒居菜单首位（筛选展开态也不后移）。
            DropdownMenuItem(
                text = { Text(dev.yingzhou.app.plugin.PluginCenterRules.ENTRY_LABEL) },
                leadingIcon = { SvgIcon(
                    dev.yingzhou.app.plugin.PluginCenterRules.ENTRY_ICON, null, size = 20.dp) },
                modifier = Modifier.heightIn(min = 48.dp),
                onClick = { expanded = false; onPluginCenter() },
            )
            if (hasFilters) {
                DropdownMenuItem(
                    text = { Text(if (filterVisible) "收起筛选" else "展开筛选") },
                    leadingIcon = { SvgIcon("filter", null, size = 20.dp) },
                    modifier = Modifier.heightIn(min = 48.dp),
                onClick = { expanded = false; onToggleFilter() },
                )
            }
            DropdownMenuItem(
                text = {
                    Text("切换站源 · $sourceName", maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                leadingIcon = { SvgIcon("source", null, size = 20.dp) },
                modifier = Modifier.heightIn(min = 48.dp),
                onClick = { expanded = false; onSite() },
            )
            DropdownMenuItem(
                text = {
                    Text("切换接口 · $groupName", maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                leadingIcon = { SvgIcon("interfaces", null, size = 20.dp) },
                modifier = Modifier.heightIn(min = 48.dp),
                onClick = { expanded = false; onInterface() },
            )
            DropdownMenuItem(
                text = { Text("推送播放") },
                leadingIcon = { SvgIcon("push", null, size = 20.dp) },
                modifier = Modifier.heightIn(min = 48.dp),
                onClick = { expanded = false; onPush() },
            )
            DropdownMenuItem(
                text = { Text("刷新当前站源") },
                leadingIcon = { SvgIcon("refresh", null, size = 20.dp) },
                modifier = Modifier.heightIn(min = 48.dp),
                onClick = { expanded = false; onRefresh() },
            )
            DropdownMenuItem(
                text = { Text("收藏") },
                leadingIcon = { SvgIcon("heart", null, size = 20.dp) },
                modifier = Modifier.heightIn(min = 48.dp),
                onClick = { expanded = false; onFavorites() },
            )
            DropdownMenuItem(
                text = { Text("历史") },
                leadingIcon = { SvgIcon("history", null, size = 20.dp) },
                modifier = Modifier.heightIn(min = 48.dp),
                onClick = { expanded = false; onHistory() },
            )
        }
    }
}
