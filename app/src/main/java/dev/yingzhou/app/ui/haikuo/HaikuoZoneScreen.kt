package dev.yingzhou.app.ui.haikuo

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.plugin.haikuo.*
import dev.yingzhou.app.push.PushMode
import dev.yingzhou.app.push.PushPayload
import dev.yingzhou.app.push.PushPlayback
import dev.yingzhou.app.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

// 作者：无聊
// 海阔小程序单独区块（哥哥 2026-12-26 定）：与阅读/直播/音乐/导入源
// 同级专区，底栏「海阔」键直达，不塞设置、不走插件模式。
// 区块内闭环：导入（链接/文件/粘贴）→ 小程序列表 → 打开运行
// （分类/搜索/详情页栈）→ 视频条目交宿主播放器。每个小程序独立
// 启停/删除/变量存储，规则原文落盘，重启还在。

// 像阅读区块整套搬：小程序架（书架）/ 聚合搜索（发现）/ 最近 / 导入管理（书源），
// 留映舟液态玻璃与底栏，删海阔浏览器等无用面。
private enum class HaikuoTab(val label: String, val icon: String) {
    MINIS("小程序", "grid"), SEARCH("聚合搜索", "search"),
    RECENT("最近", "history"), IMPORT("导入管理", "download"),
}

