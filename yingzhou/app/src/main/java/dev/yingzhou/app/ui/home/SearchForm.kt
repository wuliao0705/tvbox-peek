package dev.yingzhou.app.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import dev.yingzhou.app.ui.search.SearchSourcePicker
import dev.yingzhou.app.ui.search.searchPageColor
import dev.yingzhou.app.ui.search.searchPanelColor
import dev.yingzhou.app.ui.search.SearchQuery
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.medialist.*
import dev.yingzhou.app.ui.player.*

/** 只在用户主动操作时收起输入法，保留正常编辑及输入法组词过程。 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun rememberDismissSearchInput(): () -> Unit {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    return remember(focus, keyboard) {
        {
            focus.clearFocus(force = true)
            keyboard?.hide()
            Unit
        }
    }
}

/** Search inputs; playback can keep source selection in the same bounded pane. */
@Composable
internal fun PlayerSearchForm(
    sources: List<SearchSource>,
    form: PlayerSearchFormState,
    onChange: (PlayerSearchFormState) -> Unit,
    onSubmit: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    inlinePicker: Boolean = false,
    wallpaperThrough: Boolean = false,
) {
    var picker by rememberSaveable { mutableStateOf(false) }
    val dismissInput = rememberDismissSearchInput()

    val needsSelection = form.scope == PlayerSearchScope.SELECTED && form.selected.isEmpty()
    val hasKeyword = form.keyword.isNotBlank()
    val canSubmit = enabled && hasKeyword && !needsSelection
    val selectedCount = form.selected.size

    val openPicker: () -> Unit = {
        dismissInput()
        picker = true
    }

    // 范围页签选中带 ✓（内页统一选中态），不只靠下划线/字色。
    val scopeTitles = PlayerSearchScope.entries.map {
        dev.yingzhou.app.ui.medialist.InnerPageRules.selectedLabel(
            when (it) {
                PlayerSearchScope.CURRENT -> "当前源"
                PlayerSearchScope.SELECTED -> "指定来源"
                PlayerSearchScope.INTERFACE -> "当前接口"
                PlayerSearchScope.ALL -> "全部来源"
            },
            it == form.scope,
        )
    }

    val keywordHint = when {
        form.keyword.isNotEmpty() && !hasKeyword -> "关键词不能只包含空格"
        form.keyword.length >= SEARCH_KEYWORD_LIMIT -> "已达到 $SEARCH_KEYWORD_LIMIT 字符上限"
        form.keyword.length >= SEARCH_KEYWORD_LIMIT - 20 ->
            "${form.keyword.length} / $SEARCH_KEYWORD_LIMIT"
        else -> null
    }

    BackHandler(picker) { picker = false }
    if (inlinePicker && picker) {
        Column(modifier.fillMaxWidth().background(searchPageColor(wallpaperThrough = false))
            .navigationBarsPadding()
            .imePadding()) {
            // 内嵌来源选择与弹层同一页头层级：标题+已选计数同一行，不上下重复。
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("指定搜索来源", Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                Text(
                    "已选 $selectedCount 个",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SearchSourcePicker(sources, form.selected, form.quick,
                onChange = { onChange(form.copy(selected = it)) }, onDone = { picker = false },
                modifier = Modifier.weight(1f).padding(horizontal = dev.yingzhou.app.ui.YzSpace.page))
        }
        return
    }

    Column(modifier.fillMaxWidth().background(searchPageColor(wallpaperThrough))
        .then(
            if (inlinePicker) {
                Modifier.navigationBarsPadding()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
            } else Modifier
        )) {
        SearchQuery(form.keyword, { value ->
            val keyword = boundedSearchKeyword(value)
            if (keyword != form.keyword) onChange(form.copy(keyword = keyword))
        }, "片名 / 演员 / 导演",
            // 大搜索框：高度认搜索规格 searchZoneDp，提交键在框内右端拇指区。
            Modifier.padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 8.dp)
                .heightIn(min = dev.yingzhou.app.ui.upgrade20261224.SkeletonWiring
                    .searchZoneDp().dp),
            onSubmit = {
                if (canSubmit) {
                    dismissInput()
                    onSubmit()
                }
            },
            submitEnabled = canSubmit,
            wallpaperThrough = wallpaperThrough)

        keywordHint?.let { hint ->
            Text(
                hint,
                Modifier.fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = if (!hasKeyword) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }

        // Inputs and scope controls are siblings: their local tints never overlap.
        Column(Modifier.fillMaxWidth().background(searchPanelColor(wallpaperThrough))) {
            Box(Modifier.padding(horizontal = dev.yingzhou.app.ui.YzSpace.page)) {
                MediaTabs(scopeTitles, form.scope.ordinal) { index ->
                    val value = PlayerSearchScope.entries[index]
                    if (value != form.scope) onChange(form.copy(scope = value))
                    if (value == PlayerSearchScope.SELECTED) openPicker()
                }
            }

            // 计数只算真正可搜索的来源，与引擎实际队列一致，不拿目录总数充数。
            val (searchableCount, quickCount) = remember(sources) {
                dev.yingzhou.app.ui.search.searchSourceCounts(sources)
            }
            Text(when (form.scope) {
                    PlayerSearchScope.CURRENT -> "只搜当前站源，出结果最快"
                    PlayerSearchScope.SELECTED ->
                        if (selectedCount > 0) "只搜你勾选的 $selectedCount 个来源"
                        else "只搜你勾选的来源"
                    PlayerSearchScope.INTERFACE -> "搜当前接口的全部站点"
                    PlayerSearchScope.ALL ->
                        "搜全部 $searchableCount 个可搜索来源，最全也最慢"
                } + if (form.quick) " · 仅快速源（$quickCount 个）" else "",
                Modifier.padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)

            if (needsSelection) {
                Text(
                    "请先勾选至少一个来源",
                    Modifier.fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            // 按键重排（拇指热区）：刷新来源低频靠左，快速开关居中，
            // 「已选 N 个」上下文动作靠右端。
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                MediaAction(dev.yingzhou.app.ui.appGlyph("refresh"), "刷新来源", enabled, onClick = {
                    dismissInput()
                    onRefresh()
                })
                Row(
                    Modifier.weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(NightSailCardShape)
                        .background(
                            if (form.quick) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                            } else {
                                Color.Transparent
                            }
                        )
                        // 目录未就绪时与搜索按钮同禁，避免改了选项却提交不了还看不出状态。
                        .toggleable(form.quick, enabled = enabled, role = Role.Checkbox,
                            onValueChange = { onChange(form.copy(quick = it)) }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(form.quick, null, Modifier.padding(horizontal = 12.dp),
                        enabled = enabled)
                    Text("仅支持快速搜索的来源",
                        modifier = Modifier.padding(end = 8.dp, top = 6.dp, bottom = 6.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = when {
                            !enabled -> MaterialTheme.colorScheme.onSurface
                                .copy(alpha = dev.yingzhou.app.ui.YzAlpha.disabled)
                            form.quick -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        })
                }
                if (form.scope == PlayerSearchScope.SELECTED) {
                    TextButton(
                        onClick = openPicker,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            .semantics {
                                contentDescription = "指定搜索来源，已选 $selectedCount 个，点击修改"
                            },
                    ) {
                        Text(
                            "已选 ${form.selected.size} 个",
                            color = if (needsSelection) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                        )
                    }
                }
            }
        }
    }

    if (picker) AlertDialog(
        onDismissRequest = { picker = false },
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("指定搜索来源", Modifier.semantics { heading() })
                Text(
                    "已选 $selectedCount 个",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            SearchSourcePicker(sources, form.selected, form.quick,
                onChange = { onChange(form.copy(selected = it)) }, onDone = { picker = false },
                modifier = Modifier.fillMaxWidth()
                    .imePadding()
                    .heightIn(max = 420.dp))
        },
        confirmButton = {},
    )
}
