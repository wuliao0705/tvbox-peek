package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.text.style.TextOverflow
import dev.yingzhou.app.ui.medialist.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.ui.player.SourceSearchResult
import dev.yingzhou.app.ui.player.PlayerSearchScope
import dev.yingzhou.app.ui.search.searchPageColor
import dev.yingzhou.app.ui.search.searchPanelColor

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onOpenDetail: (Vod) -> Unit = {},
    vm: SearchViewModel = viewModel(),
    onOpenSourceResult: ((SourceSearchResult) -> Unit)? = null,
    onStartResults: (() -> Unit)? = null,
    onOpenDiscover: (() -> Unit)? = null,
) {
    val showResults by vm.showResults.collectAsState()

    // Old call sites still get two mutually exclusive pages; navigation hosts use two routes.
    if (onStartResults == null && showResults) {
        SearchResultsScreen(vm, onBack = {}, onOpenDetail = onOpenDetail, onOpenSourceResult = onOpenSourceResult)
        return
    }

    // 输入页只关心来源列表，结果计数、进度等变化无需重新构建整个输入面板。
    val searchState = vm.state.collectAsState()
    val sources by remember(searchState) {
        derivedStateOf { searchState.value.sources }
    }

    val form by vm.form.collectAsState()
    val savedRecent by vm.recent.collectAsState()
    val catalogLoading by vm.catalogLoading.collectAsState()
    val catalogError by vm.catalogError.collectAsState()

    // 保持存储中的原始关键词和先后顺序，删除时仍使用原记录值。
    val recent = remember(savedRecent) {
        savedRecent.filter { it.isNotBlank() }.distinct()
    }

    var clearConfirm by rememberSaveable(recent.isEmpty()) {
        mutableStateOf(false)
    }

    val dismissInput = rememberDismissSearchInput()
    val ready = !catalogLoading && catalogError == null
    val needsSelection = form.scope == PlayerSearchScope.SELECTED && form.selected.isEmpty()
    val historyEnabled = ready && !needsSelection
    val currentKeyword = remember(form.keyword) { form.keyword.trim() }

    val submit: (String) -> Unit = { word ->
        // 直接交给 ViewModel，以提交时的实际范围、已选来源和快速选项为准。
        if (vm.submitSearch(word)) {
            dismissInput()
            onStartResults?.invoke()
        }
    }

    val back = {
        dismissInput()
        vm.cancelSearch()
        onBack()
    }

    val refresh: () -> Unit = {
        dismissInput()
        vm.refreshSources()
    }

    BackHandler(onBack = back)

    // 输入建议只来自本机历史（真实数据，不编造热门）：打字只做本地匹配，
    // 不发任何请求；点选一条才提交搜索。
    val suggestions = remember(recent, currentKeyword) {
        dev.yingzhou.app.ui.search.searchHistorySuggestions(recent, currentKeyword)
    }

    val catalogNotice = catalogError ?: if (ready && sources.isEmpty()) {
        "来源列表暂时为空，可尝试刷新来源。"
    } else {
        null
    }

    Scaffold(containerColor = Color.Transparent, topBar = { MediaTopBar("多源搜索", back) }) { padding ->
        LazyColumn(Modifier.fillMaxSize()
            .padding(padding)
            .consumeWindowInsets(padding)
            .background(searchPageColor(wallpaperThrough = true))
            .navigationBarsPadding()
            .imePadding(),
            contentPadding = PaddingValues(start = dev.yingzhou.app.ui.YzSpace.page, end = dev.yingzhou.app.ui.YzSpace.page, top = 12.dp, bottom = 24.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item(key = "search-form", contentType = "search-form-panel") {
                // 搜索区收进一张面板：关键词/范围/快速开关同组，不再整宽平铺。
                Column(Modifier.fillMaxWidth().shadow(3.dp, NightSailPanelShape)
                    .clip(NightSailPanelShape)
                    .background(searchPanelColor(wallpaperThrough = true))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0f), NightSailPanelShape)
                    .padding(vertical = 8.dp)) {
                    // 夜航大字页眉：kicker + 大标题 + 水痕，搜索框在其下放大。
                    Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp)
                        .semantics { heading() }) {
                        NightMasthead(kicker = "SEARCH · 多源夜航", title = "搜什么", titleSize = 34)
                    }
                    // 副题只报目录真实计数；打字不发请求，点「搜索」才搜，防卡死。
                    val (searchableCount, quickCount) = remember(sources) {
                        dev.yingzhou.app.ui.search.searchSourceCounts(sources)
                    }
                    Text(
                        when {
                            catalogLoading -> "正在准备搜索来源…"
                            searchableCount > 0 ->
                                "$searchableCount 个可搜索来源 · $quickCount 个快速源 · 点搜索才开始"
                            else -> "来源就绪后即可搜索 · 点搜索才开始"
                        },
                        Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    PlayerSearchForm(sources, form, vm::updateForm,
                        onSubmit = { submit(vm.form.value.keyword) },
                        onRefresh = vm::refreshSources, enabled = ready, wallpaperThrough = true)

                    if (catalogLoading) {
                        Column(
                            Modifier.fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                "正在加载搜索来源…",
                                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            LinearProgressIndicator(
                                Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(4.dp))
                            )
                        }
                    }
                }

                catalogNotice?.let { error ->
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth()
                        .clip(NightSailPanelShape)
                        .background(searchPanelColor(wallpaperThrough = true))
                        .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(error,
                            Modifier.weight(1f)
                                .padding(end = 8.dp)
                                .semantics { liveRegion = LiveRegionMode.Polite },
                            color = if (catalogError != null) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            style = MaterialTheme.typography.bodyMedium)
                        TextButton(
                            onClick = refresh,
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                        ) { Text("重试") }
                    }
                }
            }

            // C+D：发现榜单墙并入搜索发现区（底栏不占格，榜单墙本体保留）。
            if (onOpenDiscover != null) item(key = "search-discover", contentType = "search-discover-panel") {
                Row(Modifier.fillMaxWidth().shadow(3.dp, NightSailPanelShape).clip(NightSailPanelShape)
                    .background(searchPanelColor(wallpaperThrough = true))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = dev.yingzhou.app.ui.YzAlpha.border), NightSailPanelShape)
                    .clickable(role = Role.Button, onClickLabel = "打开发现榜单墙") { dismissInput(); onOpenDiscover() }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(dev.yingzhou.app.ui.appGlyph("library"), null,
                        Modifier.size(dev.yingzhou.app.ui.YzIcon.inline),
                        tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("发现 · 榜单墙", style = MaterialTheme.typography.titleMedium,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        Text("豆瓣 / TMDB 热门、高分与趋势，不搜也能逛",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("›", style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (suggestions.isNotEmpty()) item(
                key = "search-suggestions",
                contentType = "search-suggestions-panel",
            ) {
                Column(Modifier.fillMaxWidth().shadow(3.dp, NightSailPanelShape).clip(NightSailPanelShape)
                    .background(searchPanelColor(wallpaperThrough = true))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = dev.yingzhou.app.ui.YzAlpha.border), NightSailPanelShape)
                    .padding(vertical = 8.dp)) {
                    Text("历史建议",
                        Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 2.dp)
                            .semantics { heading() },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    suggestions.forEachIndexed { suggestionIndex, word ->
                        key(word) {
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .clickable(enabled = historyEnabled, role = Role.Button,
                                    onClickLabel = "搜索历史建议",
                                    onClick = { submit(word) })
                                .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    nightIndexText(suggestionIndex),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = .5f),
                                    maxLines = 1,
                                )
                                Text(word, Modifier.weight(1f), maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (historyEnabled) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                            .copy(alpha = dev.yingzhou.app.ui.YzAlpha.disabled)
                                    })
                                Icon(
                                    dev.yingzhou.app.ui.appGlyph("search"),
                                    contentDescription = null,
                                    modifier = Modifier.size(dev.yingzhou.app.ui.YzIcon.inline),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            if (recent.isEmpty()) item(
                key = "search-tips",
                contentType = "search-help-panel",
            ) {
                Column(Modifier.fillMaxWidth().shadow(3.dp, NightSailPanelShape).clip(NightSailPanelShape)
                    .background(searchPanelColor(wallpaperThrough = true)).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("怎么搜更准",
                        Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    Text("输入片名、演员或导演名；先用「当前接口」，找不到再切「全部来源」。" +
                        "结果页可按来源筛选、点开先进详情选集。搜过之后，这里会按历史给出建议。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (recent.isNotEmpty()) {
                item(
                    key = "search-history",
                    contentType = "search-history-panel",
                ) {
                    Column(Modifier.fillMaxWidth().shadow(3.dp, NightSailPanelShape).clip(NightSailPanelShape)
                        .background(searchPanelColor(wallpaperThrough = true)).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("搜索历史",
                                Modifier.weight(1f).semantics { heading() },
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold)

                            Text(
                                "${recent.size} 条",
                                Modifier.padding(end = 8.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            TextButton(onClick = {
                                dismissInput()
                                clearConfirm = true
                            }, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
                                Text("清空")
                            }
                        }

                        // 历史编号行：最近的在上、编号索引，整行提交搜索，
                        // 删除键独立落右端拇指区（与提交同级触控，不嵌套）。
                        recent.forEachIndexed { historyIndex, word ->
                            key(word) {
                                SearchHistoryChip(
                                    word = word,
                                    index = historyIndex,
                                    isSelected = currentKeyword.isNotEmpty() &&
                                        currentKeyword == word.trim(),
                                    enabled = historyEnabled,
                                    onSearch = { submit(word) },
                                    onRemove = { vm.history.remove(word) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (clearConfirm && recent.isNotEmpty()) AlertDialog(
        onDismissRequest = { clearConfirm = false },
        title = {
            Text("清空搜索历史？", Modifier.semantics { heading() })
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("将删除此设备保存的全部搜索关键词。")
                Text(
                    "当前共 ${recent.size} 条记录",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    vm.history.clear()
                    clearConfirm = false
                },
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) { Text("清空") }
        },
        dismissButton = {
            TextButton(
                onClick = { clearConfirm = false },
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            ) { Text("取消") }
        },
    )
}

/**
 * 保留历史词胶囊的视觉分组。
 * 关键词与删除按钮是同级触控目标，避免嵌套点击导致删除时误提交搜索。
 */
@Composable
private fun SearchHistoryChip(
    word: String,
    index: Int = -1,
    isSelected: Boolean,
    enabled: Boolean,
    onSearch: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = NightSailCardShape

    val container = if (isSelected) {
        colors.secondaryContainer
    } else {
        colors.surfaceVariant.copy(alpha = 0.52f)
    }

    val outline = if (isSelected) {
        colors.primary.copy(alpha = 0.58f)
    } else {
        colors.outline.copy(alpha = 0.22f)
    }

    val labelColor = when {
        !enabled -> colors.onSurface.copy(alpha = 0.38f)
        isSelected -> colors.onSecondaryContainer
        else -> colors.onSurface
    }

    Row(
        modifier = Modifier.fillMaxWidth()
            .heightIn(min = 54.dp)
            .clip(shape)
            .background(container)
            .border(1.dp, outline, shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.weight(1f, fill = false)
                .widthIn(min = 48.dp)
                .heightIn(min = 48.dp)
                .semantics { selected = isSelected }
                .clickable(
                    enabled = enabled,
                    role = Role.Button,
                    onClickLabel = "搜索历史关键词",
                    onClick = onSearch,
                )
                .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (index >= 0) Text(
                    nightIndexText(index),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold,
                    color = colors.primary.copy(alpha = .5f),
                    maxLines = 1,
                )
                Text(
                word,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (isSelected) {
                    androidx.compose.ui.text.font.FontWeight.SemiBold
                } else {
                    androidx.compose.ui.text.font.FontWeight.Medium
                },
                color = labelColor,
                )
            }
        }

        // 删除独立于搜索目录就绪状态，离线时仍可管理本地历史。
        IconButton(
            onClick = onRemove,
            modifier = Modifier.size(48.dp),
        ) {
            Icon(
                dev.yingzhou.app.ui.appGlyph("close"),
                contentDescription = "删除搜索记录 $word",
                modifier = Modifier.size(18.dp),
                tint = if (isSelected) {
                    colors.onSecondaryContainer
                } else {
                    colors.onSurfaceVariant
                },
            )
        }
    }
}