@Composable
fun HaikuoZoneScreen(onExit: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember(context) { HaikuoMiniStore(context) }
    var minis by remember { mutableStateOf(store.list()) }
    var tab by remember { mutableStateOf(HaikuoTab.MINIS) }
    var openMini by remember { mutableStateOf<HaikuoMini?>(null) }
    var openInitial by remember { mutableStateOf<HaikuoPage?>(null) }
    var notice by remember { mutableStateOf("") }
    var importing by remember { mutableStateOf(false) }

    fun refresh() { minis = store.list() }

    fun play(title: String, url: String, headers: Map<String, String>) {
        scope.launch {
            runCatching {
                PushPlayback.play(context,
                    PushPayload(url = url, title = title, headers = headers),
                    token = url,
                    mode = if (url.startsWith("magnet:") || url.startsWith("ed2k://") ||
                        url.substringBefore('?').endsWith(".torrent", true))
                        PushMode.MAGNET else PushMode.DIRECT)
            }.onFailure { notice = "播放交接失败：${it.message ?: "请重试"}" }
        }
    }

    BackHandler(enabled = openMini != null) { openMini = null }

    // 整区液态玻璃氛围底（与直播/音乐同口径）：光晕半透明不铺实色，
    // 壁纸透出、玻璃区块浮在光上；四页签共用同一底。
    Box(Modifier.fillMaxSize()
        .yzLiquidGlassBackdrop(MaterialTheme.colorScheme)) {
        Column(Modifier.fillMaxSize()) {
            YzZoneHeader(
                zone = YzZone.HAIKUO,
                pageTitle = openMini?.title ?: tab.label,
                subtitle = when {
                    openMini != null -> "海阔小程序 · 运行中"
                    minis.isEmpty() -> "导入海阔规则后在这里运行"
                    else -> "已导入 ${minis.size} 个小程序"
                },
                leading = {
                    if (openMini != null) IconButton(onClick = { openMini = null }) {
                        SvgIcon("arrow", null, Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurface)
                    }
                },
            )
            Box(Modifier.weight(1f)) {
                val mini = openMini
                when {
                    mini != null -> HaikuoRunPane(
                        mini = mini, store = store, initialPage = openInitial,
                        onNotice = { notice = it },
                        onPlay = { title, url, headers -> play(title, url, headers) },
                    )
                    tab == HaikuoTab.SEARCH -> HaikuoAggregateSearch(
                        minis = minis, store = store,
                        onNotice = { notice = it },
                        onOpenItem = { mini, page ->
                            store.markOpened(mini.id); refresh()
                            openInitial = page; openMini = mini
                        },
                        onPlay = { title, url, headers -> play(title, url, headers) },
                    )
                    tab == HaikuoTab.MINIS || tab == HaikuoTab.RECENT -> HaikuoMiniList(
                        recent = tab == HaikuoTab.RECENT,
                        minis = if (tab == HaikuoTab.RECENT)
                            minis.filter { it.lastOpenedAtMs > 0 }
                                .sortedByDescending { it.lastOpenedAtMs }
                        else minis,
                        onOpen = { m ->
                            if (m.enabled) { store.markOpened(m.id); refresh(); openInitial = null; openMini = m }
                            else notice = "「${m.title}」已停用，先启用再打开"
                        },
                        onToggle = { m ->
                            store.setEnabled(m.id, !m.enabled); refresh()
                        },
                        onDelete = { m ->
                            store.remove(m.id); refresh()
                            notice = "已删除「${m.title}」"
                        },
                        onFavorite = { m ->
                            store.setFavorite(m.id, !m.favorite); refresh()
                        },
                        onGoImport = { tab = HaikuoTab.IMPORT },
                    )
                    else -> HaikuoImportPane(
                        importing = importing,
                        onImportText = { text, source ->
                            if (importing) return@HaikuoImportPane
                            importing = true
                            scope.launch {
                                runCatching {
                                    withContext(Dispatchers.IO) {
                                        // 口令递归展开：拉回内容可再是口令/合集，
                                        // 一段话多条口令批量全导入，逐条成败分开报。
                                        val failures = mutableListOf<String>()
                                        val rules = resolveHaikuoImport(text, source, failures)
                                        if (rules.isEmpty()) throw IllegalArgumentException(
                                            failures.firstOrNull()
                                                ?: "识别不了：粘贴海阔口令（￥home_rule_url￥链接 / " +
                                                "云6oooole/xxxxxx/… / ￥home_rule￥规则）或规则 JSON")
                                        val (ok, failed) = store.importMany(rules)
                                        Triple(ok, failed, failures)
                                    }
                                }.onSuccess { (ok, failed, failures) ->
                                    refresh()
                                    if (ok.isNotEmpty()) tab = HaikuoTab.MINIS
                                    val failCount = failed.size + failures.size
                                    notice = buildString {
                                        if (ok.isNotEmpty()) append(
                                            "已导入 ${ok.size} 个小程序：" +
                                                ok.take(3).joinToString("、") { "「${it.title}」" } +
                                                if (ok.size > 3) " 等" else "")
                                        if (failCount > 0) append(
                                            (if (ok.isNotEmpty()) "；" else "") +
                                                "$failCount 条失败：" +
                                                (failed + failures).first().take(80))
                                    }
                                }.onFailure {
                                    notice = it.message ?: "导入失败"
                                }
                                importing = false
                            }
                        },
                        onNotice = { notice = it },
                    )
                }
            }
            GlassBottomBar(
                selectedIndex = if (openMini != null) -1 else tab.ordinal,
                onSelect = { index ->
                    when {
                        index >= HaikuoTab.entries.size -> onExit()
                        else -> { openMini = null; openInitial = null; tab = HaikuoTab.entries[index] }
                    }
                },
                modifier = Modifier.navigationBarsPadding(),
                zoneTabs = HaikuoTab.entries.map { it.label to it.icon },
            )
        }
        if (notice.isNotBlank()) {
            LaunchedEffect(notice) {
                kotlinx.coroutines.delay(2600); notice = ""
            }
            Box(
                modifier = Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = 96.dp, start = 24.dp, end = 24.dp)
                    .yzLiquidGlassPanel(MaterialTheme.colorScheme,
                        RoundedCornerShape(14.dp)),
            ) {
                Text(notice, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun HaikuoMiniList(
    recent: Boolean = false,
    minis: List<HaikuoMini>,
    onOpen: (HaikuoMini) -> Unit,
    onToggle: (HaikuoMini) -> Unit,
    onDelete: (HaikuoMini) -> Unit,
    onFavorite: (HaikuoMini) -> Unit = {},
    onGoImport: () -> Unit,
) {
    if (minis.isEmpty()) {
        // 空态托液态玻璃卡：壁纸透出、文字不裸压壁纸；最近页与小程序页
        // 文案分开，不拿同一张空态盖两个页签去向。
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .yzLiquidGlassPanel(MaterialTheme.colorScheme,
                        RoundedCornerShape(18.dp))
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                YzGlassIconTile(glyph = if (recent) "history" else "grid",
                    seed = "海阔", size = 56.dp)
                Spacer(Modifier.height(14.dp))
                Text(if (recent) "还没有最近打开的小程序" else "还没有海阔小程序",
                    fontWeight = FontWeight.Bold, fontSize = 17.sp,
                    color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(6.dp))
                Text(if (recent) "打开过的小程序会按最近顺序排在这里"
                    else "导入海阔规则（链接/文件/粘贴）后，\n每个小程序在这里独立运行",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(16.dp))
                YzPrimaryButton("去导入", onGoImport)
            }
        }
        return
    }
    var filter by remember { mutableStateOf("") }
    var onlyEnabled by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<HaikuoMini?>(null) }
    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除小程序") },
            text = { Text("删除「${target.title}」？规则与它的独立变量都会清掉。") },
            confirmButton = {
                TextButton(onClick = { pendingDelete = null; onDelete(target) }) {
                    Text("删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            },
        )
    }
    val shown = minis.filter {
        (!onlyEnabled || it.enabled) &&
            (filter.isBlank() || it.title.contains(filter, true) ||
                it.author.contains(filter, true))
    }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = YzSpace.page),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
    ) {
        item { YzZoneSectionTitle(if (recent) "最近打开" else "我的小程序",
            note = "${shown.size}/${minis.size} 个") }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(value = filter, onValueChange = { filter = it },
                    modifier = Modifier.weight(1f), singleLine = true,
                    placeholder = { Text("搜小程序名/作者") },
                    shape = YzShape.prowControl,
                    colors = OutlinedTextFieldDefaults.colors(
                        // 输入面随区块清晰度透壁纸，不实色挡壁纸、字压玻璃面看清。
                        unfocusedContainerColor =
                            dev.yingzhou.app.ui.appearance.pageAppearanceColor(
                                false, MaterialTheme.colorScheme.surfaceContainerLow),
                        focusedContainerColor =
                            dev.yingzhou.app.ui.appearance.pageAppearanceColor(
                                false, MaterialTheme.colorScheme.surfaceContainerLow),
                        unfocusedBorderColor = MaterialTheme.colorScheme
                            .outlineVariant.copy(alpha = YzAlpha.hairline),
                        focusedBorderColor = MaterialTheme.colorScheme.primary))
                YzZoneChip("只看启用", selected = onlyEnabled,
                    onClick = { onlyEnabled = !onlyEnabled })
            }
        }
        items(shown, key = { it.id }) { mini ->
            var menu by remember(mini.id) { mutableStateOf(false) }
            Row(
                Modifier.fillMaxWidth()
                    .yzLiquidGlass(MaterialTheme.colorScheme, RoundedCornerShape(16.dp))
                    .clickable { onOpen(mini) }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (mini.icon.startsWith("http")) {
                    coil.compose.AsyncImage(
                        model = mini.icon, contentDescription = null,
                        modifier = Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)),
                        contentScale = ContentScale.Crop)
                } else {
                    YzGlassIconTile(glyph = "grid", seed = mini.title, size = 44.dp,
                        enabled = mini.enabled)
                }
                Column(Modifier.weight(1f)) {
                    Text(mini.title, fontWeight = FontWeight.Bold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (mini.enabled) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant)
                    val sub = listOf(mini.author, mini.version, mini.sourceUrl)
                        .filter { it.isNotBlank() }.joinToString(" · ")
                    if (sub.isNotBlank()) Text(sub,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (mini.favorite) YzZoneChip("★ 收藏", selected = true)
                if (!mini.enabled) YzZoneChip("已停用", selected = false)
                Box {
                    IconButton(onClick = { menu = true }) {
                        SvgIcon("more", null, Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(if (mini.enabled) "停用" else "启用") },
                            onClick = { menu = false; onToggle(mini) })
                        DropdownMenuItem(
                            text = { Text(if (mini.favorite) "取消收藏置顶" else "收藏置顶") },
                            onClick = { menu = false; onFavorite(mini) })
                        DropdownMenuItem(
                            text = { Text("删除") },
                            onClick = { menu = false; pendingDelete = mini })
                    }
                }
            }
        }
    }
}

