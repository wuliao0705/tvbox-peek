package dev.yingzhou.app.ui.library

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.yingzhou.app.data.LibraryStore
import dev.yingzhou.app.ui.LocalBottomBarClearance
import dev.yingzhou.app.ui.medialist.*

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
        MediaTopBar(title,
            onBack = if (dispatcher != null && tab in listOf(LibraryTab.HISTORY, LibraryTab.FAVORITES)) {
                { dispatcher.onBackPressed() }
            } else null,
            count = count?.takeIf { tab != LibraryTab.LIBRARY && it > 0 },
        ) {
            if (count != null && count > 0) {
                MediaAction(dev.yingzhou.app.ui.appGlyph("delete"),
                    if (activeTab == LibraryTab.HISTORY) "清空观看历史" else "清空收藏") { clearPending = true }
            }
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (tab == LibraryTab.LIBRARY) {
                Box(Modifier.padding(horizontal = 16.dp)) {
                    MediaTabs(listOf("继续观看 ${history.size}", "收藏 ${favorites.size}"),
                        if (collection == LibraryTab.HISTORY) 0 else 1) {
                        collection = if (it == 0) LibraryTab.HISTORY else LibraryTab.FAVORITES
                    }
                }
            }
            if (activeTab == LibraryTab.HISTORY || activeTab == LibraryTab.FAVORITES) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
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
        LazyColumn(Modifier.fillMaxSize().background(mediaReadingColor()),
            verticalArrangement = Arrangement.spacedBy(0.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp + LocalBottomBarClearance.current)) {
            items(history, key = { "${it.sourceId.length}:${it.sourceId}${it.vodId}" }) { e ->
                HistoryRow(e, onOpenDetail, onResumePlay, onRemove)
                MediaDivider(Modifier.padding(start = 72.dp))
            }
        }
    } else {
        LazyVerticalGrid(columns = GridCells.Fixed(layout.columns),
            modifier = Modifier.fillMaxSize().background(mediaReadingColor()),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp + LocalBottomBarClearance.current),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            items(history, key = { "${it.sourceId.length}:${it.sourceId}${it.vodId}" }) { e ->
                HistoryGridItem(e, onOpenDetail, onResumePlay, onRemove)
            }
        }
    }
}

@Composable
private fun HistoryRow(
    e: LibraryStore.HistoryEntry,
    onOpenDetail: (String, String) -> Unit,
    onResumePlay: (String, String) -> Unit,
    onRemove: (String, String) -> Unit,
) {
    val fraction = if (e.durationMs > 0) (e.positionMs.toFloat() / e.durationMs).coerceIn(0f, 1f) else 0f
    Row(Modifier.fillMaxWidth().clickable { onOpenDetail(e.sourceId, e.vodId) }
        .padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        MediaPoster(e.vodPic, e.vodName, Modifier.width(60.dp), dev.yingzhou.app.data.MediaBadges.of(e.vodName))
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
                    Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.outlineVariant)) {
                        Spacer(Modifier.fillMaxWidth(fraction).height(3.dp).background(MaterialTheme.colorScheme.primary))
                    }
                }
            }
        }
        if (e.positionMs > 0) MediaAction(dev.yingzhou.app.ui.appGlyph("play-circle"), "续播 ${e.vodName}",
            tint = MaterialTheme.colorScheme.primary) { onResumePlay(e.sourceId, e.vodId) }
        // 移除收进菜单：旧版 ✕ 与续播并排，误触即删记录。
        HistoryActions(e, onResumePlay, onRemove, overlay = false)
    }
}

