package io.legado.app.ui.book.source.manage

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.legado.app.R
import io.legado.app.data.entities.BookSourcePart
import io.legado.app.ui.widget.compose.AppDialogStyle
import io.legado.app.ui.widget.compose.rememberAppDialogStyle

/**
 * 书源管理合并头（原总览前置层已删除）：点底栏「书源」与书架/发现一样直接进
 * 这一页，列表上方只留紧凑三行——统计+全部启停 / 筛选与分组胶囊 / 导入四入口。
 * 搜索在脚手架顶栏；健康/最近使用/当前阅读等与列表重复的信息不再单独摆一层。
 * 数字全部来自书源表，不编造。
 */
const val QUERY_ENABLED = "__yz_enabled__"
const val QUERY_DISABLED = "__yz_disabled__"
const val QUERY_NEED_LOGIN = "__yz_need_login__"
const val QUERY_EXPLORE = "__yz_explore__"

private val PillShape = RoundedCornerShape(999.dp)
private val EntryShape = RoundedCornerShape(12.dp)

@Composable
fun BookSourceMergedHeader(
    allSources: List<BookSourcePart>,
    activeFilterKey: String?,
    onFilter: (String?) -> Unit,
    onImportOnline: () -> Unit,
    onImportLocal: () -> Unit,
    onImportQr: () -> Unit,
    onAddSource: () -> Unit,
    onEnableAll: () -> Unit,
    onDisableAll: () -> Unit,
    onMoreGroups: () -> Unit = {}
) {
    val style = rememberAppDialogStyle()
    val total = allSources.size
    val enabled = remember(allSources) { allSources.count { it.enabled } }
    val disabled = total - enabled
    val exploreEnabled = remember(allSources) {
        allSources.count { it.enabled && it.enabledExplore }
    }
    val needLogin = remember(allSources) { allSources.count { it.hasLoginUrl } }
    val groups = remember(allSources) {
        val totals = linkedMapOf<String, Int>()
        allSources.forEach { source ->
            source.bookSourceGroup.orEmpty()
                .split(',', '，', ';', '；')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .forEach { name -> totals[name] = (totals[name] ?: 0) + 1 }
        }
        totals.entries.sortedByDescending { it.value }.map { it.key to it.value }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 统计一行 + 全部启停小行动
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (total == 0) "还没有书源，先导入一套"
                else "共 $total · 已启用 $enabled · 停用 $disabled · 发现 $exploreEnabled",
                color = style.secondaryText,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (total > 0) {
                HeaderTextAction("全部启用", style, onEnableAll)
                Text(text = "·", color = style.secondaryText, fontSize = 12.sp)
                HeaderTextAction("全部停用", style, onDisableAll)
            }
        }

        // 筛选 + 分组同一横滑行，选中玻璃金
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip("全部 $total", activeFilterKey == null, style) { onFilter(null) }
            FilterChip("已启用 $enabled", activeFilterKey == QUERY_ENABLED, style) {
                onFilter(QUERY_ENABLED)
            }
            FilterChip("已停用 $disabled", activeFilterKey == QUERY_DISABLED, style) {
                onFilter(QUERY_DISABLED)
            }
            FilterChip("发现可用 $exploreEnabled", activeFilterKey == QUERY_EXPLORE, style) {
                onFilter(QUERY_EXPLORE)
            }
            if (needLogin > 0) {
                FilterChip("需登录 $needLogin", activeFilterKey == QUERY_NEED_LOGIN, style) {
                    onFilter(QUERY_NEED_LOGIN)
                }
            }
            groups.take(16).forEach { (name, count) ->
                FilterChip(
                    "$name $count",
                    activeFilterKey == "group:$name",
                    style
                ) { onFilter("group:$name") }
            }
            // 分组超过 16 个时其余分组不能凭空消失：留「更多分组」进全量选择。
            if (groups.size > 16) {
                FilterChip("更多分组 ${groups.size}", false, style) { onMoreGroups() }
            }
        }

        // 导入四入口紧凑一行
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ImportEntry("在线导入", R.drawable.ic_import, style, Modifier.weight(1f), onImportOnline)
            ImportEntry("本地文件", R.drawable.ic_folder_outline, style, Modifier.weight(1f), onImportLocal)
            ImportEntry("扫码导入", R.drawable.ic_scan, style, Modifier.weight(1f), onImportQr)
            ImportEntry("手动新增", R.drawable.ic_add, style, Modifier.weight(1f), onAddSource)
        }
    }
}

@Composable
private fun FilterChip(
    text: String,
    selected: Boolean,
    style: AppDialogStyle,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(PillShape)
            .background(if (selected) style.accent else style.surface)
            .border(1.dp, if (selected) style.accent else style.stroke, PillShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 10.dp)
    ) {
        Text(
            text = text,
            color = if (selected) style.onAccent else style.primaryText,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

@Composable
private fun ImportEntry(
    text: String,
    iconRes: Int,
    style: AppDialogStyle,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .clip(EntryShape)
            .background(style.surface)
            .border(1.dp, style.stroke, EntryShape)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = style.accent,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = text,
            color = style.primaryText,
            fontSize = 12.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun HeaderTextAction(text: String, style: AppDialogStyle, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(PillShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        Text(text = text, color = style.accent, fontSize = 12.sp, maxLines = 1)
    }
}