/**
 * 聚合搜索（像阅读发现聚合）：对全部启用且声明搜索的小程序逐个真搜，
 * 按小程序分组出结果，失败的小程序明说不拖垮整批；点条目进该小程序
 * 详情页或直达播放。
 */
@Composable
private fun HaikuoAggregateSearch(
    minis: List<HaikuoMini>,
    store: HaikuoMiniStore,
    onNotice: (String) -> Unit,
    onOpenItem: (HaikuoMini, HaikuoPage) -> Unit,
    onPlay: (String, String, Map<String, String>) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var keyword by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var groups by remember {
        mutableStateOf<List<Pair<HaikuoMini, List<HaikuoItem>>>>(emptyList())
    }
    var searched by remember { mutableStateOf("") }
    var failures by remember { mutableStateOf<List<String>>(emptyList()) }
    val searchable = remember(minis) {
        minis.filter { it.enabled }
            .mapNotNull { m -> HaikuoRuleParser.parse(m.ruleText, m.sourceUrl)
                ?.takeIf { it.searchable }?.let { m to it } }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = YzSpace.page)) {
        Spacer(Modifier.height(12.dp))
        YzZoneSectionTitle("聚合搜索", note = "${searchable.size} 个小程序可搜")
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = keyword, onValueChange = { keyword = it },
                modifier = Modifier.weight(1f), singleLine = true,
                placeholder = { Text("在全部海阔小程序里搜") },
                    shape = YzShape.prowControl,
                    colors = OutlinedTextFieldDefaults.colors(
                        // 输入面随区块清晰度透壁纸，不实色挡壁纸、字压玻璃面看清。
                        unfocusedContainerColor =
                            dev.yingzhou.app.ui.appearance.pageAppearanceColor(
                                false, MaterialTheme.colorScheme.surfaceContainerLow),
                        focusedContainerColor =
                            dev.yingzhou.app.ui.appearance.pageAppearanceColor(
                                false, MaterialTheme.colorScheme.surfaceContainerLow),
                        unfocusedBorderColor = MaterialTheme.colorScheme
                            .outlineVariant.copy(alpha = YzAlpha.hairline),
                        focusedBorderColor = MaterialTheme.colorScheme.primary))
            YzPrimaryButton(if (busy) "搜索中…" else "搜索", onClick = {
                    val kw = keyword.trim(); busy = true; searched = kw
                    scope.launch {
                        // 4 个一批并行真搜：一家慢/挂不拖垮整批，失败逐家明说。
                        val outcomes = withContext(Dispatchers.IO) {
                            coroutineScope {
                                searchable.chunked(4).flatMap { batch ->
                                    batch.map { (mini, rule) ->
                                        async {
                                            runCatching {
                                                val vars = store.loadVars(mini.id)
                                                val found = HaikuoEngine(rule, vars = vars,
                                                    onVarsChanged = { store.saveVars(mini.id, it) },
                                                    timeoutMs = 12_000)
                                                    .runPage(HaikuoPage(HaikuoPageKind.SEARCH,
                                                        "搜索：$kw", keyword = kw))
                                                    .filter { !it.isInput && !it.isHeader &&
                                                        !it.isBlank && !it.isButton }
                                                    .distinctBy { it.url + "|" + it.title }
                                                mini to found
                                            }.fold(
                                                onSuccess = { it to null },
                                                onFailure = {
                                                    (mini to emptyList<HaikuoItem>()) to
                                                        "「${mini.title}」${it.message ?: "搜索失败"}"
                                                })
                                        }
                                    }.awaitAll()
                                }
                            }
                        }
                        groups = outcomes.map { it.first }
                            .filter { it.second.isNotEmpty() }
                        failures = outcomes.mapNotNull { it.second }
                        busy = false
                        if (groups.isEmpty()) onNotice(
                            "「$kw」在 ${searchable.size} 个小程序里都没搜到" +
                                if (failures.isNotEmpty()) "（${failures.size} 家失败）" else "")
                    }
                }, enabled = !busy && keyword.isNotBlank() && searchable.isNotEmpty())
        }
        Spacer(Modifier.height(10.dp))
        if (searchable.isEmpty()) {
            Text("没有可搜索的小程序：先导入声明了搜索的海阔规则并启用",
                color = MaterialTheme.colorScheme.onSurface)
        } else if (busy) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(Modifier.size(20.dp))
                Text("正在 ${searchable.size} 个小程序里搜「$searched」…",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (!busy && failures.isNotEmpty()) {
            Text("失败 ${failures.size} 家：" + failures.take(3).joinToString("；"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(6.dp))
        }
        LazyColumn(
            Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 10.dp),
        ) {
            groups.forEach { (mini, items) ->
                item(key = "h-" + mini.id) {
                    YzZoneSectionTitle(mini.title, note = "${items.size} 条")
                }
                itemsIndexed(items, key = { index, item -> mini.id + index + item.url + item.title }) { _, item ->
                    Row(
                        Modifier.fillMaxWidth()
                            .yzLiquidGlass(MaterialTheme.colorScheme, RoundedCornerShape(14.dp))
                            .clickable {
                                val rule = HaikuoRuleParser.parse(mini.ruleText, mini.sourceUrl)
                                if (rule == null) onNotice("「${mini.title}」规则已损坏")
                                else when (val click = HaikuoClickRules.classify(item, rule)) {
                                    is HaikuoClick.Play -> onPlay(click.title, click.url, click.headers)
                                    is HaikuoClick.OpenPage -> onOpenItem(mini, click.page)
                                    is HaikuoClick.Search -> onOpenItem(mini,
                                        HaikuoPage(HaikuoPageKind.SEARCH,
                                            "搜索：${click.keyword}", keyword = click.keyword))
                                    is HaikuoClick.Notice ->
                                        if (click.message.isNotBlank()) onNotice(click.message)
                                }
                            }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (item.pic.isNotBlank()) {
                            coil.compose.AsyncImage(
                                model = item.pic, contentDescription = null,
                                modifier = Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)),
                                contentScale = ContentScale.Crop)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(item.title, fontWeight = FontWeight.Medium,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (item.desc.isNotBlank()) Text(item.desc,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HaikuoImportPane(
    importing: Boolean = false,
    onImportText: (String, String) -> Unit,
    onNotice: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf("") }
    var paste by remember { mutableStateOf("") }
    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)
                        ?.bufferedReader()?.readText().orEmpty()
                }
            }.onSuccess { text ->
                if (text.isBlank()) onNotice("文件是空的，换一个海阔规则文件")
                else onImportText(text, uri.lastPathSegment.orEmpty())
            }.onFailure { onNotice("文件读取失败：${it.message ?: "请重试"}") }
        }
    }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = YzSpace.page),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
    ) {
        item { YzZoneSectionTitle("导入海阔小程序", note = "规则落盘，重启还在") }
        item {
            Column(
                Modifier.fillMaxWidth()
                    .yzLiquidGlass(MaterialTheme.colorScheme, RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("链接 / 口令导入", fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = link, onValueChange = { link = it },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("规则链接或 ￥home_rule_url￥… 口令") },
                    shape = YzShape.prowControl,
                    colors = OutlinedTextFieldDefaults.colors(
                        // 输入面随区块清晰度透壁纸，不实色挡壁纸、字压玻璃面看清。
                        unfocusedContainerColor =
                            dev.yingzhou.app.ui.appearance.pageAppearanceColor(
                                false, MaterialTheme.colorScheme.surfaceContainerLow),
                        focusedContainerColor =
                            dev.yingzhou.app.ui.appearance.pageAppearanceColor(
                                false, MaterialTheme.colorScheme.surfaceContainerLow),
                        unfocusedBorderColor = MaterialTheme.colorScheme
                            .outlineVariant.copy(alpha = YzAlpha.hairline),
                        focusedBorderColor = MaterialTheme.colorScheme.primary))
                YzPrimaryButton(if (importing) "导入中…" else "拉取并导入",
                    onClick = { onImportText(link.trim(), "") },
                    enabled = !importing && link.isNotBlank())
            }
        }
        item {
            Column(
                Modifier.fillMaxWidth()
                    .yzLiquidGlass(MaterialTheme.colorScheme, RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("文件导入", fontWeight = FontWeight.Bold)
                Text("选择海阔规则文件（.json / .js / .txt）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                YzPrimaryButton("选择文件",
                    onClick = { filePicker.launch(arrayOf("*/*")) },
                    enabled = !importing)
            }
        }
        item {
            Column(
                Modifier.fillMaxWidth()
                    .yzLiquidGlass(MaterialTheme.colorScheme, RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("口令 / 粘贴导入", fontWeight = FontWeight.Bold)
                Text("整段复制的分享口令直接粘：一句话多条、云6oooole、" +
                    "￥home_rule_url￥、￥home_rule￥、合集都认，批量导入",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = paste, onValueChange = { paste = it },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
                    placeholder = { Text("粘贴海阔口令 / 规则 JSON / js: 页面代码") },
                    shape = YzShape.prowControl,
                    colors = OutlinedTextFieldDefaults.colors(
                        // 输入面随区块清晰度透壁纸，不实色挡壁纸、字压玻璃面看清。
                        unfocusedContainerColor =
                            dev.yingzhou.app.ui.appearance.pageAppearanceColor(
                                false, MaterialTheme.colorScheme.surfaceContainerLow),
                        focusedContainerColor =
                            dev.yingzhou.app.ui.appearance.pageAppearanceColor(
                                false, MaterialTheme.colorScheme.surfaceContainerLow),
                        unfocusedBorderColor = MaterialTheme.colorScheme
                            .outlineVariant.copy(alpha = YzAlpha.hairline),
                        focusedBorderColor = MaterialTheme.colorScheme.primary))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    YzPrimaryButton(if (importing) "导入中…" else "导入粘贴内容",
                        onClick = { onImportText(paste, "") },
                        enabled = !importing && paste.isNotBlank())
                    YzGhostButton("剪贴板口令导入", enabled = !importing, onClick = {
                        val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                            as? android.content.ClipboardManager
                        val clip = cm?.primaryClip?.takeIf { it.itemCount > 0 }
                            ?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                        if (clip.isBlank()) onNotice("剪贴板是空的，先复制海阔口令")
                        else onImportText(clip, "")
                    })
                }
            }
        }
    }
}

