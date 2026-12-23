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
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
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

/**
 * 优化55·路D 层级入场动效：页签切换横滑淡入、进详情舞台上推
 * 淡入，底栏不在此层内。方向在 key 首帧捕获；只动 graphicsLayer，
 * 不双组合舞台（不双播放器）、不改返回分层。
 */
@Composable
private fun Modifier.dramaZoneEnter(
    key: Any?, slideXDp: Int = 0, riseDp: Int = DRAMA_TAB_RISE_DP,
    durationMs: Int = DRAMA_TAB_ENTER_MS,
): Modifier {
    val slideX = remember(key) { slideXDp }
    val rise = remember(key) { riseDp }
    val progress = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { progress.animateTo(1f, tween(durationMs)) }
    return graphicsLayer {
        alpha = progress.value
        translationX = (1f - progress.value) * slideX * density
        translationY = (1f - progress.value) * rise * density
    }
}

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
    // 无内置源：一键导入自备 py（内容不限短剧，专区按导入内容自适应命名），一次导入常驻（私有目录+元数据，覆盖升级不丢）。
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
    var prevTabIndex by remember { mutableIntStateOf(tab) }
    val tabDirection = dramaTabMotionDirection(prevTabIndex, tab)
    LaunchedEffect(tab) { prevTabIndex = tab }
    val appearanceState by androidx.compose.runtime.remember(context) {
        dev.yingzhou.app.ui.appearance.AppearanceStore.get(context)
    }.state.collectAsState()
    // 短剧舞台保留暗底，但强调色覆盖主色系（开关/选中/底栏高亮跟随）。
    val scheme = remember(appearanceState.accent) { dev.yingzhou.app.ui.applyAccentColorScheme(
        darkColorScheme(primary = Spark, onPrimary = Color(0xff33110c),
        primaryContainer = Color(0xff623129), onPrimaryContainer = Color(0xffffe0d9), background = Stage,
        surface = Stage, surfaceContainer = Slate, surfaceContainerHigh = Slate, surfaceVariant = Slate,
        onSurface = Color.White, onBackground = Color.White, onSurfaceVariant = Pearl, outlineVariant = Color(0xff3c3d45)),
        appearanceState.accent, dark = true) }
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(dev.yingzhou.app.ui.appearance.LocalWallpaperActive provides false) {
            Surface(Modifier.fillMaxSize(), color = Stage, contentColor = Color.White) {
                // 全屏氛围底：与全 App 同一沉浸层（主题渐变+双光晕+底部暗角），
                // 只是底色/光色换短剧舞台的 Stage/Spark，播放/剧场/追剧共用。
                Box(Modifier.fillMaxSize()) {
                    dev.yingzhou.app.ui.YzImmersiveBackdrop(
                        base = Stage, glow = Spark,
                        secondaryGlow = Color(0xffff6b8a), dark = true,
                        modifier = Modifier.fillMaxSize())
                    val contentInset = if (playing) 0.dp else dev.yingzhou.app.ui.bottomBarClearance()
                    Box(Modifier.fillMaxSize().padding(bottom = contentInset)
                        .dramaZoneEnter(
                            when {
                                entry != null -> "stage-detail"
                                playing -> "stage-feed"
                                else -> "tab:$tab"
                            },
                            slideXDp = if (playing) 0
                                else tabDirection * DRAMA_TAB_SLIDE_DP,
                            riseDp = if (entry != null)
                                DRAMA_PUSH_RISE_DP else DRAMA_TAB_RISE_DP,
                            durationMs = if (entry != null)
                                DRAMA_PUSH_ENTER_MS else DRAMA_TAB_ENTER_MS)) {
                        when {
                            site == null -> DramaBlank(catalog.scanning,
                                if (catalog.scanning) "正在准备导入源" else "还没有导入源",
                                local.error.ifBlank { "专区不内置源。一键导入你的 .py 文件（短剧/影视/动漫等都行），导入一次常驻，覆盖升级不丢；专区按内容自适应命名，路线选择与起播优化照常。" },
                                if (catalog.importing) "导入中…" else "一键导入 PY",
                                { if (!catalog.importing) picker.launch(arrayOf("*/*")) },
                                secondary = { sources = true })
                            playing -> key(site.key) { DramaStage(catalog, site, entry, clean,
                                onClean = { clean = it }, onSeries = { vod ->
                                if (vod.isFolder) { detail = null; tab = 1; catalog.openFolder(vod) }
                                else detail = vod
                            }, onBack = if (entry == null) onExit else exitDetail,
                                onSites = { sources = true }, onSearch = { tab = 1; search = true }) }
                            tab == 0 -> DramaRecommendationEmpty(catalog, site, clean,
                                onClean = { clean = it }, onSites = { sources = true },
                                onSearch = { tab = 1; search = true })
                            else -> key(site, tab) { DramaBrowse(catalog, site, tab == 2, search, browsing, theater,
                                { search = it }, { sources = true }, { detail = it }, { navigate(1) },
                                onOpenFolder = { tab = 1 }) }
                        }
                    }
                    if (dramaBottomBarVisible(entry != null, clean))
                        dev.yingzhou.app.ui.GlassBottomBar(tab, ::navigate,
                        Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
                        style = dev.yingzhou.app.ui.LocalThemeNavigation.current, drama = true)
                }
            }
            if (sources) ModalBottomSheet(onDismissRequest = { sources = false }, containerColor = Slate, shape = dev.yingzhou.app.ui.YzShape.prowSheet) {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp).navigationBarsPadding(),
                    contentPadding = PaddingValues(start = dev.yingzhou.app.ui.YzSpace.page, end = dev.yingzhou.app.ui.YzSpace.page, bottom = 24.dp)) {
                    item {
                        Text("我的片库 · 导入源", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("专区不内置源，一键导入自备 py 一次常驻、覆盖升级不丢，只导入你信任的脚本。导入内容不限短剧，专区按源名与分类自适应命名；首页站点保持原样。", Modifier.padding(top = 6.dp, bottom = 8.dp),
                            color = Pearl, style = MaterialTheme.typography.bodyMedium)
                    }
                    // 我的片库骨架：当前源置顶，其余按内容类型分组（真实分类判定）。
                    val groupedSites = groupSourcesByKind(catalog.sites,
                        isCurrent = { it == site },
                        kindOf = { ImportZoneRules.classify(it.record.name, it.adapter,
                            emptyList()).kind })
                    groupedSites.forEach { (groupTitle, groupSites) ->
                        item(key = "site-group:$groupTitle") {
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(top = 10.dp, bottom = 2.dp)) {
                                dev.yingzhou.app.ui.YzWakeMark(height = 14.dp)
                                Text(groupTitle, style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold, color = Spark)
                                Text("${groupSites.size} 个源",
                                    style = MaterialTheme.typography.bodySmall, color = Pearl)
                            }
                        }
                        items(groupSites, key = { it.key }) { candidate ->
                        Row(Modifier.fillMaxWidth().heightIn(min = DRAMA_INNER_MIN_TOUCH_DP.dp).padding(vertical = 5.dp)
                            .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 9.dp, bottomEnd = 26.dp, bottomStart = 9.dp))
                            .background(if (candidate == site) Spark.copy(alpha = .13f)
                                else Color.White.copy(alpha = .05f))
                            .border(1.dp, if (candidate == site) Spark.copy(alpha = .45f)
                                else Color.White.copy(alpha = .08f), RoundedCornerShape(topStart = 26.dp, topEnd = 9.dp, bottomEnd = 26.dp, bottomStart = 9.dp))
                            .clickable {
                            sources = false
                            if (candidate != site) {
                                tab = 0
                                catalog.select(candidate)
                            }
                        }.padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(Modifier.size(40.dp).clip(RoundedCornerShape(topStart = 16.dp, topEnd = 5.dp, bottomEnd = 16.dp, bottomStart = 5.dp))
                                .background(Color.White.copy(alpha = .07f)),
                                contentAlignment = Alignment.Center) {
                                Icon(dev.yingzhou.app.ui.appGlyph("film"), null, Modifier.size(20.dp),
                                    tint = if (candidate == site) Spark else Pearl)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(candidate.record.name, style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (candidate == site) FontWeight.Medium else FontWeight.Normal,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(ImportZoneRules.sourceSubtitle(candidate.record.name, candidate.adapter),
                                    style = MaterialTheme.typography.bodySmall, color = Pearl)
                            }
                            // 内页重设53：使用中 = 实心 Spark 座 + ✓。
                            if (candidate == site) Box(
                                Modifier.size(32.dp).clip(RoundedCornerShape(
                                    topStart = 12.dp, topEnd = 4.dp,
                                    bottomEnd = 12.dp, bottomStart = 4.dp))
                                    .background(Spark),
                                contentAlignment = Alignment.Center) {
                                Icon(dev.yingzhou.app.ui.appGlyph("check"),
                                    "使用中", Modifier.size(18.dp),
                                    tint = Color(0xff33110c))
                            }
                        }
                        }
                    }
                    if (catalog.sites.isEmpty()) item {
                        Text("还没有导入源，导入 .py 后会出现在这里。",
                            Modifier.padding(vertical = 10.dp), color = Pearl,
                            style = MaterialTheme.typography.bodyMedium)
                    }
                    item {
                        if (catalog.note.isNotEmpty()) Text(catalog.note, Modifier.padding(vertical = 10.dp), color = Pearl)
                        dev.yingzhou.app.ui.YzPrimaryButton(
                            if (catalog.importing) "导入中…" else "一键导入 PY",
                            onClick = { picker.launch(arrayOf("*/*")) },
                            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                            enabled = !catalog.importing, icon = "add")
                    }
                }
            }
        }
    }
}

