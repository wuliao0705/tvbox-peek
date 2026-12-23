package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.ui.YzBottomSheet

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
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
import dev.yingzhou.app.ui.yzPressScale

/** Metadata/directory stage. Only an explicit chapter or full-album click opens the document. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderEntryScreen(item: PlaybackItem, onSelect: (Int, Int) -> Unit, onBack: () -> Unit,
    onFavorite: () -> Unit, favorite: Boolean) {
    val text = ReaderProtocol.kind(item) == ContentKind.TEXT
    var synopsis by remember(item.sourceId, item.vodId) { mutableStateOf(false) }
    val declared = remember(item.vod.vodRemarks) { SelectionRules.declaredCount(item.vod.vodRemarks) }
    BackHandler(onBack = onBack)
    Scaffold(containerColor = Color.Transparent, topBar = {
        TopAppBar(title = { Text(if (text) "小说详情" else "漫画与图集详情", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent), navigationIcon = {
                val backInteraction = remember { MutableInteractionSource() }
                IconButton(onClick = onBack, interactionSource = backInteraction,
                    modifier = Modifier.size(48.dp).yzPressScale(backInteraction, .9f)) {
                    Icon(dev.yingzhou.app.ui.appGlyph("arrow"), "返回列表", Modifier.size(22.dp))
                }
            }, actions = {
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
            })
    }) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val compact = maxHeight < 460.dp
            val metadataLimit = maxHeight * .28f
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().heightIn(max = metadataLimit).verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!compact) ReadingCover(item.vod.vodPic, item.title, Modifier.width(54.dp).height(74.dp), item.vod.vodPicHeaders)
                    Column(Modifier.weight(1f).padding(start = if (compact) 0.dp else 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(item.vod.vodRemarks.ifBlank { if (text) "选择章节开始阅读" else "每话一项 · 每集打开完整图集" },
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    SelectionIcon(dev.yingzhou.app.ui.appGlyph("info"), "查看简介与书籍信息", { synopsis = true })
                }
                SelectionPanel(item.groups, item.groupIndex, item.episodeIndex, onSelect,
                    modifier = Modifier.fillMaxWidth().weight(1f), title = if (text) "章节目录" else "话数 / 图集",
                    unit = if (text) "章" else "项", preferList = text,
                    stateKey = "${item.sourceId}:${item.vodId}", declaredCount = declared)
            }
        }
    }
    if (synopsis) YzBottomSheet(onDismissRequest = { synopsis = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().fillMaxHeight(.8f).verticalScroll(rememberScrollState()).padding(20.dp),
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
}
