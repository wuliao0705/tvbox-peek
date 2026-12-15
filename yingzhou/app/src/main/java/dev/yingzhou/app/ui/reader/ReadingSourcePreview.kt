package dev.yingzhou.app.ui.reader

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
    ModalBottomSheet(onDismissRequest = dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.88f).navigationBarsPadding()
            .padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(source.name, style = MaterialTheme.typography.titleLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOf(source.groupName.ifBlank { "未分组" },
                        if (source.searchable) "可搜索" else "无搜索",
                        if (isCurrent) "当前书源" else "预览中，未切换").joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                }
                IconButton(dismiss) { Icon(dev.yingzhou.app.ui.appGlyph("close"), "关闭预览") }
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.weight(1f).fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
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
                    failure.isNotBlank() -> Text(failure, style = MaterialTheme.typography.bodyMedium,
                        color = c.error, modifier = Modifier.verticalScroll(rememberScrollState()))
                    else -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        // Left rail preview: facet sections exactly as discovery shows them.
                        Column(Modifier.width(92.dp).fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            discoveryRailSections(filters).forEach { section ->
                                Text(section.title, Modifier.padding(top = 6.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = c.onSurfaceVariant)
                                section.facetIndices.forEach { index ->
                                    val facet = filters.facets[index]
                                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                        .background(c.surfaceVariant.copy(alpha = .45f))
                                        .padding(horizontal = 8.dp, vertical = 7.dp)) {
                                        Text(facet.title, style = MaterialTheme.typography.labelLarge,
                                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text("${facet.entries.size} 项",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = c.onSurfaceVariant)
                                    }
                                }
                            }
                            if (filters.facets.isEmpty()) Text("无筛选器",
                                style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                        }
                        Column(Modifier.weight(1f).fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("发现", Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleMedium)
                                Icon(dev.yingzhou.app.ui.appGlyph("search"), "搜索", Modifier.size(20.dp))
                                Spacer(Modifier.width(10.dp))
                                Text("A^Z", style = MaterialTheme.typography.labelLarge, color = c.primary)
                                Spacer(Modifier.width(10.dp))
                                Icon(dev.yingzhou.app.ui.appGlyph("user"), "登录（我的）", Modifier.size(20.dp))
                            }
                            val firstFacet = filters.facets.firstOrNull()
                            if (firstFacet != null) Row(
                                Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                firstFacet.entries.take(24).forEach { item ->
                                    Surface(shape = RoundedCornerShape(50),
                                        color = c.primaryContainer.copy(alpha = .55f)) {
                                        Text(item.label, Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                            style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                    }
                                }
                            }
                            Text("分类 ${home?.classes?.size ?: 0} · 标签总览 ${discoveryTagTotal(filters)} · " +
                                "控件 ${filters.inline.size}",
                                style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                            val samples = home?.list.orEmpty().take(6)
                            if (samples.isEmpty()) Text("该源首页未直接给出书目，切换后按分类加载。",
                                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                            samples.forEach { book ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    ReadingCover(book.vodPic, book.vodName, Modifier.width(44.dp).height(58.dp))
                                    Column(Modifier.padding(start = 10.dp)) {
                                        Text(book.vodName, style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (book.author.isNotBlank()) Text(book.author,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = c.onSurfaceVariant, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = dismiss, modifier = Modifier.weight(1f)) { Text("关闭") }
                Button(onClick = switch, enabled = !isCurrent, modifier = Modifier.weight(1f)) {
                    Text(if (isCurrent) "已是当前书源" else "切换到该书源")
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
