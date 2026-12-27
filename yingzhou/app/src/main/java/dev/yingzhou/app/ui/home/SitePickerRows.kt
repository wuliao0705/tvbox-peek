package dev.yingzhou.app.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

internal data class SiteLabel(val title:String, val family:String, val note:String,
    val tags:List<String> = emptyList())
internal fun SitePickerSite.siteLabel():SiteLabel {
    val parts = name.split('·', limit=3).map { it.trim() }
    val tech = when(type) { "PYTHON", "REMOTE_PYTHON" -> "PY"; "CMS_JSON" -> "CMS"; "CATVOD" -> "JAR"; else -> type }
    val note = if (badge.isNotBlank()) "$tech · $badge" else tech
    return if (parts.size == 3 && parts.all { it.isNotBlank() } && parts[1] in listOf("正经", "涩涩"))
        SiteLabel(dev.yingzhou.app.data.FriendlySourceName.of(parts[2]), parts[0],
            "${parts[0]} · ${parts[1]}  /  $note",
            listOf(parts[0], parts[1], tech, badge).filter { it.isNotBlank() }.distinct())
    else SiteLabel(dev.yingzhou.app.data.FriendlySourceName.of(name), tech, note,
        listOf(tech, badge).filter { it.isNotBlank() }.distinct())
}

/** 站源/接口卡片统一形状：船头玻璃卡，与接口管理页同语言（优化11）。 */
internal val SiteCardShape = dev.yingzhou.app.ui.YzShape.prowCard

@Composable
internal fun siteCardFill(chosen: Boolean): Color {
    val colors = MaterialTheme.colorScheme
    // 选中只微 tint 不整面平涂主色；未选中静默玻璃面（优化11 克制主色）。
    return if (chosen) colors.primaryContainer.copy(alpha = .42f)
    else colors.surfaceContainer.copy(alpha = .55f)
}

@Composable
internal fun siteCardBorder(chosen: Boolean, dragging: Boolean = false): BorderStroke {
    val colors = MaterialTheme.colorScheme
    return when {
        dragging -> BorderStroke(2.dp, colors.primary)
        chosen -> BorderStroke(1.5.dp, colors.primary.copy(alpha = .65f))
        else -> BorderStroke(1.dp, colors.outlineVariant.copy(alpha = .55f))
    }
}

/** 首字头像块：按站源名确定性彩色液态玻璃渐变（全 App 图标同口径，
 *  哥哥 2026-12-26），白字+左上高光+高光描边，选中同色光晕。 */
@Composable
internal fun SiteAvatar(title: String, size: androidx.compose.ui.unit.Dp, active: Boolean = false) {
    val seed = title.trim().ifBlank { "源" }
    val pair = dev.yingzhou.app.ui.YzGlassIconPalette.huePair(seed)
    val start = Color.hsl(pair.startHue % 360f, .72f, .52f)
    val end = Color.hsl(pair.endHue % 360f, .72f, .42f)
    val initial = String(Character.toChars(seed.codePointAt(0)))
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(size * 0.30f)
    Box(Modifier.size(size)
        .then(if (active) Modifier.border(1.5.dp,
            androidx.compose.ui.graphics.Brush.linearGradient(
                listOf(Color.White.copy(alpha = .9f), start.copy(alpha = .6f))), shape)
            else Modifier)
        .clip(shape)
        .background(androidx.compose.ui.graphics.Brush.linearGradient(
            listOf(Color.hsl((pair.startHue - 14f + 360f) % 360f, .72f, .64f), start, end)))
        .border(1.dp, androidx.compose.ui.graphics.Brush.linearGradient(
            listOf(Color.White.copy(alpha = .55f), Color.White.copy(alpha = .10f),
                start.copy(alpha = .35f))), shape)
        .clearAndSetSemantics { },
        contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize().background(
            androidx.compose.ui.graphics.Brush.radialGradient(
                listOf(Color.White.copy(alpha = .30f), Color.Transparent))))
        Text(initial, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1,
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, lineHeight = 18.sp))
    }
}

/** 元信息小胶囊：分类 / 正经·涩涩 / PY·CMS·JAR / badge，不再斜杠拼接。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SiteMetaChips(tags: List<String>, chosen: Boolean) {
    if (tags.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp), maxLines = 2) {
        tags.forEach { tag ->
            Surface(shape = dev.yingzhou.app.ui.YzShape.prowBadge,
                color = if (chosen) colors.primaryContainer.copy(alpha = .85f)
                else colors.surfaceContainerHigh.copy(alpha = .55f),
                border = BorderStroke(1.dp,
                    if (chosen) colors.primary.copy(alpha = .45f)
                    else colors.outlineVariant.copy(alpha = .5f))) {
                Text(tag, Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 13.sp),
                    color = if (chosen) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** 选中实心对勾徽标；未选中不占位。 */