/**
 * 口令递归展开：候选 -> 逐条规则文本。
 * Remote 拉回内容可再是口令/合集/HTML 里嵌的口令，递归深度 3；
 * 合集拆条、批量去重、上限 200 条，失败原因逐条收集不中断整批。
 */
private fun resolveHaikuoImport(
    text: String,
    source: String,
    failures: MutableList<String>,
    depth: Int = 0,
    seen: MutableSet<String> = mutableSetOf(),
): List<Pair<String, String>> {
    if (depth > 3) {
        failures += "口令嵌套太深，已停止展开"
        return emptyList()
    }
    val candidates = HaikuoPassword.extract(text)
    if (candidates.isEmpty()) {
        failures += "识别不了这段内容（不是海阔口令/规则）"
        return emptyList()
    }
    val out = mutableListOf<Pair<String, String>>()
    for (c in candidates) {
        if (out.size >= 200) { failures += "超过 200 条上限，其余未导入"; break }
        if (!seen.add(c.dedupeKey)) continue
        when (c) {
            is HaikuoPasswordCandidate.Unsupported ->
                failures += (if (c.hintTitle.isNotBlank()) "「${c.hintTitle}」" else "") + c.reason
            is HaikuoPasswordCandidate.Inline -> {
                for (piece in HaikuoPassword.splitRules(c.text)) {
                    // 拆出的条目可能本身是口令/链接，再递归一层
                    val sub = HaikuoPassword.extract(piece)
                    // 拆出的还是合集/包装（解析不成单规则）时继续递归展开，
                    // 不能把数组文本直接塞给 importText 必失败
                    if (HaikuoRuleParser.parse(piece, source) != null) {
                        out += piece to source
                    } else if (sub.isNotEmpty()) {
                        out += resolveHaikuoImport(piece, source, failures, depth + 1, seen)
                    } else out += piece to source
                }
            }
            is HaikuoPasswordCandidate.Remote -> {
                val fetched = runCatching { fetchRuleText(c.url) }
                fetched.onSuccess { body ->
                    out += resolveHaikuoImport(body, c.url, failures, depth + 1, seen)
                }.onFailure {
                    failures += (if (c.hintTitle.isNotBlank()) "「${c.hintTitle}」" else "") +
                        "链接拉取失败：${it.message ?: "检查网络"}"
                }
            }
        }
    }
    return out.distinctBy { HaikuoRuleParser.idOf(it.first) }
}

