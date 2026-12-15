package dev.yingzhou.app.ui.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import dev.yingzhou.app.ui.GlassBottomBar
import dev.yingzhou.app.ui.appearance.AppearanceStore
import dev.yingzhou.app.reader.legado.LegadoStore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.reader.ReadingSourcePreferences
import dev.yingzhou.app.reader.bookshelf.ReadingShelfStore
import dev.yingzhou.app.ui.player.SourceSearchResult
import kotlinx.coroutines.launch

/** A dedicated reading workspace: its own navigation replaces the app's root bar. */
@Composable
fun ReadingWorkspaceScreen(vm: ReadingHubViewModel, onExit: () -> Unit,
    onOpen: (SourceSearchResult, Int, Int) -> Unit, onInterfaces: () -> Unit, revision: Any? = Unit) {
    val context = LocalContext.current.applicationContext
    val sources = remember(context) { ReadingSourcePreferences.get(context) }
    val scope = rememberCoroutineScope()
    var selectionError by remember { mutableStateOf("") }
    val settings by sources.state.collectAsState()
    val shelf = remember(context) { ReadingShelfStore.get(context) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val navigation: ReadingWorkspaceViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    var detail by navigation::detail
    var detailSource by navigation::sourceName
    var autoRead by navigation::resumeRequested
    val state by vm.state.collectAsState()
    LaunchedEffect(settings) { vm.configure(settings) }
    val ruleVersion by LegadoStore.revision.collectAsState()
    val navigationStyle = dev.yingzhou.app.ui.LocalThemeNavigation.current
    val barClearance = dev.yingzhou.app.ui.bottomBarClearance()
    LaunchedEffect(revision, ruleVersion) { vm.refreshSources() }
    BackHandler { when { detail != null -> detail = null; tab != 0 -> tab = 0; else -> onExit() } }
    val showDetail: (SourceSearchResult, String) -> Unit = { book, name ->
        autoRead = false
        detailSource = name
        detail = book
    }
    val chooseSource: (dev.yingzhou.app.ui.player.SearchSource) -> Unit = { source ->
        vm.select(source)
        scope.launch {
            try { sources.select(source.id) }
            catch (_: Exception) { selectionError = "书源选择保存失败，当前浏览可继续；重新进入后可再选择。" }
        }
    }
    if (selectionError.isNotBlank()) AlertDialog(onDismissRequest = { selectionError = "" },
        text = { Text(selectionError) }, confirmButton = { TextButton(onClick = { selectionError = "" }) { Text("确定") } })
    Surface(Modifier.fillMaxSize(), color = Color.Transparent) {
        val book = detail
        if (book != null) ReadingBookDetailScreen(book, detailSource, shelf,
            onBack = { autoRead = false; detail = null }, onRead = { result, group, index ->
                autoRead = false
                onOpen(result, group, index)
            }, autoRead = autoRead, onResumeConsumed = { autoRead = false })
        else Scaffold(containerColor = Color.Transparent,
            bottomBar = {
                GlassBottomBar(tab, { index -> tab = index },
                    Modifier.navigationBarsPadding(), navigationStyle, reading = true)
            }) { padding ->
            Box(Modifier.fillMaxSize().padding(bottom = barClearance).consumeWindowInsets(PaddingValues(bottom = barClearance))) {
                when (tab) {
                    0 -> ReadingBookshelfScreen(shelf, onExit, onDiscover = { tab = 1 }, onBook = { saved ->
                        showDetail(SourceSearchResult(saved.vod, saved.origin), saved.sourceName)
                    }, onRead = { saved ->
                        showDetail(SourceSearchResult(saved.vod, saved.origin), saved.sourceName)
                        autoRead = saved.lastReadAt > 0L && saved.chapterToken.isNotBlank()
                    })
                    1, 2 -> ReadingDiscoveryScreen(vm, settings, onExit, onSources = { tab = 3 }, onSelect = chooseSource,
                        onBook = { result -> showDetail(result, state.selected?.name.orEmpty()) },
                        initialSearching = tab == 2, onSpace = { tab = 4 })
                    3 -> ReadingSourcesScreen(vm, sources, onExit, onInterfaces, onDiscover = { source ->
                        chooseSource(source); tab = 1
                    })
                    else -> ReadingSpaceScreen(vm, shelf, onExit, onSources = { tab = 3 },
                        onDiscover = { tab = 1 })
                }
            }
        }
    }
}
