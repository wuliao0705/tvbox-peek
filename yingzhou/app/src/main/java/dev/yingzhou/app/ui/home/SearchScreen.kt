package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.text.style.TextOverflow
import dev.yingzhou.app.ui.medialist.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.ui.player.SourceSearchResult
import dev.yingzhou.app.ui.search.searchPageColor
import dev.yingzhou.app.ui.search.searchPanelColor

@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onOpenDetail: (Vod) -> Unit = {},
    vm: SearchViewModel = viewModel(),
    onOpenSourceResult: ((SourceSearchResult) -> Unit)? = null,
    onStartResults: (() -> Unit)? = null,
) {
    val state by vm.state.collectAsState()
    val form by vm.form.collectAsState()
    val recent by vm.recent.collectAsState()
    val showResults by vm.showResults.collectAsState()
    val catalogLoading by vm.catalogLoading.collectAsState()
    val catalogError by vm.catalogError.collectAsState()
    var clearConfirm by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    // Old call sites still get two mutually exclusive pages; navigation hosts use two routes.
    if (onStartResults == null && showResults) {
        SearchResultsScreen(vm, onBack = {}, onOpenDetail = onOpenDetail, onOpenSourceResult = onOpenSourceResult)
        return
    }
    val submit: (String) -> Unit = { word ->
        vm.updateForm(form.copy(keyword = word))
        if (vm.submitSearch()) { focus.clearFocus(); onStartResults?.invoke() }
    }
    val back = { vm.cancelSearch(); onBack() }
    BackHandler(onBack = back)
    val ready = !catalogLoading && catalogError == null
    Scaffold(containerColor = Color.Transparent, topBar = { MediaTopBar("多源搜索", back) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()
            .background(searchPageColor(wallpaperThrough = true)),
            contentPadding = PaddingValues(bottom = 16.dp)) {
            item {
                PlayerSearchForm(state.sources, form, vm::updateForm, onSubmit = { submit(form.keyword) },
                    onRefresh = vm::refreshSources, enabled = ready, wallpaperThrough = true)
                if (catalogLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
                catalogError?.let { error ->
                    Row(Modifier.fillMaxWidth().background(searchPanelColor(wallpaperThrough = true))
                        .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(error, Modifier.weight(1f), color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = vm::refreshSources, modifier = Modifier.heightIn(min = 48.dp)) { Text("重试") }
                    }
                }
            }
            if (recent.isNotEmpty()) {
                item {
                    MediaDivider(Modifier.padding(horizontal = 16.dp))
                    Row(Modifier.fillMaxWidth().background(searchPanelColor(wallpaperThrough = true))
                        .padding(start = 16.dp, end = 4.dp, top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("搜索历史", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                        MediaAction(dev.yingzhou.app.ui.appGlyph("delete"), "清空搜索历史") { clearConfirm = true }
                    }
                }
                items(recent, key = { it }) { word ->
                    Row(Modifier.fillMaxWidth().background(searchPanelColor(wallpaperThrough = true))
                        .clickable(enabled = ready) { submit(word) }
                        .padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(dev.yingzhou.app.ui.appGlyph("history"), null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(word, Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        MediaAction(dev.yingzhou.app.ui.appGlyph("close"), "删除搜索记录 $word") { vm.history.remove(word) }
                    }
                }
            }
        }
    }
    if (clearConfirm) AlertDialog(onDismissRequest = { clearConfirm = false },
        title = { Text("清空搜索历史？") }, text = { Text("将删除此设备保存的全部搜索关键词。") },
        confirmButton = { TextButton(onClick = { vm.history.clear(); clearConfirm = false }) { Text("清空") } },
        dismissButton = { TextButton(onClick = { clearConfirm = false }) { Text("取消") } })
}
