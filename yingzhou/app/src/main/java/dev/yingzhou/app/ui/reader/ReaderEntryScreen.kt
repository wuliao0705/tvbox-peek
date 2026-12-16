package dev.yingzhou.app.ui.reader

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
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Icon(dev.yingzhou.app.ui.appGlyph("arrow"), "返回列表", Modifier.size(22.dp))
                }
            }, actions = { TextButton(onClick = onFavorite) { Text(if (favorite) "已收藏" else "收藏") } })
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
    if (synopsis) ModalBottomSheet(onDismissRequest = { synopsis = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.8f).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(item.title, style = MaterialTheme.typography.titleLarge)
            Text(item.vod.typeName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            Text(item.vod.vodRemarks, style = MaterialTheme.typography.bodyMedium)
            Text("简介", style = MaterialTheme.typography.titleMedium)
            Text(android.text.Html.fromHtml(item.vod.vodContent, android.text.Html.FROM_HTML_MODE_LEGACY).toString().ifBlank { "暂无简介" },
                style = MaterialTheme.typography.bodyLarge)
        }
    }
}
