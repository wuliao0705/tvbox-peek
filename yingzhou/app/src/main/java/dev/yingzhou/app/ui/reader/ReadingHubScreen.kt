package dev.yingzhou.app.ui.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.SvgIcon
import dev.yingzhou.app.ui.home.VodCard
import dev.yingzhou.app.ui.player.SourceSearchResult

/** A native Python novel catalog today; a future book-source adapter can feed the same screen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReadingHubScreen(vm: ReadingHubViewModel, onOpen: (SourceSearchResult) -> Unit,
    onManage: () -> Unit, revision: Any? = Unit) {
    val state by vm.state.collectAsState()
    var picking by remember { mutableStateOf(false) }
    LaunchedEffect(revision) { vm.refreshSources() }
    if (picking) ModalBottomSheet(onDismissRequest = { picking = false }) {
        Text("小说源", Modifier.padding(horizontal = 20.dp, vertical = 12.dp), style = MaterialTheme.typography.titleMedium)
        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp),
            contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(state.sources, key = { it.id }) { source ->
                Surface(onClick = { picking = false; vm.select(source) }, shape = MaterialTheme.shapes.medium,
                    color = if (state.selected?.id == source.id) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(source.name, style = MaterialTheme.typography.bodyMedium)
                        Text(source.groupName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        TextButton(onClick = { picking = false; onManage() }, Modifier.padding(horizontal = 12.dp)) { Text("管理小说源") }
        Spacer(Modifier.navigationBarsPadding().height(12.dp))
    }
    Scaffold(containerColor = androidx.compose.ui.graphics.Color.Transparent,
        topBar = { TopAppBar(title = { Column {
            Text("阅读", style = MaterialTheme.typography.titleLarge)
            Text(state.selected?.name ?: "专属小说书库", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } }, colors = TopAppBarDefaults.topAppBarColors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
            actions = {
                IconButton(onClick = { if (state.sources.isEmpty()) onManage() else picking = true }) { SvgIcon("book", "切换小说源") }
                IconButton(onClick = { vm.refreshSources(force = true) }) { SvgIcon("refresh", "刷新书库") }
            }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.classes.isNotEmpty()) LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(state.classes, key = { it.typeId }) { category ->
                    FilterChip(state.category == category.typeId, { vm.category(category.typeId) },
                        label = { Text(category.typeName, style = MaterialTheme.typography.labelMedium) })
                }
            }
            if (!state.loaded || state.loading) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(26.dp))
            } else if (state.sources.isEmpty()) Column(Modifier.weight(1f).fillMaxWidth().padding(28.dp),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                SvgIcon("book", null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(12.dp)); Text("导入小说源，开启阅读", style = MaterialTheme.typography.titleMedium)
                Text("纯小说 Python 源自动归入这里；聚合站仍在首页浏览。", Modifier.padding(vertical = 10.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = onManage) { Text("导入或管理源") }
            } else {
                if (state.error.isNotBlank()) Text(state.error, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
                LazyVerticalGrid(GridCells.Fixed(3), Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp,
                        bottom = 12.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current), horizontalArrangement = Arrangement.spacedBy(9.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(state.books, key = { it.vodId }) { book -> VodCard(book, onClick = { vm.target(book)?.let(onOpen) }) }
                    if (state.books.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                        Text("当前分类暂无书目，可以切换分类或小说源。", style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(16.dp))
                    }
                    if (state.hasMore) item(span = { GridItemSpan(maxLineSpan) }) {
                        TextButton(onClick = vm::more, enabled = !state.loadingMore, modifier = Modifier.fillMaxWidth()) {
                            Text(if (state.loadingMore) "正在加载…" else "加载更多")
                        }
                    }
                }
            }
        }
    }
}
