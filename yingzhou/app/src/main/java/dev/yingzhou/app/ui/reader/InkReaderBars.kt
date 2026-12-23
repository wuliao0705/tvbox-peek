package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.ui.YzSlider

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** 顶栏：返回 / 书名 / 换线 / 刷新 / 下载缓存 / 更多（收藏、触控、账号）。无 AI 入口。 */
@Composable
internal fun InkTopBar(title: String, chapter: String, back: () -> Unit, reload: () -> Unit,
    loading: Boolean, directory: () -> Unit, modifier: Modifier,
    sourceName: String = "", groups: List<String> = emptyList(), groupIndex: Int = 0,
    switchGroup: (Int) -> Unit = {}, download: () -> Unit = {}, downloading: Boolean = false,
    favorite: Boolean = false, star: () -> Unit = {}, touch: () -> Unit = {},
    account: (() -> Unit)? = null, interaction: () -> Unit = {},
    bookmarks: (() -> Unit)? = null, replace: (() -> Unit)? = null,
    searchText: (() -> Unit)? = null, comfort: (() -> Unit)? = null,
    cacheManage: (() -> Unit)? = null, changeSource: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    var switchMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp),
        color = dev.yingzhou.app.ui.appearance.pageAppearanceColor(true, colors.surface), shadowElevation = 2.dp) {
        Column {
            Row(Modifier.padding(end = 2.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = back) { Icon(dev.yingzhou.app.ui.appGlyph("arrow"), "返回") }
                Text(title, Modifier.weight(1f).heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = "打开目录", onClick = directory)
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
                IconButton(onClick = download, enabled = !downloading) {
                    if (downloading) dev.yingzhou.app.ui.YzLoadingSpinner(size = dev.yingzhou.app.ui.YzSpinnerSize.inline)
                    else Icon(dev.yingzhou.app.ui.appGlyph("down"), "下载缓存本章起十章")
                }
                Box {
                    IconButton(onClick = { moreMenu = true }) { Icon(dev.yingzhou.app.ui.appGlyph("more"), "更多") }
                    DropdownMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                        DropdownMenuItem(text = { Text("章节互动 · 本章说") },
                            leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("danmaku"), null) },
                            onClick = { moreMenu = false; interaction() })
                        DropdownMenuItem(text = { Text(if (favorite) "取消收藏" else "收藏本书") },
                            leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph(if (favorite) "favorite-filled" else "favorite"), null) },
                            onClick = { moreMenu = false; star() })
                        DropdownMenuItem(text = { Text("触控区域与滚屏速度") },
                            leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("touch"), null) },
                            onClick = { moreMenu = false; touch() })
                        if (bookmarks != null) DropdownMenuItem(text = { Text("书签") },
                            leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("bookmark"), null) },
                            onClick = { moreMenu = false; bookmarks() })
                        if (searchText != null) DropdownMenuItem(text = { Text("搜索正文") },
                            leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("search"), null) },
                            onClick = { moreMenu = false; searchText() })
                        if (replace != null) DropdownMenuItem(text = { Text("替换净化") },
                            leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("edit"), null) },
                            onClick = { moreMenu = false; replace() })
                        if (comfort != null) DropdownMenuItem(text = { Text("亮度与自动翻页") },
                            leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("contrast"), null) },
                            onClick = { moreMenu = false; comfort() })
                        if (cacheManage != null) DropdownMenuItem(text = { Text("缓存管理") },
                            leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("storage"), null) },
                            onClick = { moreMenu = false; cacheManage() })
                        if (changeSource != null) DropdownMenuItem(text = { Text("换源") },
                            leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("switch"), null) },
                            onClick = { moreMenu = false; changeSource() })
                        if (account != null) DropdownMenuItem(text = { Text("书源账号与登录") },
                            leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("user"), null) },
                            onClick = { moreMenu = false; account() })
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(chapter, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (sourceName.isNotBlank()) Surface(shape = RoundedCornerShape(50),
                    color = colors.primaryContainer.copy(alpha = .65f),
                    modifier = Modifier
                        .then(if (account != null) Modifier.heightIn(min = 48.dp) else Modifier)
                        .clickable(enabled = account != null, role = Role.Button,
                            onClickLabel = "书源账号与登录") { account?.invoke() }) {
                    Text(sourceName, Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium, color = colors.onPrimaryContainer,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun RowScope.InkTool(icon: ImageVector, label: String, action: () -> Unit, active: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val tint = if (active) colors.primary else colors.onSurface
    // 读屏合并为一个按钮节点（图标无名+文字），不逐个朗读碎片。
    Column(Modifier.weight(1f).heightIn(min = 56.dp)
        .clip(RoundedCornerShape(12.dp))
        .background(if (active) colors.primary.copy(alpha = .14f) else androidx.compose.ui.graphics.Color.Transparent)
        .semantics(mergeDescendants = true) {
            contentDescription = label; this.selected = active
        }
        .clickable(role = Role.Button, onClick = action).padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(22.dp), tint = tint)
        Text(label, Modifier.padding(top = 3.dp), color = tint, style = MaterialTheme.typography.labelMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 底部面板（截图口径）：章节进度滑杆、字号滑杆、搜索/自动/夜间、目录/朗读/界面/设置。无 AI 入口。 */
@Composable
internal fun InkBottomBar(images: Boolean, index: Int, count: Int, page: Int, pages: Int, progress: Float,
    paged: Boolean, night: Boolean, favorite: Boolean, fontSize: Float, onFontSize: (Float) -> Unit,
    previous: () -> Unit, select: (Int) -> Unit, seek: (Float) -> Unit,
    directory: (Boolean) -> Unit, theme: () -> Unit, auto: () -> Unit, type: () -> Unit, config: () -> Unit,
    switchMode: () -> Unit, star: () -> Unit, jump: () -> Unit,
    listen: (@Composable () -> Unit)? = null, touch: () -> Unit = {}, modifier: Modifier,
    settings: () -> Unit = config, autoActive: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        color = colors.surface, shadowElevation = 6.dp) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 8.dp)) {
            var chapter by remember(index, count) { mutableFloatStateOf(index.toFloat()) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = previous, enabled = index > 0) {
                    Icon(dev.yingzhou.app.ui.appGlyph("previous"), if (images) "上一话" else "上一章")
                }
                if (count > 1) YzSlider(chapter, { chapter = it }, Modifier.weight(1f),
                    valueRange = 0f..(count - 1).toFloat(), onValueChangeFinished = {
                        val target = chapter.roundToInt()
                        chapter = index.toFloat()
                        if (target != index) select(target)
                    })
                Text(if (count > 0) "${chapter.roundToInt() + 1} / $count" else "无目录",
                    (if (count > 1) Modifier else Modifier.weight(1f)).padding(horizontal = 6.dp),
                    style = MaterialTheme.typography.labelMedium, maxLines = 1, color = colors.primary)
                IconButton(onClick = { select(index + 1) }, enabled = index + 1 < count) {
                    Icon(dev.yingzhou.app.ui.appGlyph("next"), if (images) "下一话" else "下一章")
                }
            }
            var drag by remember { mutableStateOf<Float?>(null) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (images) "本话" else "本章", style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant)
                YzSlider(drag ?: progress, { drag = it }, Modifier.padding(horizontal = 8.dp).weight(1f),
                    enabled = pages > 1, onValueChangeFinished = { drag?.let(seek); drag = null })
                val preview = drag?.let { "${(it * 100).roundToInt()}%" } ?: "$page / $pages"
                Text(preview, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            }
            if (!images) Box(Modifier.padding(horizontal = 10.dp)) { ReaderFontSlider(fontSize, onFontSize) }
            Spacer(Modifier.height(2.dp))
            if (!images) {
                // Direction switch lives here, not buried in the typesetting panel:
                // 上下滚动 (vertical scroll) <-> 左右翻页 (horizontal paged).
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("上下滚动" to !paged, "左右翻页" to paged).forEach { (label, selected) ->
                        Surface(shape = RoundedCornerShape(50),
                            color = if (selected) colors.primary else colors.surfaceVariant,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                .semantics { this.selected = selected }
                                .clickable(enabled = !selected, role = Role.Button) { switchMode() }) {
                            Text(readerChoiceLabel(label, selected), Modifier.padding(vertical = 14.dp),
                                color = if (selected) colors.onPrimary else colors.onSurfaceVariant,
                                style = MaterialTheme.typography.labelLarge,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                }
            }
            if (images) {
                Row(Modifier.fillMaxWidth()) {
                    InkTool(dev.yingzhou.app.ui.appGlyph("list"), "目录", { directory(false) })
                    InkTool(dev.yingzhou.app.ui.appGlyph("number"), "跳页", jump)
                    InkTool(dev.yingzhou.app.ui.appGlyph("settings"), "阅读方式", type)
                    InkTool(if (favorite) dev.yingzhou.app.ui.appGlyph("favorite-filled") else dev.yingzhou.app.ui.appGlyph("favorite"),
                        if (favorite) "已收藏" else "收藏", star, favorite)
                }
            } else {
                Row(Modifier.fillMaxWidth()) {
                    InkTool(dev.yingzhou.app.ui.appGlyph("search"), "搜索", { directory(true) })
                    InkTool(dev.yingzhou.app.ui.appGlyph("unfold"), if (autoActive) "停止自动" else "自动", auto, autoActive)
                    InkTool(if (night) dev.yingzhou.app.ui.appGlyph("sun") else dev.yingzhou.app.ui.appGlyph("moon"),
                        if (night) "日间" else "夜间", theme, night)
                    InkTool(dev.yingzhou.app.ui.appGlyph("palette"), "主题", config)
                }
                Row(Modifier.fillMaxWidth()) {
                    InkTool(dev.yingzhou.app.ui.appGlyph("list"), "目录", { directory(false) })
                    if (listen != null) Column(Modifier.weight(1f).padding(vertical = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        listen()
                        Text("朗读", style = MaterialTheme.typography.labelMedium, color = colors.onSurface)
                    } else Spacer(Modifier.weight(1f))
                    InkTool(dev.yingzhou.app.ui.appGlyph("font"), "界面", type)
                    InkTool(dev.yingzhou.app.ui.appGlyph("settings"), "设置", settings)
                }
            }
        }
    }
}