private val haikuoImportClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true).build()
}

private fun fetchRuleText(url: String): String {
    // 镜像阶梯：原链优先，raw GitHub 补 jsDelivr，kstore 双域名互备
    val urls = mutableListOf(url)
    Regex("""https://raw\.githubusercontent\.com/([^/]+)/([^/]+)/([^/]+)/(.+)""")
        .find(url)?.let { m ->
            urls += "https://cdn.jsdelivr.net/gh/${m.groupValues[1]}/${m.groupValues[2]}" +
                "@${m.groupValues[3]}/${m.groupValues[4]}"
        }
    if ("kstore.vip" in url) urls += url.replace("kstore.vip", "kstore.space")
    if ("kstore.space" in url) urls += url.replace("kstore.space", "kstore.vip")
    var lastError: Exception? = null
    for (u in urls.distinct()) {
        try {
            val req = Request.Builder().url(u)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36")
                .build()
            haikuoImportClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                return resp.body?.string().orEmpty()
                    .ifBlank { throw IllegalStateException("链接内容为空") }
            }
        } catch (e: Exception) { lastError = e }
    }
    throw lastError ?: IllegalStateException("链接拉取失败")
}

@Composable
private fun HaikuoRunPane(
    mini: HaikuoMini,
    store: HaikuoMiniStore,
    initialPage: HaikuoPage? = null,
    onNotice: (String) -> Unit,
    onPlay: (String, String, Map<String, String>) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val rule = remember(mini.id) { HaikuoRuleParser.parse(mini.ruleText, mini.sourceUrl) }
    if (rule == null) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text("「${mini.title}」规则已损坏，删掉重新导入",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    var stack by remember(mini.id) {
        mutableStateOf(listOfNotNull(
            HaikuoPage(HaikuoPageKind.HOME, rule.title,
                classId = rule.classes.firstOrNull()?.second ?: "",
                className = rule.classes.firstOrNull()?.first ?: ""),
            initialPage))
    }
    var items by remember(mini.id) { mutableStateOf<List<HaikuoItem>>(emptyList()) }
    var loading by remember(mini.id) { mutableStateOf(true) }
    var error by remember(mini.id) { mutableStateOf("") }
    var keyword by remember(mini.id) { mutableStateOf("") }
    var dynamicClasses by remember(mini.id) {
        mutableStateOf<List<Pair<String, String>>>(emptyList())
    }
    var autoPlayedKey by remember(mini.id) { mutableStateOf("") }
    var loadedFor by remember(mini.id) { mutableStateOf<HaikuoPage?>(null) }
    var loadGeneration by remember(mini.id) { mutableStateOf(0) }
    val latestStack by rememberUpdatedState(stack)
    val page = stack.last()
    val effectiveClasses = rule.classes.ifEmpty { dynamicClasses }

    fun load(p: HaikuoPage) {
        loading = true; error = ""
        val generation = ++loadGeneration
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val vars = store.loadVars(mini.id)
                    HaikuoEngine(rule, vars = vars,
                        onVarsChanged = { store.saveVars(mini.id, it) },
                        onToast = { onNotice(it) },
                        onAction = { action, arg ->
                            when (action) {
                                "copy" -> {
                                    val cm = context.getSystemService(
                                        android.content.Context.CLIPBOARD_SERVICE)
                                        as? android.content.ClipboardManager
                                    cm?.setPrimaryClip(
                                        android.content.ClipData.newPlainText("haikuo", arg))
                                    onNotice("已复制")
                                }
                                "refresh" -> scope.launch {
                                    kotlinx.coroutines.delay(300); load(p)
                                }
                                "back" -> if (latestStack.size > 1)
                                    stack = latestStack.dropLast(1)
                            }
                        }).runPage(p)
                }
            }.onSuccess {
                    // 快速切分类/翻页时旧请求晚到不得覆盖新页条目
                    if (generation == loadGeneration) {
                        items = it; loadedFor = p; loading = false
                    }
                }
                .onFailure {
                    if (generation == loadGeneration) {
                        items = emptyList(); loading = false
                        error = it.message ?: "运行失败"
                    }
                }
        }
    }
    LaunchedEffect(page) { load(page) }
    // 动态分类：静态 class_name 为空且声明 class_parse 时真解析，
    // 解析出分类后首页自动落到第一个分类。
    LaunchedEffect(mini.id) {
        if (rule.classes.isEmpty() && rule.classParse.isNotBlank()) {
            runCatching {
                withContext(Dispatchers.IO) {
                    val vars = store.loadVars(mini.id)
                    HaikuoEngine(rule, vars = vars,
                        onVarsChanged = { store.saveVars(mini.id, it) },
                        onToast = { onNotice(it) }).parseClasses()
                }
            }.onSuccess { parsed ->
                dynamicClasses = parsed
                val first = parsed.firstOrNull()
                if (first != null && stack.size == 1 &&
                    stack.last().kind == HaikuoPageKind.HOME &&
                    stack.last().classId.isBlank()) {
                    stack = listOf(HaikuoPage(HaikuoPageKind.CATEGORY,
                        rule.title, classId = first.second, className = first.first))
                }
            }.onFailure { onNotice(it.message ?: "分类解析失败") }
        }
    }
    // lazyRule 解析页跑出单个播放条目直接起播（同一页只自动播一次）
    LaunchedEffect(items, page) {
        if (page.resolvePlay && !loading && loadedFor == page && items.size == 1) {
            val click = HaikuoClickRules.classify(items[0], rule)
            if (click is HaikuoClick.Play) {
                val key = page.hashCode().toString() + click.url
                if (autoPlayedKey != key) {
                    autoPlayedKey = key
                    onPlay(click.title.ifBlank { page.title }, click.url, click.headers)
                }
            }
        }
    }
    BackHandler(enabled = stack.size > 1) { stack = stack.dropLast(1) }

    Column(Modifier.fillMaxSize()) {
        // 分类行 + 搜索行（规则声明了才摆，不摆假入口）
        if (page.kind == HaikuoPageKind.HOME || page.kind == HaikuoPageKind.CATEGORY) {
            if (effectiveClasses.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                        .padding(horizontal = YzSpace.page, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    effectiveClasses.forEach { (name, id) ->
                        YzZoneChip(name, selected = page.classId == id, onClick = {
                            stack = listOf(HaikuoPage(HaikuoPageKind.CATEGORY,
                                rule.title, classId = id, className = name))
                        })
                    }
                }
            }
            if (rule.searchable) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = YzSpace.page, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = keyword, onValueChange = { keyword = it },
                        modifier = Modifier.weight(1f), singleLine = true,
                        placeholder = { Text("在「${rule.title}」里搜索") },
                    shape = YzShape.prowControl,
                    colors = OutlinedTextFieldDefaults.colors(
                        // 输入面随区块清晰度透壁纸，不实色挡壁纸、字压玻璃面看清。
                        unfocusedContainerColor =
                            dev.yingzhou.app.ui.appearance.pageAppearanceColor(
                                false, MaterialTheme.colorScheme.surfaceContainerLow),
                        focusedContainerColor =
                            dev.yingzhou.app.ui.appearance.pageAppearanceColor(
                                false, MaterialTheme.colorScheme.surfaceContainerLow),
                        unfocusedBorderColor = MaterialTheme.colorScheme
                            .outlineVariant.copy(alpha = YzAlpha.hairline),
                        focusedBorderColor = MaterialTheme.colorScheme.primary))
                    YzPrimaryButton("搜索", enabled = keyword.isNotBlank(), onClick = {
                        stack = stack + HaikuoPage(HaikuoPageKind.SEARCH,
                            "搜索：$keyword", keyword = keyword.trim())
                    })
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = YzSpace.page, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (stack.size > 1) YzZoneChip("‹ 返回", selected = false,
                onClick = { stack = stack.dropLast(1) })
            Text(page.title, fontWeight = FontWeight.Bold, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            YzZoneChip("刷新", selected = false, onClick = { load(page) })
            if (page.kind != HaikuoPageKind.CUSTOM && page.page > 1)
                YzZoneChip("上一页", selected = false, onClick = {
                    stack = stack.dropLast(1) + page.copy(page = page.page - 1)
                })
            if (page.kind != HaikuoPageKind.CUSTOM)
                YzZoneChip("下一页", selected = false, onClick = {
                    stack = stack.dropLast(1) + page.copy(page = page.page + 1)
                })
        }
        Box(Modifier.weight(1f)) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(10.dp))
                        Text("「${rule.title}」运行中…",
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                error.isNotBlank() -> Box(
                    Modifier.fillMaxSize().padding(24.dp),
                    contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(error, color = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.height(12.dp))
                        YzPrimaryButton("重试", onClick = { load(page) })
                    }
                }
                items.isEmpty() -> Box(
                    Modifier.fillMaxSize().padding(24.dp),
                    contentAlignment = Alignment.Center) {
                    Text("这一页没有条目，换个分类或下一页看看",
                        color = MaterialTheme.colorScheme.onSurface)
                }
                else -> HaikuoItemGrid(items) { item, inputText ->
                    when (val click = HaikuoClickRules.classify(item, rule)) {
                        is HaikuoClick.Play -> onPlay(click.title, click.url, click.headers)
                        is HaikuoClick.OpenPage -> stack = stack + click.page.copy(
                            keyword = inputText.ifBlank { click.page.keyword })
                        is HaikuoClick.Search -> stack = stack + HaikuoPage(
                            HaikuoPageKind.SEARCH,
                            "搜索：${inputText.ifBlank { click.keyword }}",
                            keyword = inputText.ifBlank { click.keyword })
                        is HaikuoClick.Notice ->
                            if (click.message.isNotBlank()) onNotice(click.message)
                    }
                }
            }
        }
    }
}

