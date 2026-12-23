package dev.yingzhou.app.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.LocalSource
import dev.yingzhou.app.data.LocalSourceKind
import dev.yingzhou.app.data.LocalSourceStore
import dev.yingzhou.app.reader.ReadingSourceClassifier
import dev.yingzhou.app.ui.SvgIcon
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.yingzhou.app.data.getBooleanSafe

internal data class SitePickerSite(val id: String, val name: String, val type: String,
    val badge: String = "")
private data class SitePickerCatalog(val group: String = "", val entries: List<LocalSource> = emptyList(),
    val sites: List<SitePickerSite> = emptyList())

@Composable
internal fun SitePickerContent(onDismiss: () -> Unit, onSelected: () -> Unit, onManage: () -> Unit,
    onContentsChanged: () -> Unit) {
    val repo = AppGraph.content.subscriptions
    val state by repo.state.collectAsState()
    val local = LocalSourceStore.get(LocalContext.current)
    val localState by local.state.collectAsState()
    val group = repo.selectedConfigId()
    val isLocal = group == "local"
    var query by remember(group) { mutableStateOf("") }
    val layoutPrefs = LocalContext.current.getSharedPreferences("site_dialog_layout", 0)
    var grid by rememberSaveable { mutableStateOf(layoutPrefs.getBooleanSafe("grid", true)) }
    var category by remember(group) { mutableStateOf("") }
    var sorting by remember(group) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember(group) { mutableStateOf("") }
    var deleting by remember(group) { mutableStateOf<SitePickerSite?>(null) }
    val scope = rememberCoroutineScope()
    val drag = remember(group) { SitePickerDragState() }
    val listState = rememberLazyListState()
    var listTop by remember { mutableFloatStateOf(0f) }
    val edge = with(LocalDensity.current) { 64.dp.toPx() }
    val step = with(LocalDensity.current) { 16.dp.toPx() }
    LaunchedEffect(Unit) { repo.awaitLoaded(); local.awaitLoaded() }
    val catalog by produceState(SitePickerCatalog(), group, localState.entries, state.configs) {
        val entries = localState.entries
        value = withContext(Dispatchers.IO) {
            val sites = if (group == "local") entries.filter { source ->
                source.kind != LocalSourceKind.PYTHON ||
                    ReadingSourceClassifier.local(source.name, source.path) != ReadingSourceClassifier.Group.NOVEL
            }.map { SitePickerSite(it.id, it.name, it.kind.name) }
            else state.configs.firstOrNull { it.id == group }?.sites.orEmpty().filter { source ->
                ReadingSourceClassifier.classify(source.name, source.api) != ReadingSourceClassifier.Group.NOVEL
            }.map {
                SitePickerSite(it.id, it.name, it.kind.name,
                    dev.yingzhou.app.player.PlaybackChainRules.siteBadge(it.kind.name, it.needsPanConfig))
            }
            SitePickerCatalog(group, entries, sites)
        }
    }
    val catalogReady = catalog.group == group && (!isLocal || catalog.entries == localState.entries)
    val sites = if (catalogReady) catalog.sites else emptyList()
    val types = sites.map { it.siteLabel().family }.distinct()
    val shown = sites.filter { (query.isBlank() || it.name.contains(query.trim(), true)) &&
        (sorting || category.isEmpty() || category !in types || category == it.siteLabel().family) }
    val active = if (isLocal) localState.selectedId else state.selectedSiteId
    val enabled = !busy && catalogReady && state.loaded && (!isLocal || (localState.loaded && localState.error.isBlank()))
    // Even whitespace is a non-empty search: no reorder while the search field contains text.
    val canSort = isLocal && sorting && query.isEmpty() && enabled && deleting == null
    val latestCanSort by rememberUpdatedState(canSort)
    val latestEntries by rememberUpdatedState(localState.entries)
    val latestSites by rememberUpdatedState(sites)
    val latestChanged by rememberUpdatedState(onContentsChanged)
    val displayed = if (drag.id != null && canSort) {
        val byId = shown.associateBy { it.id }
        drag.ids.mapNotNull { byId[it] }
    } else shown

    fun saveOrder(visibleOrder: List<String>, original: List<LocalSource>) {
        if (!canSort || busy) return
        val visible = sites.map { it.id }
        busy = true; error = ""
        scope.launch {
            try {
                check(local.state.value.entries == original) { "站源列表已变化，请重试" }
                val ids = sitePickerFullOrder(original.map { it.id }, visible, visibleOrder)
                local.reorder(ids)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "排序保存失败，原顺序已保留，请重试" }
            finally { busy = false }
        }
    }
    fun finishDrag() {
        val original = drag.originalEntries
        val ids = drag.ids.toList()
        val save = drag.id != null && latestCanSort && original == latestEntries && ids != latestSites.map { it.id }
        drag.cancel()
        if (save) saveOrder(ids, original)
    }
    fun move(id: String, delta: Int) {
        if (!canSort || drag.id != null) return
        val ids = sites.map { it.id }.toMutableList()
        val from = ids.indexOf(id)
        val to = from + delta
        if (from >= 0 && to in ids.indices) {
            ids.add(to, ids.removeAt(from))
            saveOrder(ids, localState.entries)
        }
    }
    LaunchedEffect(canSort, localState.entries) {
        if (!canSort || (drag.id != null && drag.originalEntries != localState.entries)) drag.cancel()
    }
    LaunchedEffect(drag.id) {
        while (drag.id != null) {
            withFrameNanos { }
            if (!latestCanSort || latestEntries != drag.originalEntries) { drag.cancel(); break }
            val info = listState.layoutInfo
            val delta = when {
                drag.pointerY < info.viewportStartOffset + edge -> -step
                drag.pointerY > info.viewportEndOffset - edge -> step
                else -> 0f
            }
            if (delta != 0f) listState.scrollBy(delta)
            drag.hitTest(listState.layoutInfo)
        }
    }
    // 弹层高度随内容收缩：列表只设上限（LazyColumn 少量内容自收缩），
    // 不按固定行高估算，避免字体放大/行高变化时估算失准；上限随屏高收紧防小屏溢出。
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    val listMaxHeightDp = minOf(460, (screenHeightDp * 0.52f).toInt().coerceAtLeast(120))
    val busyEscape = dev.yingzhou.app.ui.rememberBusyEscape(busy)
    PickerDialog("切换站源", onDismiss = { if ((!busy || busyEscape) && drag.id == null) onDismiss() },
        compact = true, adaptiveHeight = true) {
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Surface(Modifier.weight(1f), shape = dev.yingzhou.app.ui.YzShape.prowControl,
                color = dev.yingzhou.app.ui.appearance.pageAppearanceColor(true, MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f))) {
                BasicTextField(query, { query = it; drag.cancel() },
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { contentDescription = "搜索站源" },
                    singleLine = true, enabled = !busy && drag.id == null,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    decorationBox = { innerTextField ->
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(dev.yingzhou.app.ui.appGlyph("search"), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Box(Modifier.weight(1f)) {
                                if (query.isEmpty()) Text("搜索站源", style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                innerTextField()
                            }
                            if (query.isNotEmpty()) IconButton(onClick = { query = "" }, modifier = Modifier.size(48.dp)) {
                                Icon(dev.yingzhou.app.ui.appGlyph("close"), "清空搜索", Modifier.size(16.dp))
                            }
                        }
                    })
            }
            if (!sorting) dev.yingzhou.app.ui.YzIconButton(
                if (grid) "list" else "grid",
                if (grid) "切换为列表" else "切换为网格",
                onClick = { grid = !grid; layoutPrefs.edit().putBoolean("grid", grid).apply() },
                enabled = !sorting && !busy && drag.id == null)
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            var filter by remember { mutableStateOf(false) }
            Box(Modifier.weight(1f)) {
                TextButton(onClick = { filter = true }, enabled = !sorting && types.size > 1,
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text("${category.takeIf { !sorting && it in types } ?: "全部"}  ${shown.size}", maxLines = 1,
                         overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!sorting && types.size > 1) Icon(dev.yingzhou.app.ui.appGlyph("expand"), "按类型筛选", Modifier.size(18.dp))
                }
                DropdownMenu(filter, { filter = false }) {
                    (listOf("") + types).forEach { label ->
                        val chosen = category == label
                        DropdownMenuItem(
                            text = { Text(dev.yingzhou.app.ui.medialist.InnerPageRules
                                .selectedLabel(label.ifBlank { "全部类型" }, chosen)) },
                            modifier = Modifier.heightIn(min = 48.dp)
                                .semantics { selected = chosen },
                            onClick = { filter = false; category = label })
                    }
                }
            }
            if (isLocal) FilledTonalButton(onClick = { sorting = !sorting; category = ""; drag.cancel(); error = "" },
                enabled = enabled && drag.id == null && (sorting || (sites.isNotEmpty() && query.isEmpty())),
                modifier = Modifier.heightIn(min = 48.dp),
                shape = dev.yingzhou.app.ui.YzShape.prowControl,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp)) {
                if (!sorting) { Icon(dev.yingzhou.app.ui.appGlyph("sort"), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
                Text(if (sorting) "完成" else "排序管理")
            } else TextButton(onClick = onManage, enabled = !busy) { Text("管理接口") }
        }
        if (isLocal && sorting && query.isNotEmpty()) Text("清空搜索后可拖动或上移 / 下移；删除需确认。",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp))
        else if (isLocal && sorting) Text("长按左侧拖动，点右侧菜单置顶或移动。",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp))
        if (busy || !catalogReady || !state.loaded || (isLocal && !localState.loaded)) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (busyEscape && deleting == null) dev.yingzhou.app.ui.BusyEscapeHint(
            Modifier.padding(vertical = 6.dp))
        val shownError = error.ifBlank { if (isLocal) localState.error else "" }
        if (shownError.isNotBlank()) Text(shownError, color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodySmall)
        fun selectSite(site: SitePickerSite) {
            if (!enabled || sorting || drag.id != null || deleting != null) return
            try {
                if (isLocal) { repo.selectConfig("local"); local.activate(site.id) }
                else repo.select(site.id)
                onSelected()
            } catch (_: Exception) { error = "站源选择失败，请重试" }
        }
        fun requestDelete(site: SitePickerSite) {
            if (isLocal && sorting && enabled && drag.id == null) { error = ""; deleting = site }
        }
        if (sorting && isLocal) {
            LazyColumn(Modifier.heightIn(max = listMaxHeightDp.dp).onGloballyPositioned { listTop = it.positionInRoot().y }, state = listState,
                verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 8.dp)) {
                items(displayed, key = { it.id }) { site ->
                    val index = if (drag.id == null) sites.indexOfFirst { it.id == site.id } else displayed.indexOfFirst { it.id == site.id }
                    SitePickerSortRow(site, site.id == active, index, sites.size, canSort, enabled && drag.id == null,
                        drag, listState, listTop,
                        onStart = { y ->
                            if (latestCanSort && latestEntries == catalog.entries) drag.start(site.id, latestEntries,
                                latestSites.map { it.id }, listState.layoutInfo, y)
                        }, onEnd = { finishDrag() }, onMove = { move(site.id, it) }, onDelete = { requestDelete(site) })
                }
                if (displayed.isEmpty()) item {
                    SitePickerEmpty(sites.isEmpty(), onManage = onManage,
                        onClear = { query = ""; category = "" })
                }
            }
        } else if (grid) {
            // 横屏多列（内页统一规则）；一行是一个完整 chunk，行高取最高卡。
            val gridColumns = dev.yingzhou.app.ui.medialist.InnerPageRules
                .sheetColumns(LocalConfiguration.current.screenWidthDp)
            LazyColumn(Modifier.heightIn(max = listMaxHeightDp.dp), contentPadding = PaddingValues(bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(shown.chunked(gridColumns), key = { it.first().id }) { pair ->
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { site -> key(site.id) {
                            SitePickerCard(site, site.id == active, true, enabled, { selectSite(site) },
                                Modifier.weight(1f).fillMaxHeight())
                        } }
                        repeat(gridColumns - pair.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                if (shown.isEmpty()) item {
                    SitePickerEmpty(sites.isEmpty(),
                        onManage = onManage,
                        onClear = { query = ""; category = "" })
                }
            }
        } else {
            LazyColumn(Modifier.heightIn(max = listMaxHeightDp.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 8.dp)) {
                items(shown, key = { it.id }) { site ->
                    SitePickerCard(site, site.id == active, grid = false, enabled = enabled,
                        onSelect = { selectSite(site) })
                }
                if (shown.isEmpty()) item {
                    SitePickerEmpty(sites.isEmpty(), onManage = onManage,
                        onClear = { query = ""; category = "" })
                }
            }
        }
    }
    deleting?.let { site ->
        AlertDialog(onDismissRequest = { if (!busy || busyEscape) { deleting = null; error = "" } }, title = { Text("删除这个站源？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("将从本地列表移除「${site.name}」。" +
                        if (site.id == active) "当前选择会清空，请重新选择站源。脚本保留供后台播放与历史使用，不会再次自动导入。"
                        else "脚本保留供后台播放与历史使用，不会再次自动导入。")
                    if (busyEscape) dev.yingzhou.app.ui.BusyEscapeHint()
                    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                }
            }, confirmButton = {
                TextButton(enabled = !busy, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                    if (!busy) {
                        busy = true; error = ""
                        scope.launch {
                            try {
                                sitePickerRemove(site.id, activeId = {
                                    if (repo.selectedConfigId() == "local") local.state.value.selectedId else ""
                                }, remove = { local.remove(it) }, onContentsChanged = {
                                    // The delete is already committed; a host refresh failure is not a failed delete.
                                    try { latestChanged() }
                                    catch (e: CancellationException) { throw e }
                                    catch (_: Exception) { error = "站源已删除，首页刷新失败，请重新选择站源" }
                                })
                                deleting = null
                            } catch (e: CancellationException) { throw e }
                            catch (_: Exception) { error = "删除失败，原站源已保留，请重试" }
                            finally { busy = false }
                        }
                    }
                }) { Text(if (busy) "删除中…" else "确认删除") }
            }, dismissButton = { TextButton(enabled = !busy || busyEscape,
                modifier = Modifier.heightIn(min = 48.dp),
                onClick = { deleting = null; error = "" }) { Text("取消") } })
    }
}

@Composable
private fun SitePickerEmpty(
    noSites: Boolean,
    onManage: (() -> Unit)? = null,
    onClear: (() -> Unit)? = null,
) {
    // 空状态给下一步：无站源去管理接口、无匹配清搜索与类型筛选，不裸摆一句话。
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            if (noSites) "暂无首页站源" else "没有匹配的站源",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
        )
        Text(
            if (noSites) "纯小说源已归入底栏「阅读」；视频站源在接口管理里导入后会出现在这里。"
            else "换个关键词，或清空搜索与类型筛选查看全部站源。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (noSites && onManage != null) {
            TextButton(onClick = onManage, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("去管理接口")
            }
        } else if (!noSites && onClear != null) {
            TextButton(onClick = onClear, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("清空搜索与筛选")
            }
        }
    }
}
