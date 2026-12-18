package dev.yingzhou.app.ui.library

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.yingzhou.app.data.LibraryStore
import dev.yingzhou.app.ui.LocalBottomBarClearance
import dev.yingzhou.app.ui.YzIconButton
import dev.yingzhou.app.ui.YzRadius
import dev.yingzhou.app.ui.YzSpace
import dev.yingzhou.app.ui.appearance.ZoneEmptyState
import dev.yingzhou.app.ui.appearance.ZoneSubHeader
import dev.yingzhou.app.ui.medialist.*

/** 映舟·夜航船头形（收藏库本地件）：左上/右下大弧、另两角收尖，镜像给错落列。 */
private val LibBow = RoundedCornerShape(topStart = 36.dp, topEnd = 10.dp,
    bottomEnd = 36.dp, bottomStart = 10.dp)
private val LibBowMirror = RoundedCornerShape(topStart = 10.dp, topEnd = 36.dp,
    bottomEnd = 10.dp, bottomStart = 36.dp)
private val LibBowSmall = RoundedCornerShape(topStart = 18.dp, topEnd = 6.dp,
    bottomEnd = 18.dp, bottomStart = 6.dp)

/** 夜航卡面：斜向渐变玻璃 + 发丝描边，替代统一圆角玻璃卡。 */
@Composable
private fun Modifier.libBowCard(mirror: Boolean = false): Modifier {
    val c = MaterialTheme.colorScheme
    val shape = if (mirror) LibBowMirror else LibBow
    return this.clip(shape)
        .background(Brush.linearGradient(listOf(
            c.primaryContainer.copy(alpha = .30f),
            c.surfaceContainerLow.copy(alpha = .94f))))
        .border(1.dp, c.outlineVariant.copy(alpha = .55f), shape)
}

/** 水痕斜线沉卡底右下。 */
@Composable
private fun LibWaterLines(modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        for (i in 0..2) {
            val y = size.height * (0.35f + i * 0.28f)
            drawLine(color.copy(alpha = 0.20f - i * 0.05f),
                Offset(size.width * (0.18f + i * 0.16f), y),
                Offset(size.width, y - size.height * 0.30f), strokeWidth = 2.5f)
        }
    }
}

/** 编号角标：01/02… 压海报左上，网格有了索引感。 */
@Composable
private fun LibIndexBadge(index: Int, modifier: Modifier = Modifier) {
    Box(modifier.clip(LibBowSmall)
        .background(MaterialTheme.colorScheme.inverseSurface.copy(alpha = .72f))
        .padding(horizontal = 6.dp, vertical = 2.dp)) {
        Text((index + 1).toString().padStart(2, '0'),
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
            fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.inverseOnSurface, maxLines = 1)
    }
}

