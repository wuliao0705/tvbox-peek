package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.ui.YzSlider

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * 顶栏（2026-12-26 大升级）：只留返回 / 书名（点开目录）/ 换线 / 刷新。
 * 右上堆叠菜单取消——收藏、书签、搜索、亮度、缓存等全部收进
 * 底部页签面板；章节互动、替换净化已按哥哥要求删除，不再有入口。
 */
@Composable
internal fun InkTopBar(title: String, chapter: String, back: () -> Unit, reload: () -> Unit,
    loading: Boolean, directory: () -> Unit, modifier: Modifier,
    sourceName: String = "", groups: List<String> = emptyList(), groupIndex: Int = 0,
    switchGroup: (Int) -> Unit = {},
    account: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    // 本地路径条不显示：书名/章名/源名若是 /data/user/0/... 一律挡掉。
    fun clean(value: String) =
        if (value.contains("/data/") || value.startsWith("/")) "" else value
    var switchMenu by remember { mutableStateOf(false) }
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp),
        color = dev.yingzhou.app.ui.appearance.pageAppearanceColor(true, colors.surface), shadowElevation = 2.dp) {
        Column {
            Row(Modifier.padding(end = 2.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = back) { Icon(dev.yingzhou.app.ui.appGlyph("arrow"), "返回") }
                Text(clean(title), Modifier.weight(1f).heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = "打开目录", onClick = directory)
                    .padding(vertical = 12.dp),
                    style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box {
                    IconButton(onClick = { if (groups.size > 1) switchMenu = true }, enabled = groups.size > 1) {
                        Icon(dev.yingzhou.app.ui.appGlyph("switch"), "换线")
                    }
                    DropdownMenu(expanded = switchMenu, onDismissRequest = { switchMenu = false }) {
                        groups.forEachIndexed { index, name ->
                            DropdownMenuItem(text = { Text(readerChoiceLabel(name.ifBlank { "线路 ${index + 1}" }, index == groupIndex)) },
                                onClick = { switchMenu = false; if (index != groupIndex) switchGroup(index) })
                        }
                    }
                }
                IconButton(onClick = reload, enabled = !loading) { Icon(dev.yingzhou.app.ui.appGlyph("refresh"), "重新加载") }
            }
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(clean(chapter), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (clean(sourceName).isNotBlank()) Surface(shape = RoundedCornerShape(999.dp),
                    color = colors.primaryContainer.copy(alpha = .65f),
                    modifier = Modifier
                        .then(if (account != null) Modifier.heightIn(min = 48.dp) else Modifier)
                        .clickable(enabled = account != null, role = Role.Button,
                            onClickLabel = "书源账号与登录") { account?.invoke() }) {
                    Text(clean(sourceName), Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium, color = colors.onPrimaryContainer,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** 彩色图标块工具键；highlight 给书签金框突出（哥哥橙线标注）。 */
@Composable
private fun RowScope.InkTool(icon: String, label: String, action: () -> Unit,
    active: Boolean = false, highlight: Boolean = false, weight: Float = 1f) {
    val colors = MaterialTheme.colorScheme
    val tint = if (active) colors.primary else colors.onSurface
    val gold = Color(0xFFF2C572)
    Column(Modifier.weight(weight).heightIn(min = 60.dp)
        .clip(RoundedCornerShape(12.dp))
        .background(when {
            highlight -> gold.copy(alpha = .14f)
            active -> colors.primary.copy(alpha = .14f)
            else -> Color.Transparent
        })
        .then(if (highlight) Modifier.border(1.dp, gold.copy(alpha = .75f), RoundedCornerShape(12.dp))
            else Modifier)
        .semantics(mergeDescendants = true) {
            contentDescription = label; this.selected = active
        }
        .clickable(role = Role.Button, onClick = action).padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        ReaderIconTile(icon, null, sizeDp = 36)
        Text(label, Modifier.padding(top = 3.dp), color = tint, fontSize = 12.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private enum class InkTab(val label: String, val icon: String) {
    READ("阅读", "book"), LOOK("界面", "palette"),
    MARK("书签收藏", "bookmark"), MORE("更多", "more"),
}

/**
 * 底部面板 A 页签分组（2026-12-26 大升级，哥哥选定）：
 * 本章进度一条常驻（全书进度条已删，上下章键并入本行），下面
 * 阅读 / 界面 / 书签收藏 / 更多四页签，一屏只看一组，面板不再堆叠。
 * 合并口径：搜索只留搜索正文一处；自动滚屏在阅读组、亮度与自动
 * 翻页在界面组；主题/排版/日夜同在界面组；收藏是状态切换键；
 * 下载/缓存/账号收更多组（换源已删，哥哥 2026-12-26 定）；触控区域在界面组二级入口。
 * 底部「设置」键已删（与四组重复）。每键都接真回调。
 */
@Composable
internal fun InkBottomBar(images: Boolean, index: Int, count: Int, page: Int, pages: Int, progress: Float,
    paged: Boolean, night: Boolean, favorite: Boolean, fontSize: Float, onFontSize: (Float) -> Unit,
    previous: () -> Unit, select: (Int) -> Unit, seek: (Float) -> Unit,
    directory: (Boolean) -> Unit, theme: () -> Unit, auto: () -> Unit, type: () -> Unit, config: () -> Unit,
    switchMode: () -> Unit, star: () -> Unit, jump: () -> Unit,
    listen: (@Composable () -> Unit)? = null, touch: () -> Unit = {}, modifier: Modifier,
    autoActive: Boolean = false,
    bookmarks: () -> Unit = {}, bookmarkCount: Int = 0,
    searchText: () -> Unit = {}, comfort: () -> Unit = {},
    download: () -> Unit = {}, downloading: Boolean = false,
    cacheManage: () -> Unit = {},
    account: (() -> Unit)? = null, reload: () -> Unit = {}) {
    val colors = MaterialTheme.colorScheme
    var tab by remember { mutableStateOf(InkTab.READ) }
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
        color = colors.surface, shadowElevation = 6.dp) {
        Column(Modifier.padding(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 8.dp)) {
            // 本章进度常驻行：上一章 / 本章滑杆 / 页码 / 下一章。
            var drag by remember { mutableStateOf<Float?>(null) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = previous, enabled = index > 0) {
                    Icon(dev.yingzhou.app.ui.appGlyph("previous"), if (images) "上一话" else "上一章")
                }
                Text(if (images) "本话" else "本章", fontSize = 12.sp,
                    color = colors.onSurfaceVariant)
                YzSlider(drag ?: progress, { drag = it }, Modifier.padding(horizontal = 8.dp).weight(1f),
                    enabled = pages > 1, onValueChangeFinished = { drag?.let(seek); drag = null })
                val preview = drag?.let { "${(it * 100).roundToInt()}%" } ?: "$page / $pages"
                Text(preview, fontSize = 12.sp, color = colors.onSurfaceVariant, maxLines = 1)
                if (count > 0) Text("${index + 1}/$count${if (images) "话" else "章"}",
                    Modifier.padding(start = 8.dp), fontSize = 12.sp,
                    color = colors.primary, maxLines = 1)
                IconButton(onClick = { select(index + 1) }, enabled = index + 1 < count) {
                    Icon(dev.yingzhou.app.ui.appGlyph("next"), if (images) "下一话" else "下一章")
                }
            }
            // 四页签：一屏一组。
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(colors.surfaceVariant.copy(alpha = .55f)).padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                InkTab.entries.forEach { item ->
                    val selected = tab == item
                    Row(Modifier.weight(1f).heightIn(min = 44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) colors.primary else Color.Transparent)
                        .semantics { this.selected = selected }
                        .clickable(role = Role.Tab) { tab = item }
                        .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(dev.yingzhou.app.ui.appGlyph(item.icon), null,
                            Modifier.size(17.dp),
                            tint = if (selected) colors.onPrimary else colors.onSurfaceVariant)
                        Text(item.label, Modifier.padding(start = 4.dp), fontSize = 13.sp,
                            color = if (selected) colors.onPrimary else colors.onSurfaceVariant,
                            maxLines = 1)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            when (tab) {
                InkTab.READ -> Column {
                    if (!images) {
                        // 翻页方式分段：上下滚动 <-> 左右翻页，阅读组内直接切。
                        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("上下滚动" to !paged, "左右翻页" to paged).forEach { (label, selected) ->
                                Surface(shape = RoundedCornerShape(999.dp),
                                    color = if (selected) colors.primary else colors.surfaceVariant,
                                    modifier = Modifier.weight(1f).heightIn(min = 44.dp)
                                        .semantics { this.selected = selected }
                                        .clickable(enabled = !selected, role = Role.Button) { switchMode() }) {
                                    Text(readerChoiceLabel(label, selected), Modifier.padding(vertical = 9.dp),
                                        color = if (selected) colors.onPrimary else colors.onSurfaceVariant,
                                        fontSize = 14.sp,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth()) {
                        InkTool("list", "目录", { directory(false) })
                        if (images) {
                            InkTool("number", "跳页", jump)
                            InkTool("settings", "阅读方式", type)
                        } else {
                            InkTool("search", "搜索正文", searchText)
                            InkTool("unfold", if (autoActive) "停止自动" else "自动滚屏", auto, autoActive)
                            if (listen != null) Column(Modifier.weight(1f).padding(vertical = 2.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                listen()
                                Text("朗读", fontSize = 12.sp, color = colors.onSurface)
                            } else Spacer(Modifier.weight(1f))
                        }
                    }
                }
                InkTab.LOOK -> Column {
                    if (!images) Box(Modifier.padding(horizontal = 6.dp)) {
                        ReaderFontSlider(fontSize, onFontSize)
                    }
                    Row(Modifier.fillMaxWidth()) {
                        InkTool("palette", "主题纸色", config)
                        InkTool("font", "排版", type)
                        InkTool(if (night) "sun" else "moon",
                            if (night) "日间" else "夜间", theme, night)
                        InkTool("contrast", "亮度翻页", comfort)
                        InkTool("touch", "触控区域", touch)
                    }
                }
                InkTab.MARK -> Row(Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // 书签突出：金框大键，带真实书签数。
                    InkTool("bookmark",
                        if (bookmarkCount > 0) "书签 · $bookmarkCount" else "书签",
                        bookmarks, highlight = true, weight = 1.5f)
                    InkTool(if (favorite) "favorite-filled" else "favorite",
                        if (favorite) "已收藏" else "收藏本书", star, favorite)
                }
                InkTab.MORE -> Row(Modifier.fillMaxWidth()) {
                    InkTool("down", if (downloading) "缓存中" else "下载缓存",
                        { if (!downloading) download() }, downloading)
                    InkTool("storage", "缓存管理", cacheManage)
                    if (account != null) InkTool("user", "书源账号", account)
                    else InkTool("refresh", "重新加载", reload)
                }
            }
        }
    }
}
