package dev.yingzhou.app.ui.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import dev.yingzhou.app.ui.GlassBottomBar
import dev.yingzhou.app.reader.legado.LegadoStore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import dev.yingzhou.app.reader.ReadingSourcePreferences
import dev.yingzhou.app.reader.bookshelf.ReadingShelfStore
import dev.yingzhou.app.ui.player.SourceSearchResult
import kotlinx.coroutines.launch

/**
 * A dedicated reading workspace: its own navigation replaces the app's root bar.
 * R7 标注保留：当前无挂载入口（阅读底栏走 Archive，见 AppNavigation），
 * 本文件与子页保留待内嵌阅读恢复时重新挂载，勿当已接入功能对外宣称。
 */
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
    // Bottom bar: 书架/发现/书源 + 返回主页 (index 3 exits, never a page).
    // 搜索不在底栏：点搜索打开独立搜索界面（searchOpen，无底栏，返回才回原页）。
    val currentTab = if (tab in 0..2) tab else 0
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    val closeSearch: () -> Unit = { searchOpen = false; vm.clearSearch() }
    val navigation: ReadingWorkspaceViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    var detail by navigation::detail
    var detailSource by navigation::sourceName
    var autoRead by navigation::resumeRequested
    val state by vm.state.collectAsState()
    LaunchedEffect(settings) { vm.configure(settings) }
    val ruleVersion by LegadoStore.revision.collectAsState()
    // 旧 prefs 停用迁移进 JSON 只在本次进入阅读区时跑一次：开关双写后若每次
    // revision 变化都拿旧 settings 快照迁移，刚启用的源会被旧 disabled 打回去。
    var legacyEnabledMigrated by rememberSaveable { mutableStateOf(false) }
    val navigationStyle = dev.yingzhou.app.ui.LocalThemeNavigation.current
    val barClearance = dev.yingzhou.app.ui.bottomBarClearance()
    LaunchedEffect(revision, ruleVersion) {
        // enabled 双轨双向对账：源 JSON 的 enabled 是真相，prefs disabled 镜像它。
        // 旧版只同步关不同步开：源曾停用后重导入启用版/编辑器改回 true，
        // 发现页过滤只认 prefs，源依然消失。非 Legado 源的 prefs 停用不受影响。
        runCatching {
            val records = LegadoStore.records().values
            val disabledNow = sources.state.value.disabled
            if (!legacyEnabledMigrated) {
                // 旧 prefs 停用先迁移进 JSON（任一侧说停用即停用），迁移后
                // revision 变化再走双向对账，避免把旧停用误同步成启用。
                legacyEnabledMigrated = true
                val legacyOff = records.filter { it.enabled && it.source.id in disabledNow }
                    .map { it.source.id }
                if (legacyOff.isNotEmpty()) LegadoStore.setEnabled(legacyOff, false)
            } else {
                val declaredOff = records.filter { !it.enabled }.map { it.source.id }
                val declaredOn = records.filter { it.enabled && it.source.id in disabledNow }
                    .map { it.source.id }
                if (declaredOff.isNotEmpty()) sources.setEnabled(declaredOff, false)
                if (declaredOn.isNotEmpty()) sources.setEnabled(declaredOn, true)
            }
        }
        vm.refreshSources()
    }
    BackHandler { when { detail != null -> detail = null; searchOpen -> closeSearch(); currentTab != 0 -> tab = 0; else -> onExit() } }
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
            }, autoRead = autoRead, onResumeConsumed = { autoRead = false },
            onChangedSource = { result, name -> detailSource = name; detail = result })
        // 独立搜索界面：整屏、无底部导航栏，返回关闭搜索回原页（发现列表由 clearSearch 还原）。
        else if (searchOpen) ReadingDiscoveryScreen(vm, settings, onExit,
            onSources = { closeSearch(); tab = 2 }, onSelect = chooseSource,
            onBook = { result -> showDetail(result, state.selected?.name.orEmpty()) },
            standaloneSearch = true, onCloseSearch = closeSearch)
        else Scaffold(
        // 顶部只垫一次：页头/TopAppBar 自带状态栏安全区，Scaffold 不再叠一层空区（哥哥 2026-12-26）。
        contentWindowInsets = WindowInsets(0, 0, 0, 0) // 底栏自带 navigationBarsPadding，Scaffold 顶/底都不再叠,containerColor = Color.Transparent,
            bottomBar = {
                GlassBottomBar(currentTab, { index -> if (index == 3) onExit() else tab = index },
                    Modifier.navigationBarsPadding(), navigationStyle, reading = true)
            }) { padding ->
            Box(Modifier.fillMaxSize().padding(bottom = barClearance).consumeWindowInsets(PaddingValues(bottom = barClearance))) {
                when (currentTab) {
                    0 -> ReadingBookshelfScreen(shelf, onExit, onDiscover = { tab = 1 },
                        onSearch = { searchOpen = true }, onBook = { saved ->
                        showDetail(SourceSearchResult(saved.vod, saved.origin), saved.sourceName)
                    }, onRead = { saved ->
                        showDetail(SourceSearchResult(saved.vod, saved.origin), saved.sourceName)
                        autoRead = saved.lastReadAt > 0L && saved.chapterToken.isNotBlank()
                    })
                    1 -> ReadingDiscoveryScreen(vm, settings, onExit, onSources = { tab = 2 }, onSelect = chooseSource,
                        onBook = { result -> showDetail(result, state.selected?.name.orEmpty()) },
                        onOpenSearch = { searchOpen = true })
                    else -> ReadingSourcesScreen(vm, sources, onExit, onInterfaces, onDiscover = { source ->
                        chooseSource(source); tab = 1
                    })
                }
            }
        }
    }
}
