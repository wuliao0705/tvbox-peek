package dev.yingzhou.app.ui.library

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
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
import dev.yingzhou.app.data.ContinueWatchingRules
import dev.yingzhou.app.data.LibraryStore
import dev.yingzhou.app.ui.LocalBottomBarClearance
import dev.yingzhou.app.ui.YzIconButton
import dev.yingzhou.app.ui.YzRadius
import dev.yingzhou.app.ui.YzSpace
import dev.yingzhou.app.ui.YzWakeMark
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
    return this
        .shadow(8.dp, shape, clip = false,
            ambientColor = c.primary.copy(alpha = .18f),
            spotColor = c.primary.copy(alpha = .13f))
        .clip(shape)
        .background(Brush.linearGradient(listOf(
            c.primaryContainer.copy(alpha = .34f),
            c.surfaceContainerHigh.copy(alpha = .92f),
            c.surfaceContainerLow.copy(alpha = .96f))))
        .border(1.dp, Brush.linearGradient(listOf(
            c.primary.copy(alpha = .34f),
            c.outlineVariant.copy(alpha = .16f),
            c.tertiary.copy(alpha = .24f))), shape)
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

/**
 * 片库页签：只有历史 / 收藏有入口（首页 onOpenHistory/onOpenFavorites）。
 * R7：旧 LIBRARY（片库合并页）与 MINE（我的）从未被任何路由构造，
 * 已删枚举值与对应分支/MineBody，避免不可达页签冒充功能；零引用已核实。
 */
enum class LibraryTab { HISTORY, FAVORITES }