@Composable
private fun HaikuoItemGrid(
    list: List<HaikuoItem>,
    onClick: (HaikuoItem, String) -> Unit,
) {
    // 海阔条目形态分流：scroll/flex_button 抽横滑钮条，input 是真输入框
    // （提交把输入带进页面 keyword/input 全局），text_center 是分区标题，
    // blank/line 是间隔——都不混进海报网格冒充片子、不可点标题不冒充入口。
    val buttons = list.filter { it.isButton }
    val inputs = list.filter { it.isInput }
    val headers = list.filter { it.isHeader }
    val rest = list.filter { !it.isButton && !it.isInput && !it.isHeader && !it.isBlank }
    Column(Modifier.fillMaxSize()) {
        if (buttons.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = YzSpace.page, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                buttons.forEach { b ->
                    YzZoneChip(b.title, selected = false, onClick = { onClick(b, "") })
                }
            }
        }
        inputs.forEach { input ->
            var text by remember(input.title, input.url) { mutableStateOf("") }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = YzSpace.page, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = text, onValueChange = { text = it },
                    modifier = Modifier.weight(1f), singleLine = true,
                    placeholder = { Text(input.title.ifBlank { "输入关键词" }) })
                Button(enabled = text.isNotBlank(),
                    onClick = { onClick(input, text.trim()) }) { Text("搜索") }
            }
        }
        headers.forEach { header ->
            Text(header.title,
                modifier = Modifier.fillMaxWidth()
                    .padding(horizontal = YzSpace.page, vertical = 6.dp),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box(Modifier.weight(1f)) { HaikuoItemBody(rest) { onClick(it, "") } }
    }
}

