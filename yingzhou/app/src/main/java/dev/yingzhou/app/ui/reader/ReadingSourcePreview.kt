package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.ui.YzBottomSheet

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.data.HomeData
import dev.yingzhou.app.reader.legado.DiscoverItem
import dev.yingzhou.app.ui.appearance.pageAppearanceColor
import dev.yingzhou.app.ui.player.RecommendationResolver
import dev.yingzhou.app.ui.player.SearchSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Long-press a source: full Archive-style discovery preview of that source
 * (real menu facets, capsules and sample books) without switching to it.
 * Tap remains switch. Load failure shows a diagnostic, never a blank sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReadingSourcePreview(
    source: SearchSource,
    isCurrent: Boolean,
    dismiss: () -> Unit,
    switch: () -> Unit,
) {
    var home by remember(source.id) { mutableStateOf<HomeData?>(null) }
    var failure by remember(source.id) { mutableStateOf("") }
    var loading by remember(source.id) { mutableStateOf(true) }
    LaunchedEffect(source.id) {
        loading = true; failure = ""
        try {
            home = withTimeout(35_000) {
                withContext(Dispatchers.IO) {
                    val resolver = RecommendationResolver(source.snapshot)
                    try { resolver.catalogHome() }
                    finally { try { resolver.close() } catch (_: Exception) { } }
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            failure = readingStructureDiagnostic(e.message)
                ?: "发现页预览加载失败：${e.message?.take(120) ?: "书源未响应"}；轻按仍可切换后重试"
        } finally { loading = false }
    }
    val widgets = remember(home) { DiscoverItem.parse(home?.exploreItems.orEmpty()) }
    val filters = remember(widgets, home) { discoveryFilters(widgets, home?.classes.orEmpty()) }
    val c = MaterialTheme.colorScheme
    YzBottomSheet(onDismissRequest = dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().fillMaxHeight(.88f).navigationBarsPadding()
            .padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(source.name, style = MaterialTheme.typography.titleLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOf(source.groupName.ifBlank { "未分组" },
                        if (source.searchable) "可搜索" else "无搜索",
                        if (isCurrent) "✓ 当前书源" else "预览中，未切换").joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                }
                IconButton(dismiss, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
                    Icon(dev.yingzhou.app.ui.appGlyph("close"), "关闭预览") }
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.weight(1f).fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(pageAppearanceColor(true, c.surface.copy(alpha = .8f)))
                .padding(12.dp)) {
                when {
                    loading -> Column(Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(Modifier.size(28.dp))
                        Spacer(Modifier.height(10.dp))
                        Text("正在加载该书源发现页样式…", style = MaterialTheme.typography.bodyMedium)
                    }
                    failure.isNotBlank() -> ReaderEmptyState("预览加载失败", failure,
                        modifier = Modifier.verticalScroll(rememberScrollState()))
                    else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(source.name, Modifier.weight(1f),
                                style = MaterialTheme.typography.titleMedium, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            Icon(dev.yingzhou.app.ui.appGlyph("expand"), null, Modifier.size(18.dp))
                            Spacer(Modifier.width(14.dp))
                            Icon(dev.yingzhou.app.ui.appGlyph("search"), "搜索", Modifier.size(20.dp))
                            Spacer(Modifier.width(14.dp))
                            Text("A^Z", style = MaterialTheme.typography.labelLarge)
                            Spacer(Modifier.width(14.dp))
                            Icon(dev.yingzhou.app.ui.appGlyph("user"), "登录（我的）", Modifier.size(20.dp))
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                            filters.inline.forEach { item ->
                                Text("${item.label}: ${item.initial}", style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                            }
                            if (filters.facets.size > 1) Text("浏览: ${filters.facets.first().title}",
                                style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                            Text("布局: 紧凑", style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                        }
                        val firstFacet = filters.facets.firstOrNull()
                        if (firstFacet != null) Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            firstFacet.entries.take(24).forEachIndexed { chipIndex, item ->
                                Surface(shape = RoundedCornerShape(999.dp),
                                    color = if (chipIndex == 0) c.primary else androidx.compose.ui.graphics.Color.Transparent) {
                                    Text(readerChoiceLabel(item.label, chipIndex == 0),
                                        Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                        color = if (chipIndex == 0) c.onPrimary else c.onSurface,
                                        style = MaterialTheme.typography.titleSmall, maxLines = 1)
                                }
                            }
                        }
                        val samples = home?.list.orEmpty().take(6)
                        if (samples.isEmpty()) ReaderEmptyState("首页暂无书目",
                            "该源首页未直接给出书目，切换后按分类加载。")
                        samples.forEach { book ->
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                .background(pageAppearanceColor(true, c.surface.copy(alpha = .72f)))
                                .padding(14.dp)) {
                                ReadingCover(book.vodPic, book.vodName, Modifier.width(92.dp).height(123.dp)
                                    .align(Alignment.CenterVertically), book.vodPicHeaders)
                                Column(Modifier.weight(1f).padding(start = 14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(book.vodName, style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (book.author.isNotBlank()) Text("作者：${book.author}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = c.onSurfaceVariant, maxLines = 1)
                                    val tags = (listOf(book.wordCount) +
                                        book.vodRemarks.split('·', '/', ' ', '，', ','))
                                        .map { it.trim() }.filter { it.isNotBlank() }.distinct().take(4)
                                    if (tags.isNotEmpty()) Row(
                                        Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        tags.forEach { tag ->
                                            Surface(shape = RoundedCornerShape(999.dp),
                                                color = c.primaryContainer.copy(alpha = .55f)) {
                                                Text(tag, Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = c.primary, maxLines = 1)
                                            }
                                        }
                                    }
                                    if (book.latest.isNotBlank()) Text("最新：${book.latest}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = c.onSurfaceVariant, maxLines = 1,
                                        overflow = TextOverflow.Ellipsis)
                                    if (book.vodContent.isNotBlank()) Text(
                                        android.text.Html.fromHtml(book.vodContent.take(1000),
                                            android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim(),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = c.onSurfaceVariant, maxLines = 3,
                                        overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = dismiss, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text("关闭") }
                Button(onClick = switch, enabled = !isCurrent, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                    Text(if (isCurrent) "✓ 已是当前书源" else "切换到该书源")
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
