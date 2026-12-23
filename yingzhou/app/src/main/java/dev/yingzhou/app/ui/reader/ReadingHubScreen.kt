package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.ui.YzBottomSheet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.SvgIcon
import dev.yingzhou.app.ui.home.VodCard
import dev.yingzhou.app.ui.player.SourceSearchResult
import dev.yingzhou.app.ui.EmptyBlock
import dev.yingzhou.app.ui.InlineEmptyState
import dev.yingzhou.app.ui.LoadingBlock
import androidx.compose.foundation.interaction.MutableInteractionSource
import dev.yingzhou.app.ui.yzPressScale

/** A native Python novel catalog today; a future book-source adapter can feed the same screen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReadingHubScreen(vm: ReadingHubViewModel, onOpen: (SourceSearchResult) -> Unit,
    onManage: () -> Unit, revision: Any? = Unit) {
    val state by vm.state.collectAsState()
    var picking by remember { mutableStateOf(false) }
    LaunchedEffect(revision) { vm.refreshSources() }
    if (picking) YzBottomSheet(onDismissRequest = { picking = false }) {
        Text("小说源", Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(state.sources, key = { it.id }) { source ->
                val interaction = remember { MutableInteractionSource() }
                val current = state.selected?.id == source.id
                Surface(onClick = { picking = false; vm.select(source) },
                    interactionSource = interaction,
                    modifier = Modifier.yzPressScale(interaction, .985f),
                    shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card),
                    color = if (current) MaterialTheme.colorScheme.primary else Color.Transparent) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(source.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = if (current) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                            Text(source.groupName, style = MaterialTheme.typography.labelSmall,
                                color = if (current) MaterialTheme.colorScheme.onPrimary.copy(alpha = .85f) else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (current) Text("✓", style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimary)
                    }
                }
            }
        }
        TextButton(onClick = { picking = false; onManage() },
            Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp)) { Text("管理小说源") }
        Spacer(Modifier.navigationBarsPadding().height(12.dp))
    }
    Scaffold(containerColor = androidx.compose.ui.graphics.Color.Transparent,
        topBar = { TopAppBar(title = { Column {
            Text("阅读", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(state.selected?.name ?: "专属小说书库", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } }, colors = TopAppBarDefaults.topAppBarColors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
            actions = {
                val sourceInteraction = remember { MutableInteractionSource() }
                IconButton(onClick = { if (state.sources.isEmpty()) onManage() else picking = true },
                    interactionSource = sourceInteraction,
                    modifier = Modifier.size(48.dp).yzPressScale(sourceInteraction, .9f)) { SvgIcon("book", "切换小说源") }
                val refreshInteraction = remember { MutableInteractionSource() }
                IconButton(onClick = { vm.refreshSources(force = true) },
                    interactionSource = refreshInteraction,
                    modifier = Modifier.size(48.dp).yzPressScale(refreshInteraction, .9f)) { SvgIcon("refresh", "刷新书库") }
            }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.classes.isNotEmpty()) LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.classes, key = { it.typeId }) { category ->
                    ReaderChoiceChip(category.typeName,
                        selected = state.category == category.typeId,
                        onClick = { vm.category(category.typeId) })
                }
            }
            if (!state.loaded || state.loading) {
                LoadingBlock("正在读取书库…", Modifier.weight(1f))
            } else if (state.sources.isEmpty()) {
                EmptyBlock("导入小说源，开启阅读", "纯小说 Python 源自动归入这里；聚合站仍在首页浏览。",
                    icon = dev.yingzhou.app.ui.appGlyph("book"), modifier = Modifier.weight(1f),
                    actionLabel = "导入或管理源", onAction = onManage)
            } else {
                if (state.error.isNotBlank()) Surface(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card)) {
                    Text(state.error, Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        style = MaterialTheme.typography.bodyMedium)
                }
                LazyVerticalGrid(GridCells.Adaptive(minSize = shelfGridMinCellDp(LocalDensity.current.fontScale).dp), Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp,
                        bottom = 16.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    items(state.books, key = { it.vodId }) { book -> VodCard(book, onClick = { vm.target(book)?.let(onOpen) }) }
                    if (state.books.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                        InlineEmptyState(
                            "当前分类暂无书目", "切换上方分类，或换一个小说源看看。",
                            icon = dev.yingzhou.app.ui.appGlyph("book"),
                            modifier = Modifier.padding(vertical = 16.dp))
                    }
                    if (state.hasMore) item(span = { GridItemSpan(maxLineSpan) }) {
                        val moreInteraction = remember { MutableInteractionSource() }
                        TextButton(onClick = vm::more, enabled = !state.loadingMore,
                            interactionSource = moreInteraction,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .yzPressScale(moreInteraction, .985f)) {
                            Text(if (state.loadingMore) "正在加载…" else "加载更多")
                        }
                    }
                }
            }
        }
    }
}
