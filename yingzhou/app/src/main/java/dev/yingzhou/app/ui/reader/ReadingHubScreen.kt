package dev.yingzhou.app.ui.reader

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
        Text("小说源", Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(state.sources, key = { it.id }) { source ->
                Surface(onClick = { picking = false; vm.select(source) }, shape = RoundedCornerShape(12.dp),
                    color = if (state.selected?.id == source.id) MaterialTheme.colorScheme.primaryContainer else Color.Transparent) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(source.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(source.groupName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        TextButton(onClick = { picking = false; onManage() }, Modifier.padding(horizontal = 8.dp)) { Text("管理小说源") }
        Spacer(Modifier.navigationBarsPadding().height(12.dp))
    }
    Scaffold(containerColor = androidx.compose.ui.graphics.Color.Transparent,
        topBar = { TopAppBar(title = { Column {
            Text("阅读", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(state.selected?.name ?: "专属小说书库", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } }, colors = TopAppBarDefaults.topAppBarColors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
            actions = {
                IconButton(onClick = { if (state.sources.isEmpty()) onManage() else picking = true }) { SvgIcon("book", "切换小说源") }
                IconButton(onClick = { vm.refreshSources(force = true) }) { SvgIcon("refresh", "刷新书库") }
            }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.classes.isNotEmpty()) LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.classes, key = { it.typeId }) { category ->
                    FilterChip(state.category == category.typeId, { vm.category(category.typeId) },
                        label = { Text(category.typeName, style = MaterialTheme.typography.labelMedium) })
                }
            }
            if (!state.loaded || state.loading) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(26.dp))
            } else if (state.sources.isEmpty()) Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 32.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                SvgIcon("book", null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp)); Text("导入小说源，开启阅读", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("纯小说 Python 源自动归入这里；聚合站仍在首页浏览。", Modifier.padding(top = 8.dp, bottom = 20.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                Button(onClick = onManage) { Text("导入或管理源") }
            } else {
                if (state.error.isNotBlank()) Text(state.error, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
                LazyVerticalGrid(GridCells.Fixed(3), Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp,
                        bottom = 16.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    items(state.books, key = { it.vodId }) { book -> VodCard(book, onClick = { vm.target(book)?.let(onOpen) }) }
                    if (state.books.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                        Text("当前分类暂无书目，可以切换分类或小说源。", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp))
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
