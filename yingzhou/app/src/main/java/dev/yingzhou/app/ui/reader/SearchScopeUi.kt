package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.ui.yzOutlinedTextFieldColors

import dev.yingzhou.app.ui.YzShape

import dev.yingzhou.app.ui.YzBottomSheet

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.reader.BookUrlMatch
import dev.yingzhou.app.reader.MergedSearchHit
import dev.yingzhou.app.reader.SearchScope
import dev.yingzhou.app.reader.SearchSourceInfo
import dev.yingzhou.app.reader.UrlSourceCandidate
import dev.yingzhou.app.reader.availableSearchGroups
import dev.yingzhou.app.reader.searchScopeLabel
import dev.yingzhou.app.ui.player.SourceSearchResult

/** 独立搜索页的范围行：全部启用源 / 分组多选 / 单源临时 + 粘贴网址加书入口。 */
@Composable
internal fun SearchScopeRow(
    scope: SearchScope,
    sources: List<SearchSourceInfo>,
    onAll: () -> Unit,
    onPickGroups: () -> Unit,
    onPickSingle: () -> Unit,
    onPasteUrl: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            dev.yingzhou.app.ui.YzChip("全部启用源", selected = scope is SearchScope.All, onClick = onAll)
            dev.yingzhou.app.ui.YzChip(
                if (scope is SearchScope.Groups) "分组 · ${scope.names.size} 组" else "分组多选",
                selected = scope is SearchScope.Groups, onClick = onPickGroups)
            dev.yingzhou.app.ui.YzChip(
                if (scope is SearchScope.Single) "单源（临时）" else "单源",
                selected = scope is SearchScope.Single, onClick = onPickSingle)
            TextButton(onClick = onPasteUrl) { Text("粘贴网址加书") }
        }
        Text("搜索范围：${searchScopeLabel(scope, sources)}" +
            if (scope is SearchScope.Single) "，离开搜索页恢复上次范围" else "",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp))
    }
}

/** 分组多选表：勾选并集搜索；不勾任何组确认＝回退全部启用源（文案明示）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SearchGroupPickerSheet(
    sources: List<SearchSourceInfo>,
    current: Set<String>,
    dismiss: () -> Unit,
    confirm: (Set<String>) -> Unit,
) {
    val groups = remember(sources) { availableSearchGroups(sources) }
    var picked by remember(current) { mutableStateOf(current.intersect(groups.map { it.first }.toSet())) }
    YzBottomSheet(onDismissRequest = dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.7f).navigationBarsPadding()
            .padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("选择搜索分组", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold)
                TextButton(onClick = { picked = emptySet() }) { Text("清空") }
                IconButton(dismiss) { Icon(dev.yingzhou.app.ui.appGlyph("close"), "关闭分组选择") }
            }
            Text("只搜所选分组里启用且可搜的源；一个都不选则搜全部启用源。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (groups.isEmpty()) {
                Text("当前启用源没有分组信息，可用「全部启用源」或「单源」搜索。",
                    Modifier.padding(vertical = 24.dp), style = MaterialTheme.typography.bodyMedium)
            } else LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 8.dp)) {
                items(groups, key = { it.first }) { (name, count) ->
                    Row(Modifier.fillMaxWidth()
                        .clickable { picked = if (name in picked) picked - name else picked + name }
                        .heightIn(min = 52.dp).padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(name in picked, { picked = if (it) picked + name else picked - name })
                        Text(name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("$count 源", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Button(onClick = { confirm(picked) }, Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                Text(if (picked.isEmpty()) "搜全部启用源" else "搜所选 ${picked.size} 组")
            }
        }
    }
}

/** 单源临时搜索选源表：只定本次搜索范围，不切换发现页当前源、不持久化。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SearchSinglePickerSheet(
    sources: List<SearchSourceInfo>,
    currentId: String?,
    dismiss: () -> Unit,
    choose: (SearchSourceInfo) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val shown = remember(sources, query) {
        sources.filter { it.usable && (query.isBlank() ||
            it.name.contains(query, true) || it.groups.any { group -> group.contains(query, true) }) }
    }
    YzBottomSheet(onDismissRequest = dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.75f).navigationBarsPadding()
            .padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("只搜一个源（临时）", Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                IconButton(dismiss) { Icon(dev.yingzhou.app.ui.appGlyph("close"), "关闭单源选择") }
            }
            Text("只影响本次搜索，不切换发现页书源，离开搜索页恢复上次范围。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(query, { query = it.take(120) },
                Modifier.fillMaxWidth().padding(vertical = 8.dp), singleLine = true,
                shape = YzShape.prowControl, placeholder = { Text("搜索书源或分组") },
                leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("search"), null) }, colors = yzOutlinedTextFieldColors())
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 4.dp)) {
                items(shown, key = { it.id }) { source ->
                    Row(Modifier.fillMaxWidth().clickable { choose(source) }
                        .heightIn(min = 56.dp).padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(source.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = if (source.id == currentId) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface)
                            if (source.groups.isNotEmpty()) Text(source.groups.joinToString("、"),
                                style = MaterialTheme.typography.bodySmall, maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        RadioButton(source.id == currentId, onClick = { choose(source) })
                    }
                }
                if (shown.isEmpty()) item {
                    Text("没有启用且可搜的书源。", Modifier.padding(vertical = 24.dp),
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

/** 粘贴网址加书：输入详情页链接，反查命中后由调用方打开详情（详情页可加入书架）。 */
@Composable
internal fun PasteBookUrlDialog(
    busy: Boolean,
    message: String,
    dismiss: () -> Unit,
    submit: (String) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    val busyEscape = dev.yingzhou.app.ui.rememberBusyEscape(busy)
    AlertDialog(onDismissRequest = { if (!busy || busyEscape) dismiss() },
        title = { Text("粘贴网址加书") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("粘贴书籍详情页链接（带书名的分享文案也可以），" +
                    "会按书源的地址规则或域名反查能打开它的源。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(text, { text = it.take(2000) }, Modifier.fillMaxWidth(),
                    minLines = 2, maxLines = 4, shape = YzShape.prowControl,
                    placeholder = { Text("https://…") }, enabled = !busy, colors = yzOutlinedTextFieldColors())
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (busyEscape) dev.yingzhou.app.ui.BusyEscapeHint()
                if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = { submit(text) }, enabled = text.isNotBlank() && !busy) { Text("打开这本书") }
        },
        dismissButton = { TextButton(onClick = dismiss, enabled = !busy || busyEscape) { Text("取消") } })
}