/** 卡片「…」按钮（04 补充）：视觉座 34dp/图标 18dp 不喧宾夺主，触控区仍 48dp。 */
@Composable
private fun LibMoreButton(description: String, overlay: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(48.dp)
        .semantics { contentDescription = description }
        .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(34.dp).clip(LibBowSmall)
            .background(if (overlay) MaterialTheme.colorScheme.inverseSurface.copy(alpha = .62f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .55f)),
            contentAlignment = Alignment.Center) {
            Icon(dev.yingzhou.app.ui.appGlyph("more"), null, Modifier.size(18.dp),
                tint = if (overlay) MaterialTheme.colorScheme.inverseOnSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 底栏 Tab 类型：历史 / 收藏 / 我的。 */
enum class LibraryTab { LIBRARY, HISTORY, FAVORITES, MINE }

@Composable
fun LibraryScreen(
    tab: LibraryTab,
    onOpenDetail: (sourceId: String, vodId: String) -> Unit,
    onResumePlay: (sourceId: String, vodId: String) -> Unit,
    onOpenSettings: () -> Unit,
    vm: LibraryViewModel = viewModel(),
) {
    val history by vm.history.collectAsState()
    val favorites by vm.favorites.collectAsState()
    val (historyLayout, setHistoryLayout) = rememberMediaListLayout(
        preferenceFile = "library_ui", key = "history_layout", default = MediaListLayout.ONE)
    val (favoritesLayout, setFavoritesLayout) = rememberMediaListLayout(
        preferenceFile = "library_ui", key = "favorites_layout", default = MediaListLayout.THREE)

    // 首次挂载与切 tab 都由这一条触发（旧版两条 Effect 首帧重复刷新）。
    LaunchedEffect(tab) { vm.refresh() }
    var collection by remember { mutableStateOf(LibraryTab.HISTORY) }
    val activeTab = if (tab == LibraryTab.LIBRARY) collection else tab
    var clearPending by remember { mutableStateOf(false) }
    if (clearPending) AlertDialog(onDismissRequest = { clearPending = false },
        title = { Text(if (activeTab == LibraryTab.HISTORY) "清空观看历史？" else "清空收藏？") },
        text = { Text("本次将移除当前列表中的本机记录。") },
        confirmButton = { TextButton(onClick = {
            if (activeTab == LibraryTab.HISTORY) vm.clearHistory() else vm.clearFavorites()
            clearPending = false
        }) { Text("清空") } },
        dismissButton = { TextButton(onClick = { clearPending = false }) { Text("取消") } })

    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val count = when (activeTab) {
        LibraryTab.HISTORY -> history.size
        LibraryTab.FAVORITES -> favorites.size
        else -> null
    }
    val title = when (tab) {
        LibraryTab.LIBRARY -> "片库"
        LibraryTab.HISTORY -> "观看历史"
        LibraryTab.FAVORITES -> "收藏"
        LibraryTab.MINE -> "我的"
    }
    Scaffold(containerColor = Color.Transparent, topBar = {
        // 统一沉浸页头（与主页/推荐/设置同源）：氛围背景由根层提供，
        // 这里不再自绘光晕渐变；返回收进右侧玻璃胶囊，清空为玻璃圆钮。
        ZoneSubHeader(
            title = title,
            subtitle = when {
                tab == LibraryTab.MINE -> "历史、收藏与设置都在这里"
                tab == LibraryTab.LIBRARY ->
                    "继续观看 ${history.size} 部 · 收藏 ${favorites.size} 部"
                count != null && count > 0 -> "共 $count 部 · 只保存在本机"
                activeTab == LibraryTab.HISTORY -> "看过的影片会留在这里"
                else -> "喜欢的作品会留在这里"
            },
            eyebrow = if (tab == LibraryTab.LIBRARY) "" else "片库",
            onBack = if (dispatcher != null &&
                tab in listOf(LibraryTab.HISTORY, LibraryTab.FAVORITES))
                ({ dispatcher.onBackPressed() }) else null,
        ) {
            if (count != null && count > 0) {
                YzIconButton("delete",
                    if (activeTab == LibraryTab.HISTORY) "清空观看历史" else "清空收藏",
                    onClick = { clearPending = true })
            }
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (tab == LibraryTab.LIBRARY) {
                // 继续观看/收藏切换：全 App 同一 YzSegmented，计数在标签里。
                dev.yingzhou.app.ui.YzSegmented(
                    labels = listOf("继续观看 ${history.size}", "收藏 ${favorites.size}"),
                    selected = if (collection == LibraryTab.HISTORY) 0 else 1,
                    onSelect = { index ->
                        collection = if (index == 0) LibraryTab.HISTORY
                            else LibraryTab.FAVORITES
                    },
                    modifier = Modifier.fillMaxWidth()
                        .padding(horizontal = YzSpace.page, vertical = 6.dp),
                )
            }
            if (activeTab == LibraryTab.HISTORY || activeTab == LibraryTab.FAVORITES) {
                Row(Modifier.fillMaxWidth().padding(start = YzSpace.page, end = 6.dp, top = 8.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("每行项数", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (activeTab == LibraryTab.HISTORY) MediaLayoutPicker(historyLayout, setHistoryLayout)
                    else MediaLayoutPicker(favoritesLayout, setFavoritesLayout)
                }
            }
            when (activeTab) {
                LibraryTab.LIBRARY -> Unit
                LibraryTab.HISTORY -> HistoryList(
                    history = history,
                    onOpenDetail = onOpenDetail,
                    onResumePlay = onResumePlay,
                    onRemove = vm::removeHistory,
                    layout = historyLayout,
                )
                LibraryTab.FAVORITES -> FavoritesList(
                    favorites = favorites,
                    onOpenDetail = onOpenDetail,
                    onRemove = vm::removeFavorite,
                    layout = favoritesLayout,
                )
                LibraryTab.MINE -> MineBody(onOpenSettings = onOpenSettings)
            }
        }
    }
}

@Composable
private fun HistoryList(
    history: List<LibraryStore.HistoryEntry>,
    onOpenDetail: (String, String) -> Unit,
    onResumePlay: (String, String) -> Unit,
    onRemove: (String, String) -> Unit,
    layout: MediaListLayout,
) {
    if (history.isEmpty()) {
        LibraryEmpty(dev.yingzhou.app.ui.appGlyph("history"), "还没有观看历史", "打开影片后，可以在这里继续观看。")
        return
    }
    if (layout.columns == 1) {
        LazyColumn(Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(start = YzSpace.page, end = YzSpace.page, top = 8.dp, bottom = 24.dp + LocalBottomBarClearance.current)) {
            itemsIndexed(history, key = { _, it -> "${it.sourceId.length}:${it.sourceId}${it.vodId}" }) { index, e ->
                HistoryRow(e, index, onOpenDetail, onResumePlay, onRemove)
            }
        }
    } else {
        LazyVerticalGrid(columns = GridCells.Fixed(layout.columns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = YzSpace.page, end = YzSpace.page, top = 8.dp, bottom = 24.dp + LocalBottomBarClearance.current),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(history, key = { _, it -> "${it.sourceId.length}:${it.sourceId}${it.vodId}" }) { index, e ->
                HistoryGridItem(e, index, layout.columns, onOpenDetail, onResumePlay, onRemove)
            }
        }
    }
}

@Composable
private fun HistoryRow(
    e: LibraryStore.HistoryEntry, index: Int,
    onOpenDetail: (String, String) -> Unit,
    onResumePlay: (String, String) -> Unit,
    onRemove: (String, String) -> Unit,
) {
    val fraction = if (e.durationMs > 0) (e.positionMs.toFloat() / e.durationMs).coerceIn(0f, 1f) else 0f
    Row(Modifier.fillMaxWidth().libBowCard(mirror = index % 2 == 1)
        .clickable { onOpenDetail(e.sourceId, e.vodId) }
        .padding(start = 10.dp, end = 2.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box {
            MediaPoster(e.vodPic, e.vodName, Modifier.width(68.dp), dev.yingzhou.app.data.MediaBadges.of(e.vodName))
            LibIndexBadge(index, Modifier.align(Alignment.TopStart).padding(4.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            MediaTitle(e.vodName)
            MediaCaption(listOf(e.episodeName.ifBlank { e.vodRemarks }, e.typeName)
                .filter { it.isNotBlank() }.distinct().joinToString(" · "))
            if (e.positionMs > 0) {
                Spacer(Modifier.height(8.dp))
                val time = playbackTime(e.positionMs)
                Text(if (e.durationMs > 0) "$time / ${playbackTime(e.durationMs)}" else "已看至 $time",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (e.durationMs > 0) {
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(YzRadius.chip))
                        .background(MaterialTheme.colorScheme.outlineVariant)) {
                        Spacer(Modifier.fillMaxWidth(fraction).height(4.dp).clip(RoundedCornerShape(YzRadius.chip)).background(MaterialTheme.colorScheme.primary))
                    }
                }
            }
        }
        // 按频率排：移除菜单低频在左，续播高频贴右缘拇指热区。
        HistoryActions(e, onResumePlay, onRemove, overlay = false)
        if (e.positionMs > 0) MediaAction(dev.yingzhou.app.ui.appGlyph("play-circle"), "续播 ${e.vodName}",
            tint = MaterialTheme.colorScheme.primary) { onResumePlay(e.sourceId, e.vodId) }
    }
}

@Composable
private fun HistoryGridItem(
    e: LibraryStore.HistoryEntry, index: Int, columns: Int,
    onOpenDetail: (String, String) -> Unit,
    onResumePlay: (String, String) -> Unit,
    onRemove: (String, String) -> Unit,
) {
    val fraction = if (e.durationMs > 0) (e.positionMs.toFloat() / e.durationMs).coerceIn(0f, 1f) else 0f
    // 奇数列下沉 16dp 错落，网格不再横平竖直。
    Column(Modifier.fillMaxWidth()
        .padding(top = if (columns > 1 && index % columns == 1) 10.dp else 0.dp)
        .libBowCard(mirror = index % 2 == 1)
        .clickable { onOpenDetail(e.sourceId, e.vodId) }.padding(8.dp)) {
        Box {
            MediaPoster(e.vodPic, e.vodName, Modifier.fillMaxWidth(), dev.yingzhou.app.data.MediaBadges.of(e.vodName))
            LibIndexBadge(index, Modifier.align(Alignment.TopStart).padding(5.dp))
            HistoryActions(e, onResumePlay, onRemove, Modifier.align(Alignment.TopEnd).padding(2.dp))
        }
        Text(e.vodName, Modifier.fillMaxWidth().padding(top = 6.dp),
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface,
            minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(e.episodeName.ifBlank { e.vodRemarks }, Modifier.fillMaxWidth().heightIn(min = 32.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (e.positionMs > 0 && e.durationMs > 0) {
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(YzRadius.chip))
                .background(MaterialTheme.colorScheme.outlineVariant)) {
                Spacer(Modifier.fillMaxWidth(fraction).height(4.dp).clip(RoundedCornerShape(YzRadius.chip)).background(MaterialTheme.colorScheme.primary))
            }
        }
        if (e.positionMs > 0) Text("已看至 ${playbackTime(e.positionMs)}" +
            if (e.durationMs > 0) " / ${playbackTime(e.durationMs)}" else "",
            Modifier.fillMaxWidth().padding(top = 4.dp), style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun HistoryActions(
    e: LibraryStore.HistoryEntry,
    onResumePlay: (String, String) -> Unit,
    onRemove: (String, String) -> Unit,
    modifier: Modifier = Modifier,
    overlay: Boolean = true,
) {
    var expanded by remember(e.sourceId, e.vodId) { mutableStateOf(false) }
    Box(modifier) {
        LibMoreButton("更多操作：${e.vodName}", overlay) { expanded = true }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (e.positionMs > 0) DropdownMenuItem(text = { Text("续播") },
                leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("play"), null, Modifier.size(20.dp)) },
                onClick = { expanded = false; onResumePlay(e.sourceId, e.vodId) })
            DropdownMenuItem(text = { Text("移除历史") },
                leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("delete"), null, Modifier.size(20.dp)) },
                onClick = { expanded = false; onRemove(e.sourceId, e.vodId) })
        }
    }
}

private fun playbackTime(ms: Long): String {
    val seconds = ms / 1000
    val minutes = seconds / 60
    val leading = if (minutes >= 60) "${minutes / 60}:${(minutes % 60).toString().padStart(2, '0')}" else "$minutes"
    return "$leading:${(seconds % 60).toString().padStart(2, '0')}"
}

@Composable
private fun FavoritesList(
    favorites: List<LibraryStore.FavoriteEntry>,
    onOpenDetail: (String, String) -> Unit,
    onRemove: (String, String) -> Unit,
    layout: MediaListLayout,
) {
    if (favorites.isEmpty()) {
        LibraryEmpty(dev.yingzhou.app.ui.appGlyph("heart"), "还没有收藏", "在影片详情中点收藏，喜欢的作品就会出现在这里。")
        return
    }
    val listMode = layout.columns == 1
    if (listMode) {
        LazyColumn(Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(start = YzSpace.page, end = YzSpace.page, top = 8.dp,
                bottom = 24.dp + LocalBottomBarClearance.current)) {
            itemsIndexed(favorites, key = { _, it -> "${it.sourceId.length}:${it.sourceId}${it.vodId}" }) { index, f ->
                FavoriteRow(f, index, onOpenDetail, onRemove)
            }
        }
    } else {
        LazyVerticalGrid(
            columns = GridCells.Fixed(layout.columns), modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = YzSpace.page, end = YzSpace.page, top = 8.dp,
                bottom = 24.dp + LocalBottomBarClearance.current),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            itemsIndexed(favorites, key = { _, it -> "${it.sourceId.length}:${it.sourceId}${it.vodId}" }) { index, f ->
                FavoriteGridItem(f, index, layout.columns, onOpenDetail, onRemove)
            }
        }
    }
}

@Composable
private fun FavoriteRow(
    f: LibraryStore.FavoriteEntry, index: Int,
    onOpenDetail: (String, String) -> Unit,
    onRemove: (String, String) -> Unit,
) {
    Row(Modifier.fillMaxWidth().libBowCard(mirror = index % 2 == 1)
        .clickable { onOpenDetail(f.sourceId, f.vodId) }
        .padding(start = 10.dp, end = 2.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box {
            MediaPoster(f.vodPic, f.vodName, Modifier.width(68.dp), dev.yingzhou.app.data.MediaBadges.of(f.vodName))
            LibIndexBadge(index, Modifier.align(Alignment.TopStart).padding(4.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            MediaTitle(f.vodName)
            MediaCaption(f.vodRemarks.ifBlank { f.typeName })
        }
        MediaAction(dev.yingzhou.app.ui.appGlyph("heart-filled"), "取消收藏 ${f.vodName}",
            tint = MaterialTheme.colorScheme.primary) { onRemove(f.sourceId, f.vodId) }
    }
}

@Composable
private fun FavoriteGridItem(
    f: LibraryStore.FavoriteEntry, index: Int, columns: Int,
    onOpenDetail: (String, String) -> Unit,
    onRemove: (String, String) -> Unit,
) {
    Column(Modifier.fillMaxWidth()
        .padding(top = if (columns > 1 && index % columns == 1) 10.dp else 0.dp)
        .libBowCard(mirror = index % 2 == 1)
        .clickable { onOpenDetail(f.sourceId, f.vodId) }.padding(8.dp)) {
        Box {
            MediaPoster(f.vodPic, f.vodName, Modifier.fillMaxWidth(), dev.yingzhou.app.data.MediaBadges.of(f.vodName))
            LibIndexBadge(index, Modifier.align(Alignment.TopStart).padding(5.dp))
            FavoriteActions(f, onRemove, Modifier.align(Alignment.TopEnd).padding(2.dp))
        }
        Text(f.vodName, Modifier.fillMaxWidth().padding(top = 6.dp),
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface,
            minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(f.vodRemarks.ifBlank { f.typeName }, Modifier.fillMaxWidth().heightIn(min = 32.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun FavoriteActions(
    f: LibraryStore.FavoriteEntry,
    onRemove: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember(f.sourceId, f.vodId) { mutableStateOf(false) }
    Box(modifier) {
        LibMoreButton("更多操作：${f.vodName}", overlay = true) { expanded = true }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text("取消收藏") },
                onClick = { expanded = false; onRemove(f.sourceId, f.vodId) })
        }
    }
}

@Composable
private fun LibraryEmpty(icon: ImageVector, title: String, hint: String) {
    // 与音乐/HTML/短剧/设置同一空态（ZoneEmptyState），不再自绘光晕圆。
    ZoneEmptyState(title = title, hint = hint, icon = icon)
}

@Composable
private fun MineBody(onOpenSettings: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = YzSpace.page, vertical = 12.dp)
        .padding(bottom = LocalBottomBarClearance.current),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.fillMaxWidth().libBowCard()) {
            LibWaterLines(Modifier.fillMaxWidth().height(64.dp)
                .align(Alignment.BottomEnd))
        Column(Modifier.padding(horizontal = 20.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("映舟 · 夜航",
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = 34.sp),
                fontWeight = FontWeight.Black)
            Text("历史、收藏与续播进度只保存在本机。不同来源的同名影片分别记录。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        }
        Row(Modifier.fillMaxWidth().libBowCard(mirror = true)
            .clickable(onClick = onOpenSettings).heightIn(min = 72.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(46.dp).clip(LibBowSmall)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = .14f)),
                contentAlignment = Alignment.Center) {
                Icon(dev.yingzhou.app.ui.appGlyph("settings"), null, Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.primary)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("数据源与设置", style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium)
                Text("接口、播放、外观与数据", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(dev.yingzhou.app.ui.appGlyph("chevron"), null, Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