@Composable
internal fun ChosenBadge() {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.size(22.dp).clip(CircleShape).background(colors.primary),
        contentAlignment = Alignment.Center) {
        Icon(dev.yingzhou.app.ui.appGlyph("check"), null,
            Modifier.size(13.dp), tint = colors.onPrimary)
    }
}

@Composable
internal fun SitePickerCard(site: SitePickerSite, chosen: Boolean, grid: Boolean, enabled: Boolean,
    onSelect: () -> Unit, modifier: Modifier = Modifier) {
    val label = site.siteLabel()
    val colors = MaterialTheme.colorScheme
    Surface(modifier.fillMaxWidth().heightIn(min = if (grid) 104.dp else 68.dp)
        .alpha(if (enabled) 1f else .55f)
        .semantics { contentDescription = site.name }
        .selectable(selected = chosen, enabled = enabled, role = Role.RadioButton, onClick = onSelect),
        shape = SiteCardShape,
        color = siteCardFill(chosen),
        border = siteCardBorder(chosen)) {
        if (grid) {
            Column(Modifier.fillMaxSize().padding(12.dp),
                verticalArrangement = Arrangement.SpaceBetween) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    SiteAvatar(label.title, 36.dp, chosen)
                    Spacer(Modifier.weight(1f))
                    if (chosen) ChosenBadge()
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(label.title, style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    SiteMetaChips(label.tags, chosen)
                }
            }
        } else {
            Row(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                SiteAvatar(label.title, 40.dp, chosen)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(label.title, style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    SiteMetaChips(label.tags, chosen)
                }
                if (chosen) ChosenBadge()
            }
        }
    }
}

@Composable
internal fun SitePickerSortRow(site: SitePickerSite, chosen: Boolean, index: Int, count: Int,
    canSort: Boolean, enabled: Boolean, drag: SitePickerDragState, listState: LazyListState, listTop: Float,
    onStart: (Float) -> Unit, onEnd: () -> Unit, onMove: (Int) -> Unit, onDelete: () -> Unit) {
    val dragging = drag.id == site.id
    var handleTop by remember(site.id) { mutableFloatStateOf(0f) }
    val latestStart by rememberUpdatedState(onStart)
    val latestEnd by rememberUpdatedState(onEnd)
    val latestListTop by rememberUpdatedState(listTop)
    Card(Modifier.fillMaxWidth().zIndex(if (dragging) 1f else 0f).graphicsLayer {
        translationY = if (dragging) drag.translation(listState.layoutInfo) else 0f
        alpha = 1f
    }, shape = SiteCardShape, border = siteCardBorder(chosen, dragging),
        elevation = CardDefaults.cardElevation(defaultElevation = if (dragging) 6.dp else 0.dp),
        colors = CardDefaults.cardColors(containerColor = siteCardFill(chosen))) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).onGloballyPositioned { handleTop = it.positionInRoot().y }
                .semantics { contentDescription = "长按拖动 ${site.name}" }
                .pointerInput(site.id, canSort) {
                    if (canSort) detectDragGesturesAfterLongPress(
                        onDragStart = { point ->
                            latestStart(handleTop - latestListTop + point.y - listState.layoutInfo.beforeContentPadding)
                        }, onDragEnd = { latestEnd() }, onDragCancel = { drag.cancel() },
                        onDrag = { change, amount ->
                            change.consume()
                            drag.pointerY += amount.y
                            drag.hitTest(listState.layoutInfo)
                        })
                }, contentAlignment = Alignment.Center) {
                Icon(dev.yingzhou.app.ui.appGlyph("drag"), "拖动排序", Modifier.size(18.dp), tint = if (canSort) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val label = site.siteLabel()
            val color = MaterialTheme.colorScheme.onSurface
            Text("${index + 1}".padStart(2, '0'), Modifier.widthIn(min=27.dp),color=color.copy(.7f),style=MaterialTheme.typography.labelMedium)
            SiteAvatar(label.title, 36.dp, chosen)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f).padding(vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(label.title,style=MaterialTheme.typography.titleSmall,color=color,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                SiteMetaChips(label.tags, chosen)
            }
            if (chosen) ChosenBadge()
            Box {
                var more by remember(site.id) { mutableStateOf(false) }
                IconButton({ more = true }, enabled = enabled) { Icon(dev.yingzhou.app.ui.appGlyph("more"),"调整 ${site.name}") }
                DropdownMenu(more, { more=false }) {
                    listOf("移到最前" to -index, "向上移" to -1, "向下移" to 1, "移到最后" to (count-1-index)).forEach { (label, delta) ->
                        DropdownMenuItem(text={Text(label)}, enabled=canSort && delta != 0 && index+delta in 0 until count,
                            modifier = Modifier.heightIn(min = 48.dp),
                            onClick={more=false;onMove(delta)})
                    }
                    Spacer(Modifier.height(2.dp))
                    DropdownMenuItem(text={Text("移除站源",color=MaterialTheme.colorScheme.error)},
                        modifier = Modifier.heightIn(min = 48.dp),
                        onClick={ more=false; onDelete() })
                }
            }
        }
    }
}