@Composable
private fun HaikuoItemBody(list: List<HaikuoItem>, onClick: (HaikuoItem) -> Unit) {
    val picItems = list.filter { it.pic.isNotBlank() && !it.isInput }
    if (picItems.size >= list.size / 2 && list.size > 3) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.fillMaxSize().padding(horizontal = YzSpace.page),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(vertical = 10.dp),
        ) {
            gridItems(list) { item ->
                // 海报卡托液态玻璃：标题/描述不裸压壁纸，壁纸透出卡面。
                Column(Modifier
                    .yzLiquidGlass(MaterialTheme.colorScheme,
                        RoundedCornerShape(14.dp))
                    .clickable { onClick(item) }
                    .padding(8.dp)) {
                    if (item.pic.isNotBlank()) {
                        coil.compose.AsyncImage(
                            model = item.pic, contentDescription = null,
                            modifier = Modifier.fillMaxWidth().aspectRatio(0.72f)
                                .clip(RoundedCornerShape(11.dp)),
                            contentScale = ContentScale.Crop)
                    } else {
                        Box(
                            Modifier.fillMaxWidth().aspectRatio(0.72f)
                                .yzLiquidGlass(MaterialTheme.colorScheme,
                                    RoundedCornerShape(11.dp)),
                            contentAlignment = Alignment.Center) {
                            Text(item.title.take(2), fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    Spacer(Modifier.height(5.dp))
                    Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Medium)
                    if (item.desc.isNotBlank()) Text(item.desc, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    } else {
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = YzSpace.page),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 10.dp),
        ) {
            items(list) { item ->
                Row(
                    Modifier.fillMaxWidth()
                        .yzLiquidGlass(MaterialTheme.colorScheme, RoundedCornerShape(14.dp))
                        .clickable { onClick(item) }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (item.pic.isNotBlank()) {
                        coil.compose.AsyncImage(
                            model = item.pic, contentDescription = null,
                            modifier = Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)),
                            contentScale = ContentScale.Crop)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(item.title, fontWeight = FontWeight.Medium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (item.desc.isNotBlank()) Text(item.desc,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    SvgIcon("chevron", null, Modifier.size(17.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
