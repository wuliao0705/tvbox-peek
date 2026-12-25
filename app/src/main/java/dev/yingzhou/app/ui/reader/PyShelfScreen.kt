package dev.yingzhou.app.ui.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
@Composable
internal fun PyShelfBody(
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
            body = "将把「${target.title}」从 py 书架移除，阅读专区书架与收藏不受影响。",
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
            entries!!.isEmpty() -> Column(
                Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                YzGlassIconTile(glyph = "book", seed = "py-shelf", size = 48.dp)
                Spacer(Modifier.height(10.dp))
                Text("py 书架还空着", style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(
                    "在 py 小说/漫画详情点「加入书架」，就会出现在这里，" +
                        "与阅读专区书架分开存放。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(entries!!, key = { it.key }) { entry ->
                    PyShelfRow(
                        entry = entry,
                        onContinue = { onContinue(entry) },
                        onRemove = { pendingRemove = entry },
                    )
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
