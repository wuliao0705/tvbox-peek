package dev.yingzhou.app.ui.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.data.PyShelfRules
import dev.yingzhou.app.data.PyShelfStore
import dev.yingzhou.app.ui.YzConfirmDialog
import dev.yingzhou.app.ui.YzGlassIconTile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * py 小说/漫画独立书架列表（片库「书架」页签与 py 详情书架弹层共用）。
 * 与阅读专区书架分开：这里只放影视站源 py 小说/漫画，继续阅读
 * 带章节坐标直达目录位，移除只动 PyShelfStore 一份数据。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PyShelfBody(
    layout: dev.yingzhou.app.ui.medialist.MediaListLayout =
        dev.yingzhou.app.ui.medialist.MediaListLayout.THREE,
    onContinue: (PyShelfStore.Entry) -> Unit,
    modifier: Modifier = Modifier,
    refreshKey: Any? = null,
) {
    val context = LocalContext.current
    val store = remember(context) { PyShelfStore.get(context) }
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<PyShelfStore.Entry>?>(null) }
    var pendingRemove by remember { mutableStateOf<PyShelfStore.Entry?>(null) }
    var message by remember { mutableStateOf("") }
    // 书阁两区块：小说 / 漫画分开，加入哪类进哪区；选择跨重组保留。
    var sectionKind by rememberSaveable { mutableStateOf(PyShelfRules.KIND_NOVEL) }

    fun reload() {
        scope.launch {
            entries = withContext(Dispatchers.IO) {
                runCatching { store.entries() }.getOrDefault(emptyList())
            }
        }
    }
    LaunchedEffect(refreshKey) { reload() }

    pendingRemove?.let { target ->
        YzConfirmDialog(
            title = "移出书架？",
            body = "将把「${target.title}」从书阁移除，阅读专区书架与收藏不受影响。",
            confirmLabel = "移出",
            destructive = true,
            onConfirm = {
                pendingRemove = null
                scope.launch {
                    val removed = withContext(Dispatchers.IO) {
                        runCatching { store.remove(target.sourceId, target.vodId) }
                            .getOrDefault(false)
                    }
                    message = if (removed) "已移出书架" else "移出失败，请重试"
                    reload()
                }
            },
            onDismiss = { pendingRemove = null },
        )
    }

    Column(modifier.fillMaxSize()) {
        if (message.isNotBlank()) {
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
        when {
            entries == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            else -> {
                val all = entries!!
                val novels = PyShelfRules.section(all, PyShelfRules.KIND_NOVEL)
                val comics = PyShelfRules.section(all, PyShelfRules.KIND_COMIC)
                val shown = if (sectionKind == PyShelfRules.KIND_COMIC) comics else novels
                // 小说 / 漫画双区块页签，计数真实，点哪区看哪区。
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        Triple(PyShelfRules.KIND_NOVEL, "小说", novels.size),
                        Triple(PyShelfRules.KIND_COMIC, "漫画", comics.size),
                    ).forEach { (kind, label, count) ->
                        FilterChip(
                            selected = sectionKind == kind,
                            onClick = { sectionKind = kind },
                            label = { Text("$label · $count") },
                            modifier = Modifier.heightIn(min = 44.dp)
                                .semantics { contentDescription = "书阁${label}区，共 $count 部" },
                        )
                    }
                }
                if (shown.isEmpty()) {
                    Column(
                        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        YzGlassIconTile(
                            glyph = if (sectionKind == PyShelfRules.KIND_COMIC) "library" else "book",
                            seed = "py-shelf-$sectionKind", size = 48.dp)
                        Spacer(Modifier.height(10.dp))
                        Text(
                            if (sectionKind == PyShelfRules.KIND_COMIC) "漫画区还空着" else "小说区还空着",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            if (sectionKind == PyShelfRules.KIND_COMIC)
                                "在 py 漫画详情或正文退出时点「加入书架」，漫画就会进这里的漫画区。"
                            else
                                "在 py 小说详情或正文退出时点「加入书架」，小说就会进这里的小说区。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else if (layout.columns == 1) {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(shown, key = { it.key }) { entry ->
                            PyShelfRow(
                                entry = entry,
                                onContinue = { onContinue(entry) },
                                onRemove = { pendingRemove = entry },
                            )
                        }
                    }
                } else {
                    // 默认三卡一行（可切双列）：与历史/收藏同款等宽等高卡。
                    val columns = dev.yingzhou.app.ui.medialist.InnerPageRules.gridColumns(
                        androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp,
                        layout.columns)
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                        verticalArrangement = Arrangement.spacedBy(9.dp),
                    ) {
                        gridItems(shown, key = { it.key }) { entry ->
                            Box(Modifier.fillMaxHeight()) {
                                PyShelfGridCard(
                                    entry = entry,
                                    onContinue = { onContinue(entry) },
                                    onRemove = { pendingRemove = entry },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PyShelfRow(
    entry: PyShelfStore.Entry,
    onContinue: () -> Unit,
    onRemove: () -> Unit,
) {
    val comic = entry.kind == PyShelfRules.KIND_COMIC
    Surface(
        shape = RoundedCornerShape(ReaderHierarchy.CARD_RADIUS_DP.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .55f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ReadingCover(entry.pic, entry.title, Modifier.width(48.dp).height(66.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    YzGlassIconTile(
                        glyph = if (comic) "library" else "book",
                        seed = "py-shelf-${entry.kind}",
                        size = 26.dp,
                    )
                    Text(
                        PyShelfRules.kindLabel(entry.kind),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(entry.title, style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
                Text(
                    PyShelfRules.continueLabel(entry) +
                        entry.remarks.takeIf { it.isNotBlank() }
                            ?.let { " · $it" }.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Button(
                    onClick = onContinue,
                    modifier = Modifier.heightIn(min = 44.dp)
                        .semantics { contentDescription = "继续阅读 ${entry.title}" },
                ) { Text("继续") }
                TextButton(
                    onClick = onRemove,
                    modifier = Modifier.heightIn(min = 44.dp)
                        .semantics { contentDescription = "移出书架 ${entry.title}" },
                ) { Text("移出") }
            }
        }
    }
}

/** 书阁网格卡：封面全图（MediaPoster Fit 不裁）+ 标题图外两行 +
 *  进度说明固定区 + 底部行动固定区，与历史/收藏卡同高同式。 */
@Composable
private fun PyShelfGridCard(
    entry: PyShelfStore.Entry,
    onContinue: () -> Unit,
    onRemove: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.fillMaxWidth().fillMaxHeight().clip(shape)
            .background(Brush.linearGradient(listOf(
                c.primaryContainer.copy(alpha = .34f),
                c.surfaceContainerHigh.copy(alpha = .92f),
                c.surfaceContainerLow.copy(alpha = .96f))))
            .border(1.dp, c.outlineVariant.copy(alpha = .35f), shape)
            .clickable { onContinue() }.padding(8.dp),
    ) {
        Box {
            dev.yingzhou.app.ui.medialist.MediaPoster(
                entry.pic, entry.title, Modifier.fillMaxWidth(), badgeMinRows = 1)
            Box(
                Modifier.align(Alignment.TopStart).padding(5.dp).clip(RoundedCornerShape(8.dp))
                    .background(c.inverseSurface.copy(alpha = .72f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(PyShelfRules.kindLabel(entry.kind),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 11.sp),
                    fontWeight = FontWeight.Black, color = c.inverseOnSurface, maxLines = 1)
            }
        }
        Text(entry.title,
            Modifier.fillMaxWidth().padding(top = 6.dp).height(40.dp),
            style = MaterialTheme.typography.titleMedium.copy(
                lineHeight = 20.sp),
            fontWeight = FontWeight.Bold, color = c.onSurface,
            minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            PyShelfRules.continueLabel(entry) +
                entry.remarks.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(),
            Modifier.fillMaxWidth().height(32.dp),
            style = MaterialTheme.typography.bodySmall.copy(
                lineHeight = 16.sp),
            color = c.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(24.dp))
        Row(
            Modifier.fillMaxWidth().height(44.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Button(
                onClick = onContinue,
                modifier = Modifier.weight(1f).heightIn(min = 44.dp)
                    .semantics { contentDescription = "继续阅读 ${entry.title}" },
                contentPadding = PaddingValues(horizontal = 4.dp),
            ) { Text("继续", maxLines = 1) }
            TextButton(
                onClick = onRemove,
                modifier = Modifier.heightIn(min = 44.dp)
                    .semantics { contentDescription = "移出书架 ${entry.title}" },
                contentPadding = PaddingValues(horizontal = 4.dp),
            ) { Text("移出", maxLines = 1) }
        }
    }
}
