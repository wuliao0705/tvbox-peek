package dev.yingzhou.app.ui.drama

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.ui.yzLiquidGlassBackdrop

internal val Stage = Color(DRAMA_STAGE_ARGB)
internal val Spark = Color(DRAMA_SPARK_ARGB)
internal val Pearl = Color(0xffb8c4d4)
internal val Slate = Color(DRAMA_SURFACE_ARGB)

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
        when (dramaTabDestination(index, site != null)) {
            DramaTabDestination.EXIT_HOME -> onExit()
            DramaTabDestination.SWITCH_TAB -> {
                // 状态隔离：切页签先关选源弹层，再清搜索/详情展开态；
                // 弹层开着时点底栏也不会被选源盖住新页签。
                sources = false
                clean = false; detail = null; search = false; tab = index
            }
        }
    }
    BackHandler {
        when {
            sources -> sources = false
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
    // 四专区统一基调（哥哥 2026-12-26 大改造）：浏览/收藏/源列表跟随
    // 全 App 主题日夜与内置主题，不再强制暗色舞台；只有真播放舞台
    // 保留暗底托视频（与播放界面不受壁纸/主题染色同口径）。
    val outerScheme = MaterialTheme.colorScheme
    val stageScheme = remember(appearanceState.accent) { dev.yingzhou.app.ui.applyAccentColorScheme(
        darkColorScheme(primary = Spark, onPrimary = Color(0xff2a1c05),
        primaryContainer = Color(0xff4a3410), onPrimaryContainer = Color(0xffffe3b3), background = Stage,
        surface = Stage, surfaceContainer = Slate, surfaceContainerHigh = Slate, surfaceVariant = Slate,
        onSurface = Color(0xfff0f3f8), onBackground = Color(0xfff0f3f8), onSurfaceVariant = Pearl, outlineVariant = Color(0xff2e3d52)),
        appearanceState.accent, dark = true) }
    val scheme = if (playing) stageScheme else outerScheme
    // 壁纸透出（哥哥 2026-12-26 四专区统一）：浏览/收藏/源列表跟随
    // 全 App 壁纸与区块清晰度，不再整区关壁纸+实色底把壁纸挡死；
    // 只有真播放舞台关壁纸、暗底托视频。入参原值透传，不假报有壁纸。
    val wallpaperActive =
        dev.yingzhou.app.ui.appearance.LocalWallpaperActive.current
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            dev.yingzhou.app.ui.appearance.LocalWallpaperActive provides
                if (playing) false else wallpaperActive) {
            Surface(Modifier.fillMaxSize(),
                color = if (playing) scheme.background else Color.Transparent,
                contentColor = scheme.onBackground) {
                Box(Modifier.fillMaxSize()) {
                    if (playing) dev.yingzhou.app.ui.YzImmersiveBackdrop(
                        base = scheme.background, glow = scheme.primary,
                        secondaryGlow = scheme.tertiary,
                        dark = scheme.background.luminance() < .5f,
                        modifier = Modifier.fillMaxSize())
                    else Box(Modifier.fillMaxSize()
                        .yzLiquidGlassBackdrop(scheme))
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
                            // 无源也按页签隔离：浏览/收藏显示各自空态，
                            // 不再三页签共用一张「选择站源」盖住去向。
                            site == null -> DramaBlank(catalog.scanning,
                                when {
                                    catalog.scanning -> "正在准备导入源"
                                    tab == 1 -> "浏览 · 还没有导入源"
                                    tab == 2 -> "收藏 · 还没有导入源"
                                    else -> "还没有导入源"
                                },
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
            if (sources) ModalBottomSheet(onDismissRequest = { sources = false }, containerColor = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)) {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp).navigationBarsPadding(),
                    contentPadding = PaddingValues(start = DRAMA_PAGE_MARGIN_DP.dp, end = DRAMA_PAGE_MARGIN_DP.dp, bottom = 16.dp)) {
                    item {
                        Text("我的片库 · 导入源", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Text("专区不内置源，一键导入自备 py 一次常驻、覆盖升级不丢，只导入你信任的脚本。导入内容不限短剧，专区按源名与分类自适应命名；首页站点保持原样。", Modifier.padding(top = 6.dp, bottom = 8.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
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
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary)
                                Text(dev.yingzhou.app.ui.yzZoneCountLabel(groupSites.size, "个源"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        items(groupSites, key = { it.key }) { candidate ->
                        Row(Modifier.fillMaxWidth().heightIn(min = DRAMA_INNER_MIN_TOUCH_DP.dp).padding(vertical = 5.dp)
                            .clip(RoundedCornerShape(DRAMA_CARD_RADIUS_DP.dp))
                            .background(if (candidate == site) Spark.copy(alpha = .13f)
                                else Color.White.copy(alpha = .05f))
                            .border(1.dp, if (candidate == site) Spark.copy(alpha = .45f)
                                else Color.White.copy(alpha = .08f), RoundedCornerShape(DRAMA_CARD_RADIUS_DP.dp))
                            .clickable {
                            sources = false
                            // 换源不抢页签：在浏览/收藏里换源就留在原页签
                            // 看新源内容，不被打回精选。
                            if (candidate != site) catalog.select(candidate)
                        }.padding(horizontal = DRAMA_CARD_PADDING_DP.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.size(36.dp).clip(RoundedCornerShape(DRAMA_CARD_RADIUS_DP.dp))
                                .background(Color.White.copy(alpha = .07f)),
                                contentAlignment = Alignment.Center) {
                                ImportIconTile("film", null, sizeDp = 36)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(candidate.record.name, style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (candidate == site) FontWeight.Medium else FontWeight.Normal,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(ImportZoneUpgrade.sourceStatusLabel(candidate == site,
                                    ImportZoneRules.classify(candidate.record.name, candidate.adapter, emptyList()).kind) +
                                    " · " + ImportZoneRules.sourceSubtitle(candidate.record.name, candidate.adapter),
                                    style = MaterialTheme.typography.bodySmall, color = Pearl)
                            }
                            // 内页重设53：使用中 = 实心 Spark 座 + ✓。
                            if (candidate == site) Box(
                                Modifier.size(32.dp).clip(RoundedCornerShape(999.dp))
                                    .background(Spark),
                                contentAlignment = Alignment.Center) {
                                Icon(dev.yingzhou.app.ui.appGlyph("check"),
                                    "使用中", Modifier.size(18.dp),
                                    tint = Color(0xff2a1c05))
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
