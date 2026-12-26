package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.ui.YzBottomSheet

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.data.ContentKind
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.reader.ReaderProtocol
import dev.yingzhou.app.ui.selection.SelectionPanel
import dev.yingzhou.app.ui.selection.SelectionRules
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import dev.yingzhou.app.ui.selection.SelectionIcon
import androidx.compose.foundation.interaction.MutableInteractionSource
import dev.yingzhou.app.ui.rememberYzTapHaptic
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.yingzhou.app.data.PyShelfRules
import dev.yingzhou.app.data.PyShelfStore
import dev.yingzhou.app.ui.YzGlassIconTile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.yingzhou.app.ui.yzPressScale
import dev.yingzhou.app.ui.yzLiquidGlass
import dev.yingzhou.app.ui.yzLiquidGlassBackdrop

/** Metadata/directory stage. Only an explicit chapter or full-album click opens the document. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderEntryScreen(item: PlaybackItem, onSelect: (Int, Int) -> Unit, onBack: () -> Unit,
    onFavorite: () -> Unit, favorite: Boolean) {
    val text = ReaderProtocol.kind(item) == ContentKind.TEXT
    var synopsis by remember(item.sourceId, item.vodId) { mutableStateOf(false) }
    // py 小说/漫画独立书架：与阅读专区书架、影片收藏分开。
    // 加入/移出只动 PyShelfStore；选章时回写章节进度（不在架不写）。
    val context = LocalContext.current
    val pyShelf = remember(context) { PyShelfStore.get(context) }
    val scope = rememberCoroutineScope()
    var onPyShelf by remember(item.sourceId, item.vodId) { mutableStateOf<Boolean?>(null) }
    var showPyShelf by remember(item.sourceId, item.vodId) { mutableStateOf(false) }
    var shelfMessage by remember(item.sourceId, item.vodId) { mutableStateOf("") }
    LaunchedEffect(item.sourceId, item.vodId) {
        onPyShelf = withContext(Dispatchers.IO) {
            runCatching { pyShelf.contains(item.sourceId, item.vodId) }.getOrDefault(false)
        }
    }
    // 正文退出弹窗加入书架后回到详情：已在架状态必须同步刷新，
    // 不能还显示「加入书架」让人再点一次。
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        scope.launch {
            onPyShelf = withContext(Dispatchers.IO) {
                runCatching { pyShelf.contains(item.sourceId, item.vodId) }
                    .getOrDefault(onPyShelf ?: false)
            }
        }
    }
    fun togglePyShelf() {
        val currently = onPyShelf ?: return
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    if (currently) pyShelf.remove(item.sourceId, item.vodId)
                    else {
                        pyShelf.add(PyShelfStore.Entry(
                            sourceId = item.sourceId, vodId = item.vodId,
                            title = item.title, pic = item.vod.vodPic,
                            remarks = item.vod.vodRemarks, typeName = item.vod.typeName,
                            kind = if (text) PyShelfRules.KIND_NOVEL else PyShelfRules.KIND_COMIC,
                            groupIndex = item.groupIndex, episodeIndex = item.episodeIndex,
                            episodeName = item.episodeName,
                        )); true
                    }
                }.getOrDefault(false)
            }
            if (ok) {
                onPyShelf = !currently
                shelfMessage = if (currently) "已移出书阁" else "已加入书阁"
            } else shelfMessage = "书架保存失败，请重试"
        }
    }
    val declared = remember(item.vod.vodRemarks) { SelectionRules.declaredCount(item.vod.vodRemarks) }
    BackHandler(onBack = onBack)
    Scaffold(
        // 顶部只垫一次：页头/TopAppBar 自带状态栏安全区，Scaffold 不再叠一层空区（哥哥 2026-12-26）。
        contentWindowInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom),containerColor = Color.Transparent, topBar = {
        // 四专区统一页头（阅读专区眉题+页名+真实类型副题），不再 TopAppBar 一张脸。
        dev.yingzhou.app.ui.YzZoneHeader(
            zone = dev.yingzhou.app.ui.YzZone.READING,
            pageTitle = if (text) "小说详情" else "漫画与图集详情",
            subtitle = item.vod.typeName,
            leading = {
                val backInteraction = remember { MutableInteractionSource() }
                IconButton(onClick = onBack, interactionSource = backInteraction,
                    modifier = Modifier.size(48.dp).yzPressScale(backInteraction, .9f)) {
                    Icon(dev.yingzhou.app.ui.appGlyph("arrow"), "返回列表", Modifier.size(22.dp))
                }
            }) {
                // 书阁：加入/移出 + 打开书架（查看/继续/移除）。
                val shelfInteraction = remember { MutableInteractionSource() }
                val shelfHaptic = rememberYzTapHaptic()
                TextButton(onClick = { shelfHaptic(); togglePyShelf() },
                    interactionSource = shelfInteraction, enabled = onPyShelf != null,
                    modifier = Modifier.heightIn(min = 48.dp).yzPressScale(shelfInteraction, .94f)) {
                    YzGlassIconTile(
                        glyph = if (onPyShelf == true) "bookmark-filled" else "bookmark",
                        seed = "py-shelf-${if (text) "novel" else "comic"}",
                        size = 26.dp, active = onPyShelf == true)
                    Spacer(Modifier.width(4.dp))
                    Text(if (onPyShelf == true) "已在书架" else "加入书架")
                }
                IconButton(onClick = { showPyShelf = true },
                    modifier = Modifier.size(48.dp)) {
                    Icon(dev.yingzhou.app.ui.appGlyph("library"), "打开书阁",
                        Modifier.size(22.dp))
                }
                // 收藏是本页次主行动：心形图标+文案双信号（旧版纯文字，
                // 已收藏与未收藏只差一个字），落点轻触感确认。
                val favInteraction = remember { MutableInteractionSource() }
                val favHaptic = rememberYzTapHaptic()
                TextButton(onClick = { favHaptic(); onFavorite() },
                    interactionSource = favInteraction,
                    modifier = Modifier.heightIn(min = 48.dp).yzPressScale(favInteraction, .94f)) {
                    Icon(dev.yingzhou.app.ui.appGlyph(if (favorite) "heart-filled" else "heart"),
                        null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (favorite) "已收藏" else "收藏")
                }
        }
    }) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val compact = maxHeight < 460.dp
            val metadataLimit = maxHeight * .28f
            Column(Modifier.fillMaxSize()
                .yzLiquidGlassBackdrop(MaterialTheme.colorScheme)) {
                // 元信息托液态玻璃卡：壁纸透出、书名/备注不裸压壁纸。
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
                    .heightIn(max = metadataLimit).verticalScroll(rememberScrollState())
                    .yzLiquidGlass(
                        MaterialTheme.colorScheme,
                        androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (!compact) ReadingCover(item.vod.vodPic, item.title, Modifier.width(54.dp).height(74.dp), item.vod.vodPicHeaders)
                    Column(Modifier.weight(1f).padding(start = if (compact) 0.dp else 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(item.title, style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(item.vod.vodRemarks.ifBlank { if (text) "选择章节开始阅读" else "每话一项 · 每集打开完整图集" },
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    SelectionIcon(dev.yingzhou.app.ui.appGlyph("info"), "查看简介与书籍信息", { synopsis = true })
                }
                if (shelfMessage.isNotBlank()) Text(shelfMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
                SelectionPanel(item.groups, item.groupIndex, item.episodeIndex,
                    { group, episode ->
                        // 选章即回写 书阁进度（不在架时 recordProgress 不写）。
                        scope.launch(Dispatchers.IO) {
                            runCatching {
                                pyShelf.recordProgress(item.sourceId, item.vodId, group, episode,
                                    item.groups.getOrNull(group)?.episodes
                                        ?.getOrNull(episode)?.name.orEmpty())
                            }
                        }
                        onSelect(group, episode)
                    },
                    modifier = Modifier.fillMaxWidth().weight(1f), title = if (text) "章节目录" else "话数 / 图集",
                    unit = if (text) "章" else "话", preferList = true,
                    stateKey = "reader:${item.sourceId}:${item.vodId}", declaredCount = declared)
            }
        }
    }
    if (synopsis) YzBottomSheet(onDismissRequest = { synopsis = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().fillMaxHeight(.8f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(item.title, style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                val closeInteraction = remember { MutableInteractionSource() }
                IconButton(onClick = { synopsis = false }, interactionSource = closeInteraction,
                    modifier = Modifier.size(48.dp).yzPressScale(closeInteraction, .9f)) {
                    Icon(dev.yingzhou.app.ui.appGlyph("close"), "关闭简介", Modifier.size(22.dp))
                }
            }
            Text(item.vod.typeName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            Text(item.vod.vodRemarks, style = MaterialTheme.typography.bodyMedium)
            ReaderSectionHeader("简介", "来自当前书源的真实简介")
            Text(android.text.Html.fromHtml(item.vod.vodContent, android.text.Html.FROM_HTML_MODE_LEGACY).toString().ifBlank { "暂无简介" },
                style = MaterialTheme.typography.bodyLarge)
        }
    }
    if (showPyShelf) YzBottomSheet(onDismissRequest = { showPyShelf = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().fillMaxHeight(.85f)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                YzGlassIconTile(glyph = "book", seed = "py-shelf", size = 34.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("书阁", style = MaterialTheme.typography.titleLarge)
                    Text("小说/漫画独立书架，与阅读专区书架分开",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { showPyShelf = false },
                    modifier = Modifier.size(48.dp)) {
                    Icon(dev.yingzhou.app.ui.appGlyph("close"), "关闭书架",
                        Modifier.size(22.dp))
                }
            }
            PyShelfBody(
                onContinue = { entry ->
                    showPyShelf = false
                    if (entry.sourceId == item.sourceId && entry.vodId == item.vodId) {
                        // 本书继续：直接打开上次章节。
                        onSelect(entry.groupIndex, entry.episodeIndex)
                    } else {
                        // 他书继续：走导航根 openRecorded 同一链路（恢复站源后
                        // 带章节坐标进目录位），不在本页硬切源。
                        dev.yingzhou.app.convenience.AppEntry.request(
                            dev.yingzhou.app.convenience.AppEntry.Request.Detail(
                                entry.sourceId, entry.vodId, resume = true,
                                group = entry.groupIndex, episode = entry.episodeIndex))
                    }
                },
                modifier = Modifier.weight(1f),
                refreshKey = showPyShelf,
            )
        }
    }
}
