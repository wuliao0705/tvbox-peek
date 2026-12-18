package dev.yingzhou.app.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

internal data class SiteLabel(val title:String, val family:String, val note:String)
internal fun SitePickerSite.siteLabel():SiteLabel {
    val parts = name.split('·', limit=3).map { it.trim() }
    val tech = when(type) { "PYTHON", "REMOTE_PYTHON" -> "PY"; "CMS_JSON" -> "CMS"; "CATVOD" -> "JAR"; else -> type }
    val note = if (badge.isNotBlank()) "$tech · $badge" else tech
    return if (parts.size == 3 && parts.all { it.isNotBlank() } && parts[1] in listOf("正经", "涩涩"))
        SiteLabel(dev.yingzhou.app.data.FriendlySourceName.of(parts[2]), parts[0], "${parts[0]} · ${parts[1]}  /  $note") else SiteLabel(dev.yingzhou.app.data.FriendlySourceName.of(name),tech,note)
}

@Composable
internal fun SitePickerCard(site: SitePickerSite, chosen: Boolean, grid: Boolean, enabled: Boolean,
    onSelect: () -> Unit, modifier: Modifier = Modifier) {
    val label = site.siteLabel()
    val colors = MaterialTheme.colorScheme
    Surface(modifier.fillMaxWidth().heightIn(min = if (grid) 78.dp else 62.dp)
        .semantics { contentDescription = site.name }
        .selectable(selected = chosen, enabled = enabled, role = Role.RadioButton, onClick = onSelect),
        shape = RoundedCornerShape(8.dp),
        color = if (chosen) colors.primary.copy(alpha = .10f) else dev.yingzhou.app.ui.appearance.pageAppearanceColor(true, colors.surface),
        border = null) {
        Column(Modifier.padding(horizontal=10.dp, vertical=9.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text(label.title, style = MaterialTheme.typography.titleSmall, fontWeight=FontWeight.SemiBold,
                color = if (chosen) colors.primary else colors.onSurface, lineHeight=20.sp)
            Row(Modifier.fillMaxWidth().padding(top=5.dp),verticalAlignment=Alignment.CenterVertically) {
                Text(label.note, Modifier.weight(1f),style=MaterialTheme.typography.labelSmall.copy(fontSize=11.sp),
                    color=colors.onSurfaceVariant, maxLines=1,overflow=TextOverflow.Ellipsis)
                Box(Modifier.size(18.dp)) { if (chosen) Icon(dev.yingzhou.app.ui.appGlyph("check-circle"),"当前站源", tint=colors.primary) }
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
        alpha = if (dragging) .85f else 1f
    }, shape = RoundedCornerShape(8.dp), border = null,
        colors = CardDefaults.cardColors(containerColor =
            if (chosen) MaterialTheme.colorScheme.primary.copy(alpha = .10f)
            else dev.yingzhou.app.ui.appearance.pageAppearanceColor(true, MaterialTheme.colorScheme.surface))) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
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
                Icon(dev.yingzhou.app.ui.appGlyph("drag"), "拖动排序", Modifier.size(20.dp), tint = if (canSort) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val label = site.siteLabel()
            val color = if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            Text("${index + 1}".padStart(2, '0'), Modifier.widthIn(min=27.dp),color=color.copy(.7f),style=MaterialTheme.typography.labelMedium)
            Column(Modifier.weight(1f).padding(vertical=9.dp)) {
                Text(label.title,style=MaterialTheme.typography.titleSmall,color=color)
                Text(label.note,style=MaterialTheme.typography.labelSmall, color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (chosen) Icon(dev.yingzhou.app.ui.appGlyph("check"),"当前站源",Modifier.size(18.dp),tint=color)
            Box {
                var more by remember(site.id) { mutableStateOf(false) }
                IconButton({ more = true }, enabled = enabled) { Icon(dev.yingzhou.app.ui.appGlyph("more"),"调整 ${site.name}") }
                DropdownMenu(more, { more=false }) {
                    listOf("移到最前" to -index, "向上移" to -1, "向下移" to 1, "移到最后" to (count-1-index)).forEach { (label, delta) ->
                        DropdownMenuItem(text={Text(label)}, enabled=canSort && delta != 0 && index+delta in 0 until count,
                            onClick={more=false;onMove(delta)})
                    }
                    Spacer(Modifier.height(2.dp))
                    DropdownMenuItem(text={Text("移除站源",color=MaterialTheme.colorScheme.error)},onClick={ more=false; onDelete() })
                }
            }
        }
    }
}