/** 网址反查同级多命中时让用户挑源，不猜。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BookUrlAmbiguousSheet(
    match: BookUrlMatch.Ambiguous,
    dismiss: () -> Unit,
    choose: (UrlSourceCandidate) -> Unit,
) {
    YzBottomSheet(onDismissRequest = dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp)) {
            Text("多个书源都能打开这个网址", style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold)
            Text("${match.via.label}命中 ${match.candidates.size} 个源，选一个打开详情。",
                Modifier.padding(top = 4.dp, bottom = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            match.candidates.forEach { candidate ->
                Row(Modifier.fillMaxWidth().clickable { choose(candidate) }
                    .heightIn(min = 52.dp).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(candidate.name, Modifier.weight(1f), maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    Icon(dev.yingzhou.app.ui.appGlyph("expand"), null)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** 同书多源合并条点击后选源：每行一个来源，带最新章，点哪行开哪源的详情。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MergedHitSourceSheet(
    merged: MergedSearchHit<SourceSearchResult>,
    dismiss: () -> Unit,
    choose: (SourceSearchResult, String) -> Unit,
) {
    YzBottomSheet(onDismissRequest = dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp)) {
            Text(merged.primary.payload.vod.vodName, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("共 ${merged.sourceCount} 个来源，选一个打开详情。",
                Modifier.padding(top = 4.dp, bottom = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(merged.hits, key = { "${it.sourceId}\u0000${it.bookId}" }) { hit ->
                    Row(Modifier.fillMaxWidth()
                        .clickable { choose(hit.payload, hit.sourceName) }
                        .heightIn(min = 56.dp).padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(hit.sourceName.ifBlank { "书源" }, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            val detail = listOf(hit.payload.vod.latest, hit.payload.vod.updateTime)
                                .filter { it.isNotBlank() }.distinct().joinToString(" · ")
                            if (detail.isNotBlank()) Text(detail,
                                style = MaterialTheme.typography.bodySmall, maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (hit === merged.primary) Text("推荐",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
