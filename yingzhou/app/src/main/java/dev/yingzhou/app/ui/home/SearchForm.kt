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
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.medialist.*
import dev.yingzhou.app.ui.player.*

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
    BackHandler(picker) { picker = false }
    if (inlinePicker && picker) {
        Column(modifier.fillMaxWidth().background(searchPageColor(wallpaperThrough = false))) {
            Text("指定搜索来源", Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                style = MaterialTheme.typography.titleSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            SearchSourcePicker(sources, form.selected, form.quick,
                onChange = { onChange(form.copy(selected = it)) }, onDone = { picker = false },
                modifier = Modifier.weight(1f).padding(horizontal = 16.dp))
        }
        return
    }
    Column(modifier.fillMaxWidth().background(searchPageColor(wallpaperThrough))
        .then(if (inlinePicker) Modifier.verticalScroll(rememberScrollState()) else Modifier)) {
        SearchQuery(form.keyword, { onChange(form.copy(keyword = it.take(200))) }, "输入关键词",
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp), onSubmit = onSubmit, submitEnabled = enabled,
            wallpaperThrough = wallpaperThrough)
        // Inputs and scope controls are siblings: their local tints never overlap.
        Column(Modifier.fillMaxWidth().background(searchPanelColor(wallpaperThrough))) {
            Box(Modifier.padding(horizontal = 16.dp)) {
                MediaTabs(PlayerSearchScope.entries.map {
                    when (it) {
                        PlayerSearchScope.CURRENT -> "当前源"
                        PlayerSearchScope.SELECTED -> "指定来源"
                        PlayerSearchScope.INTERFACE -> "当前接口"
                        PlayerSearchScope.ALL -> "全部来源"
                    }
                }, form.scope.ordinal) { index ->
                    val value = PlayerSearchScope.entries[index]
                    onChange(form.copy(scope = value))
                    if (value == PlayerSearchScope.SELECTED) picker = true
                }
            }
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).heightIn(min = 48.dp).toggleable(form.quick, role = Role.Checkbox,
                    onValueChange = { onChange(form.copy(quick = it)) }), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(form.quick, null, Modifier.padding(horizontal = 12.dp))
                    Text("仅支持快速搜索的来源", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (form.scope == PlayerSearchScope.SELECTED) {
                    TextButton(onClick = { picker = true }) { Text("已选 ${form.selected.size} 个") }
                }
                MediaAction(dev.yingzhou.app.ui.appGlyph("refresh"), "刷新来源", enabled, onClick = onRefresh)
            }
        }
    }
    if (picker) AlertDialog(onDismissRequest = { picker = false }, title = { Text("指定搜索来源") }, text = {
        SearchSourcePicker(sources, form.selected, form.quick,
            onChange = { onChange(form.copy(selected = it)) }, onDone = { picker = false },
            modifier = Modifier.fillMaxWidth().height(420.dp))
    }, confirmButton = {})
}