@Composable
internal fun DramaBlank(busy: Boolean, title: String, note: String, label: String, action: () -> Unit,
    secondary: (() -> Unit)? = null) {
    // 与全 App 同一空/载状态（深色舞台 scheme 下自动适配），不再自绘光晕圆。
    Box(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.Center) {
        dev.yingzhou.app.ui.appearance.ZoneEmptyState(
            title = title, hint = if (busy) "" else note,
            icon = dev.yingzhou.app.ui.appGlyph("film"),
            busy = busy, actionLabel = label, onAction = action,
            secondaryLabel = if (secondary != null) "切换导入源" else "",
            onSecondary = secondary)
    }
}


@Composable
private fun DramaRecommendationEmpty(catalog: DramaCatalog, site: DramaSite, clean: Boolean,
    onClean: (Boolean) -> Unit, onSites: () -> Unit, onSearch: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        val list = catalog.feed
        Box(Modifier.align(Alignment.Center)) {
            dev.yingzhou.app.ui.appearance.ZoneEmptyState(
                title = if (list.busy) "正在挑选内容"
                    else if (list.error.isNotBlank()) "推荐加载失败" else "暂时没有推荐",
                hint = if (list.busy) ""
                    else list.error.ifBlank { "可以切换导入源，或前往浏览挑选分类。" },
                icon = dev.yingzhou.app.ui.appGlyph("film"),
                busy = list.busy,
                error = !list.busy && list.error.isNotBlank(),
                actionLabel = if (list.busy) "" else "重新加载",
                onAction = { catalog.refreshFeed() })
        }
        DramaRecommendationTopBar(siteName = site.record.name, onRefresh = { catalog.refreshFeed() },
            onSites = onSites, onSearch = onSearch, onClean = onClean, clean = clean)
    }
}
