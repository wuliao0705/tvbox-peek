package dev.yingzhou.app.ui.selection

import dev.yingzhou.app.ui.YzBottomSheet

import dev.yingzhou.app.ui.medialist.MediaQuery
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.data.PlayGroup
import dev.yingzhou.app.ui.InlineEmptyState
import dev.yingzhou.app.ui.LocalThemeDark
import dev.yingzhou.app.ui.YzAlpha
import dev.yingzhou.app.ui.YzElevation
import dev.yingzhou.app.ui.YzIndexBadge
import dev.yingzhou.app.ui.YzShape
import dev.yingzhou.app.ui.YzSpace
import dev.yingzhou.app.ui.YzWakeMark
import dev.yingzhou.app.ui.yzEdgeBrush
import dev.yingzhou.app.ui.yzPressScale
import dev.yingzhou.app.ui.yzQuietBrush
import dev.yingzhou.app.ui.yzSelectedBrush
import dev.yingzhou.app.ui.yzSelectedEdgeBrush

/** The main bar stays compact even for hundreds of long-named lines or volumes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectionSourceRow(groups: List<PlayGroup>, selected: Int, onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier, unit: String = "集", heading: String = "当前线路 / 卷册") {
    var open by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val colors = MaterialTheme.colorScheme
    val active = groups.getOrNull(selected)
    // 当前线路条：船头玻璃面 + 按压回弹 + 右侧展开座，整条是键一眼可辨
    // （旧版透明 Surface 与背景同色，看不出能点）。
    val rowSource = remember { MutableInteractionSource() }
    Row(modifier.heightIn(min = 48.dp)
        .alpha(if (groups.isNotEmpty()) 1f else .55f)
        .then(if (groups.isNotEmpty()) Modifier.yzPressScale(rowSource, .985f) else Modifier)
        .shadow(dev.yingzhou.app.ui.YzElevation.card, YzShape.prowControl, clip = false,
            ambientColor = colors.primary.copy(alpha = .14f),
            spotColor = colors.primary.copy(alpha = .10f))
        .clip(YzShape.prowControl)
        .background(yzQuietBrush(colors.surfaceContainerHigh, colors.surfaceContainer))
        .border(1.dp, yzEdgeBrush(LocalThemeDark.current, colors.primary,
            colors.outlineVariant), YzShape.prowControl)
        .then(if (groups.isNotEmpty()) Modifier.clickable(
            interactionSource = rowSource,
            indication = androidx.compose.material3.ripple(), role = Role.Button,
            onClick = { query = ""; open = true }) else Modifier)
        .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        YzWakeMark(height = 20.dp)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text("$heading · ${active?.episodes?.size ?: 0} $unit", style = MaterialTheme.typography.labelSmall,
                color = colors.primary, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(active?.name?.ifBlank { "线路 / 卷册 ${selected + 1}" } ?: "暂无目录",
                style = MaterialTheme.typography.bodyMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.size(32.dp).clip(YzShape.prowBadge)
            .background(colors.primaryContainer.copy(alpha = .75f)),
            contentAlignment = Alignment.Center) {
            Icon(dev.yingzhou.app.ui.appGlyph("unfold"), "选择线路或卷册",
                Modifier.size(18.dp), tint = colors.primary)
        }
    }
    if (open) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        YzBottomSheet(onDismissRequest = { open = false }, sheetState = sheet,
            containerColor = colors.surface) {
            BoxWithConstraints(Modifier.fillMaxWidth().fillMaxHeight(.88f).imePadding().padding(horizontal = YzSpace.page)) {
                val toolsLimit = maxHeight * .55f
                val matches = remember(groups, query) {
                    val term = query.trim()
                    groups.indices.filter { term.isEmpty() || groups[it].name.contains(term, true) || term.toIntOrNull() == it + 1 }
                }
                Column(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxWidth().heightIn(max = toolsLimit).verticalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    YzWakeMark(height = 22.dp)
                    Column(Modifier.weight(1f)) {
                        Text("线路与卷册", style = MaterialTheme.typography.titleLarge,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, maxLines = 1)
                        Text("共 ${groups.size} 条 · 当前第 ${selected + 1} 条",
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    SelectionIcon(dev.yingzhou.app.ui.appGlyph("close"), "关闭线路与卷册", { open = false })
                }
                Spacer(Modifier.height(10.dp))
                MediaQuery(query, { query = it.take(120) }, "搜索完整名称或线路序号")
                if (matches.isEmpty()) InlineEmptyState(
                    "没有匹配的线路或卷册", "清空筛选或换个关键词试试。",
                    icon = dev.yingzhou.app.ui.appGlyph("search"),
                    modifier = Modifier.padding(vertical = 12.dp),
                    actionLabel = "清空筛选", onAction = { query = "" })
                }
                LazyColumn(Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(top = 12.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(YzSpace.chipGap)) {
                    items(matches, key = { it }) { index ->
                        val group = groups[index]
                        val chosen = index == selected
                        val itemSource = remember(index) { MutableInteractionSource() }
                        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp)
                            .yzPressScale(itemSource, .985f)
                            .then(if (chosen) Modifier.shadow(YzElevation.selected,
                                YzShape.prowControl, clip = false,
                                ambientColor = colors.primary.copy(alpha = YzAlpha.glow),
                                spotColor = colors.primary.copy(alpha = YzAlpha.glow)) else Modifier)
                            .clip(YzShape.prowControl)
                            .background(if (chosen) Brush.linearGradient(listOf(
                                    colors.primaryContainer.copy(alpha = .92f),
                                    colors.primaryContainer.copy(alpha = .55f)))
                                else yzQuietBrush(colors.surfaceContainerHigh, colors.surfaceContainer))
                            .border(1.dp, if (chosen) yzSelectedEdgeBrush(colors.primary)
                                else yzEdgeBrush(LocalThemeDark.current, colors.primary,
                                    colors.outlineVariant), YzShape.prowControl)
                            .clickable(interactionSource = itemSource,
                                indication = androidx.compose.material3.ripple(),
                                role = Role.Button,
                                onClick = { onSelect(index); open = false })
                            .semantics { this.selected = chosen }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            YzIndexBadge(index + 1)
                            Column(Modifier.weight(1f)) {
                                Text(group.name.ifBlank { "线路 / 卷册 ${index + 1}" },
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (chosen) androidx.compose.ui.text.font.FontWeight.Bold
                                    else androidx.compose.ui.text.font.FontWeight.Medium,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text("${group.episodes.size} $unit" + if (chosen) " · 当前" else "",
                                    Modifier.padding(top = 2.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (chosen) colors.primary else colors.onSurfaceVariant)
                            }
                            if (chosen) Box(Modifier.size(34.dp).clip(YzShape.prowBadge)
                                .background(yzSelectedBrush(colors.primary)),
                                contentAlignment = Alignment.Center) {
                                Icon(dev.yingzhou.app.ui.appGlyph("check"), "当前选择",
                                    Modifier.size(18.dp), tint = colors.onPrimary)
                            }
                        }
                    }
                }
                }
            }
        }
    }
}