@Composable
private fun HistoryGridItem(
    e: LibraryStore.HistoryEntry,
    onOpenDetail: (String, String) -> Unit,
    onResumePlay: (String, String) -> Unit,
    onRemove: (String, String) -> Unit,
) {
    val fraction = if (e.durationMs > 0) (e.positionMs.toFloat() / e.durationMs).coerceIn(0f, 1f) else 0f
    Column(Modifier.fillMaxWidth().clickable { onOpenDetail(e.sourceId, e.vodId) }) {
        Box {
            MediaPoster(e.vodPic, e.vodName, Modifier.fillMaxWidth(), dev.yingzhou.app.data.MediaBadges.of(e.vodName))
            HistoryActions(e, onResumePlay, onRemove, Modifier.align(Alignment.TopEnd))
        }
        Text(e.vodName, Modifier.fillMaxWidth().padding(top = 8.dp),
            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface,
            minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(e.episodeName.ifBlank { e.vodRemarks }, Modifier.fillMaxWidth().heightIn(min = 32.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (e.positionMs > 0 && e.durationMs > 0) {
            Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.outlineVariant)) {
                Spacer(Modifier.fillMaxWidth(fraction).height(3.dp).background(MaterialTheme.colorScheme.primary))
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
    Box(if (overlay) modifier.background(Color.Black.copy(alpha = .58f), RoundedCornerShape(10.dp))
        else modifier) {
        MediaAction(dev.yingzhou.app.ui.appGlyph("more"), "更多操作：${e.vodName}",
            tint = if (overlay) Color.White else MaterialTheme.colorScheme.onSurfaceVariant) { expanded = true }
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
        LazyColumn(Modifier.fillMaxSize().background(mediaReadingColor()),
            verticalArrangement = Arrangement.spacedBy(0.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp,
                bottom = 16.dp + LocalBottomBarClearance.current)) {
            items(favorites, key = { "${it.sourceId.length}:${it.sourceId}${it.vodId}" }) { f ->
                FavoriteRow(f, onOpenDetail, onRemove)
                MediaDivider(Modifier.padding(start = 72.dp))
            }
        }
    } else {
        LazyVerticalGrid(
            columns = GridCells.Fixed(layout.columns), modifier = Modifier.fillMaxSize().background(mediaReadingColor()),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp,
                bottom = 16.dp + LocalBottomBarClearance.current),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(favorites, key = { "${it.sourceId.length}:${it.sourceId}${it.vodId}" }) { f ->
                FavoriteGridItem(f, onOpenDetail, onRemove)
            }
        }
    }
}

@Composable
private fun FavoriteRow(
    f: LibraryStore.FavoriteEntry,
    onOpenDetail: (String, String) -> Unit,
    onRemove: (String, String) -> Unit,
) {
    Row(Modifier.fillMaxWidth().clickable { onOpenDetail(f.sourceId, f.vodId) }
        .padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        MediaPoster(f.vodPic, f.vodName, Modifier.width(60.dp), dev.yingzhou.app.data.MediaBadges.of(f.vodName))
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
    f: LibraryStore.FavoriteEntry,
    onOpenDetail: (String, String) -> Unit,
    onRemove: (String, String) -> Unit,
) {
    Column(Modifier.fillMaxWidth().clickable { onOpenDetail(f.sourceId, f.vodId) }) {
        Box {
            MediaPoster(f.vodPic, f.vodName, Modifier.fillMaxWidth(), dev.yingzhou.app.data.MediaBadges.of(f.vodName))
            FavoriteActions(f, onRemove, Modifier.align(Alignment.TopEnd))
        }
        Text(f.vodName, Modifier.fillMaxWidth().padding(top = 8.dp),
            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface,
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
    Box(modifier.background(Color.Black.copy(alpha = .58f), RoundedCornerShape(10.dp))) {
        MediaAction(dev.yingzhou.app.ui.appGlyph("more"), "更多操作：${f.vodName}",
            tint = Color.White) { expanded = true }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text("取消收藏") },
                onClick = { expanded = false; onRemove(f.sourceId, f.vodId) })
        }
    }
}

@Composable
private fun LibraryEmpty(icon: ImageVector, title: String, hint: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .55f)),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

@Composable
private fun MineBody(onOpenSettings: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text("映舟", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
        Row(Modifier.fillMaxWidth().clickable(onClick = onOpenSettings).heightIn(min = 56.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(dev.yingzhou.app.ui.appGlyph("settings"), null, Modifier.size(22.dp))
            Text("数据源与设置", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Icon(dev.yingzhou.app.ui.appGlyph("chevron"), null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        MediaDivider()
        Text("历史、收藏与续播进度只保存在本机。不同来源的同名影片分别记录。",
            Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
