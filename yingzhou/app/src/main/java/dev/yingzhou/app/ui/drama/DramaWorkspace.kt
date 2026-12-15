package dev.yingzhou.app.ui.drama

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.Vod

internal val Stage = Color(0xff101115)
internal val Spark = Color(0xffff826e)
internal val Pearl = Color(0xffd1d2d9)
internal val Slate = Color(0xff202127)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DramaWorkspace(onExit: () -> Unit) {
    val local by AppGraph.content.local.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val catalog = remember { DramaCatalog(context, scope) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var sources by remember { mutableStateOf(false) }
    // Keep navigation and scroll state above the mutually exclusive list/player branches.
    // A rescan can replace or remove a source without going through the sheet.
    val site = catalog.site
    var detail by remember(site) { mutableStateOf<Vod?>(null) }
    var clean by remember(site) { mutableStateOf(false) }
    var search by remember(site) { mutableStateOf(false) }
    val browsing = remember(site) { DramaBrowseState() }
    val theater = remember(site, catalog.epoch) { DramaPosition() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) catalog.import(uri)
    }
    LaunchedEffect(local.loaded, local.entries) { if (local.loaded) catalog.scan(local.entries) }
    DisposableEffect(catalog) { onDispose { catalog.close() } }
    val entry = detail
    val playing = entry != null || tab == 0 && site != null && catalog.feed.cards.isNotEmpty()
    val exitDetail = { detail = null; clean = false }
    fun navigate(index: Int) {
        if (index == 3) { onExit(); return }
        clean = false; detail = null; tab = index
    }
    BackHandler {
        when {
            clean -> clean = false
            entry != null -> exitDetail()
            search -> search = false
            tab != 0 -> navigate(0)
            else -> onExit()
        }
    }
    val scheme = remember { darkColorScheme(primary = Spark, onPrimary = Color(0xff33110c),
        primaryContainer = Color(0xff623129), onPrimaryContainer = Color(0xffffe0d9), background = Stage,
        surface = Stage, surfaceContainer = Slate, surfaceContainerHigh = Slate, surfaceVariant = Slate,
        onSurface = Color.White, onBackground = Color.White, onSurfaceVariant = Pearl, outlineVariant = Color(0xff3c3d45)) }
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(dev.yingzhou.app.ui.appearance.LocalWallpaperActive provides false) {
            Surface(Modifier.fillMaxSize(), color = Stage, contentColor = Color.White) {
                Box(Modifier.fillMaxSize()) {
                    val contentInset = if (playing) 0.dp else dev.yingzhou.app.ui.bottomBarClearance()
                    Box(Modifier.fillMaxSize().padding(bottom = contentInset)) {
                        when {
                            site == null -> DramaBlank(catalog.scanning, if (catalog.scanning) "正在读取短剧源" else "从红果短剧开始",
                                local.error.ifBlank { "选择已导入的红果短剧源，或从手机导入 .py 文件。" },
                                "选择短剧源", { sources = true })
                            playing -> key(site.key) { DramaStage(catalog, site, entry, clean,
                                onClean = { clean = it }, onSeries = { detail = it }, onBack = if (entry == null) onExit else exitDetail,
                                onSites = { sources = true }, onSearch = { tab = 1; search = true }) }
                            tab == 0 -> DramaRecommendationEmpty(catalog, site, clean,
                                onClean = { clean = it }, onSites = { sources = true },
                                onSearch = { tab = 1; search = true })
                            else -> key(site, tab) { DramaBrowse(catalog, site, tab == 2, search, browsing, theater,
                                { search = it }, { sources = true }, { detail = it }, { navigate(1) }) }
                        }
                    }
                    if (entry == null && !clean) dev.yingzhou.app.ui.GlassBottomBar(tab, ::navigate,
                        Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
                        style = dev.yingzhou.app.ui.LocalThemeNavigation.current, drama = true)
                }
            }
            if (sources) ModalBottomSheet(onDismissRequest = { sources = false }, containerColor = Slate) {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp).navigationBarsPadding(),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
                    item {
                        Text("短剧来源", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("只导入你信任的脚本。专区使用独立来源，首页站点保持原样。", Modifier.padding(vertical = 12.dp),
                            color = Pearl, style = MaterialTheme.typography.bodyMedium)
                    }
                    items(catalog.sites, key = { it.key }) { candidate ->
                        Row(Modifier.fillMaxWidth().clickable {
                            sources = false
                            if (candidate != site) {
                                tab = 0
                                catalog.select(candidate)
                            }
                        }.padding(vertical = 15.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(dev.yingzhou.app.ui.appGlyph("film"), null, tint = Spark)
                            Text(candidate.record.name, Modifier.weight(1f).padding(horizontal = 12.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (candidate == site) Icon(dev.yingzhou.app.ui.appGlyph("check-circle"), "使用中", tint = Spark)
                        }
                    }
                    item {
                        if (catalog.note.isNotEmpty()) Text(catalog.note, Modifier.padding(vertical = 10.dp), color = Pearl)
                        Button({ picker.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !catalog.importing) {
                            Icon(dev.yingzhou.app.ui.appGlyph("add"), null); Text(if (catalog.importing) "导入中…" else "导入本地 PY")
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DramaBlank(busy: Boolean, title: String, note: String, label: String, action: () -> Unit,
    secondary: (() -> Unit)? = null) {
    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(26.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        if (busy) CircularProgressIndicator(Modifier.size(32.dp), color = Spark, strokeWidth = 2.dp)
        else Icon(dev.yingzhou.app.ui.appGlyph("film"), null, Modifier.size(48.dp), tint = Spark)
        Text(title, Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if (!busy) {
            Text(note, Modifier.padding(vertical = 12.dp), color = Pearl, style = MaterialTheme.typography.bodyMedium)
            Button(action) { Text(label) }
            if (secondary != null) TextButton(secondary) { Text("切换短剧源") }
        }
    }
}


@Composable
private fun DramaRecommendationEmpty(catalog: DramaCatalog, site: DramaSite, clean: Boolean,
    onClean: (Boolean) -> Unit, onSites: () -> Unit, onSearch: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Stage)) {
        val list = catalog.feed
        Column(Modifier.align(Alignment.Center).padding(horizontal = 30.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (list.busy) CircularProgressIndicator(Modifier.size(32.dp), color = Spark, strokeWidth = 2.dp)
            else Icon(dev.yingzhou.app.ui.appGlyph("film"), null, Modifier.size(42.dp), tint = Spark)
            Text(if (list.busy) "正在挑选短剧" else if (list.error.isNotBlank()) "推荐加载失败" else "暂时没有推荐",
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (!list.busy) {
                Text(list.error.ifBlank { "可以切换短剧源，或前往剧场挑选分类。" }, color = Pearl, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                TextButton(catalog::refreshFeed) { Text("重新加载") }
            }
        }
        DramaRecommendationTopBar(siteName = site.record.name, onRefresh = { catalog.refreshFeed() },
            onSites = onSites, onSearch = onSearch, onClean = onClean, clean = clean)
    }
}