@Composable
fun LibraryScreen(
    tab: LibraryTab,
    onOpenDetail: (sourceId: String, vodId: String) -> Unit,
    onResumePlay: (sourceId: String, vodId: String) -> Unit,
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
    var clearPending by remember { mutableStateOf(false) }
    if (clearPending) AlertDialog(onDismissRequest = { clearPending = false },
        title = { Text(if (tab == LibraryTab.HISTORY) "清空观看历史？" else "清空收藏？") },
        text = { Text("本次将移除当前列表中的本机记录。") },
        confirmButton = { TextButton(onClick = {
            if (tab == LibraryTab.HISTORY) vm.clearHistory() else vm.clearFavorites()
            clearPending = false
        }) { Text("清空") } },
        dismissButton = { TextButton(onClick = { clearPending = false }) { Text("取消") } })

    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val count = when (tab) {
        LibraryTab.HISTORY -> history.size
        LibraryTab.FAVORITES -> favorites.size
    }
    val title = when (tab) {
        LibraryTab.HISTORY -> "观看历史"
        LibraryTab.FAVORITES -> "收藏"
    }
    Scaffold(containerColor = Color.Transparent, topBar = {
        // 统一沉浸页头（与主页/推荐/设置同源）：氛围背景由根层提供，
        // 这里不再自绘光晕渐变；返回收进右侧玻璃胶囊，清空为玻璃圆钮。
        ZoneSubHeader(
            title = title,
            subtitle = when {
                count > 0 -> "共 $count 部 · 只保存在本机"
                tab == LibraryTab.HISTORY -> "看过的影片会留在这里"
                else -> "喜欢的作品会留在这里"
            },
            eyebrow = "片库",
            onBack = dispatcher?.let { ({ it.onBackPressed() }) },
        ) {
            if (count > 0) {
                YzIconButton("delete",
                    if (tab == LibraryTab.HISTORY) "清空观看历史" else "清空收藏",
                    onClick = { clearPending = true })
            }
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(Modifier.fillMaxWidth()
                .padding(start = YzSpace.page, end = YzSpace.page, top = 8.dp, bottom = 2.dp)
                .clip(LibBowSmall)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .55f))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .35f), LibBowSmall)
                .padding(start = 14.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("每行项数", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (tab == LibraryTab.HISTORY) MediaLayoutPicker(historyLayout, setHistoryLayout)
                else MediaLayoutPicker(favoritesLayout, setFavoritesLayout)
            }
            when (tab) {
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
        // 历史按日期分组（学 xiugou-tv 历史页，只学思路）：500 条平铺找不到
        // 「昨晚看的那部」，分组头给时间锚点；网格形态保持海报墙不插头。
        val now = System.currentTimeMillis()
        val grouped = history.groupBy { historyDateGroup(it.updatedAt, now) }
        LazyColumn(Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(start = YzSpace.page, end = YzSpace.page, top = 8.dp, bottom = 24.dp + LocalBottomBarClearance.current)) {
            var runningIndex = 0
            for ((group, entries) in grouped) {
                item(key = "history-group:$group", contentType = "history-group") {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)) {
                        YzWakeMark(height = 14.dp)
                        Text(group, style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${entries.size} 部",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                .copy(alpha = .75f))
                    }
                }
                val base = runningIndex
                itemsIndexed(entries, key = { _, it -> "${it.sourceId.length}:${it.sourceId}${it.vodId}" }) { index, e ->
                    Box(Modifier.animateItem()) {
                        HistoryRow(e, base + index, onOpenDetail, onResumePlay, onRemove)
                    }
                }
                runningIndex += entries.size
            }
        }
    } else {
        LazyVerticalGrid(columns = GridCells.Fixed(layout.columns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = YzSpace.page, end = YzSpace.page, top = 8.dp, bottom = 24.dp + LocalBottomBarClearance.current),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(history, key = { _, it -> "${it.sourceId.length}:${it.sourceId}${it.vodId}" }) { index, e ->
                Box(Modifier.animateItem()) { HistoryGridItem(e, index, layout.columns, onOpenDetail, onResumePlay, onRemove) }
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
    val fraction = ContinueWatchingRules.fraction(e.positionMs, e.durationMs)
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
                // 剩余量决定点不点续播（Netflix/Jellyfin 口径）；时长未知不编剩余。
                val progressLabel = ContinueWatchingRules.remainingLabel(e.positionMs, e.durationMs)
                    ?.let { "$it · $time / ${playbackTime(e.durationMs)}" } ?: "已看至 $time"
                Text(progressLabel,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (e.durationMs > 0) {
                    Spacer(Modifier.height(4.dp))
                    LibProgress(fraction)
                }
            }
        }
        // 按键层级：移除收进「…」次级菜单，续播是唯一主行动——
        // 渐变船头药丸贴右缘拇指热区，带文字不用猜图标。
        HistoryActions(e, onRemove, overlay = false)
        if (ContinueWatchingRules.canResume(e.positionMs, e.durationMs)) LibResumePill(e.vodName) { onResumePlay(e.sourceId, e.vodId) }
    }
}

@Composable
private fun HistoryGridItem(
    e: LibraryStore.HistoryEntry, index: Int, columns: Int,
    onOpenDetail: (String, String) -> Unit,
    onResumePlay: (String, String) -> Unit,
    onRemove: (String, String) -> Unit,
) {
    val fraction = ContinueWatchingRules.fraction(e.positionMs, e.durationMs)
    // 奇数列下沉 16dp 错落，网格不再横平竖直。
    Column(Modifier.fillMaxWidth()
        .padding(top = if (columns > 1 && index % columns == 1) 10.dp else 0.dp)
        .libBowCard(mirror = index % 2 == 1)
        .clickable { onOpenDetail(e.sourceId, e.vodId) }.padding(8.dp)) {
        Box {
            MediaPoster(e.vodPic, e.vodName, Modifier.fillMaxWidth(), dev.yingzhou.app.data.MediaBadges.of(e.vodName))
            LibIndexBadge(index, Modifier.align(Alignment.TopStart).padding(5.dp))
            HistoryActions(e, onRemove, Modifier.align(Alignment.TopEnd).padding(2.dp))
            if (ContinueWatchingRules.canResume(e.positionMs, e.durationMs)) LibResumePill(e.vodName,
                Modifier.align(Alignment.BottomEnd).padding(6.dp)) {
                onResumePlay(e.sourceId, e.vodId)
            }
        }
        Text(e.vodName, Modifier.fillMaxWidth().padding(top = 6.dp),
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface,
            minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(e.episodeName.ifBlank { e.vodRemarks }, Modifier.fillMaxWidth().heightIn(min = 32.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (e.positionMs > 0 && e.durationMs > 0) {
            LibProgress(fraction)
        }
        if (e.positionMs > 0) Text(
            ContinueWatchingRules.remainingLabel(e.positionMs, e.durationMs)
                ?: "已看至 ${playbackTime(e.positionMs)}",
            Modifier.fillMaxWidth().padding(top = 4.dp), style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun HistoryActions(
    e: LibraryStore.HistoryEntry,
    onRemove: (String, String) -> Unit,
    modifier: Modifier = Modifier,
    overlay: Boolean = true,
) {
    var expanded by remember(e.sourceId, e.vodId) { mutableStateOf(false) }
    Box(modifier) {
        LibMoreButton("更多操作：${e.vodName}", overlay) { expanded = true }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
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
                Box(Modifier.animateItem()) { FavoriteRow(f, index, onOpenDetail, onRemove) }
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
                Box(Modifier.animateItem()) { FavoriteGridItem(f, index, layout.columns, onOpenDetail, onRemove) }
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
    // 与列表行一致：心形直达取消收藏，不再绕一层「…」菜单。
    Box(modifier.size(48.dp)
        .semantics { contentDescription = "取消收藏 ${f.vodName}" }
        .clickable(role = Role.Button) { onRemove(f.sourceId, f.vodId) },
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(34.dp).clip(LibBowSmall)
            .background(MaterialTheme.colorScheme.inverseSurface.copy(alpha = .62f))
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = .45f), LibBowSmall),
            contentAlignment = Alignment.Center) {
            Icon(dev.yingzhou.app.ui.appGlyph("heart-filled"), null, Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun LibraryEmpty(icon: ImageVector, title: String, hint: String) {
    // 与音乐/HTML/短剧/设置同一空态（ZoneEmptyState），不再自绘光晕圆。
    ZoneEmptyState(title = title, hint = hint, icon = icon)
}

/** 续播主行动药丸：渐变船头形 + 播放图标 + 文字，48dp 触控高。 */
@Composable
private fun LibResumePill(name: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(modifier.heightIn(min = 48.dp)
        .shadow(6.dp, LibBowSmall, clip = false,
            ambientColor = c.primary.copy(alpha = .28f),
            spotColor = c.primary.copy(alpha = .20f))
        .clip(LibBowSmall)
        .background(dev.yingzhou.app.ui.yzSelectedBrush(c.primary))
        .border(1.dp, Color.White.copy(alpha = .28f), LibBowSmall)
        .semantics { contentDescription = "续播 $name" }
        .clickable(role = Role.Button, onClick = onClick)
        .padding(start = 12.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Icon(dev.yingzhou.app.ui.appGlyph("play"), null, Modifier.size(16.dp),
            tint = c.onPrimary)
        Text("续播", style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold, color = c.onPrimary, maxLines = 1)
    }
}

/** 观看进度：主色→三级色渐变填充 + 发丝轨道，全片库同式。 */
@Composable
private fun LibProgress(fraction: Float) {
    val c = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(YzRadius.chip))
        .background(c.outlineVariant.copy(alpha = .55f))) {
        if (fraction > 0f) Spacer(
            Modifier.fillMaxWidth(fraction).height(5.dp)
                .clip(RoundedCornerShape(YzRadius.chip))
                .background(Brush.horizontalGradient(listOf(c.primary, c.tertiary))))
    }
}


/**
 * 历史日期分组（纯函数便于单测）：按本地自然日差分今天/昨天/本周/本月/更早。
 * updatedAt 缺失（旧数据 0）或未来时间归「更早」不编造日期。
 */
internal fun historyDateGroup(updatedAt: Long, now: Long): String {
    if (updatedAt <= 0L || updatedAt > now) return "更早"
    fun dayStart(ms: Long): Long {
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = ms
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }
    val days = ((dayStart(now) - dayStart(updatedAt) + 43_200_000L) / 86_400_000L).toInt()
    return when {
        days <= 0 -> "今天"
        days == 1 -> "昨天"
        days < 7 -> "本周"
        days < 30 -> "本月"
        else -> "更早"
    }
}
