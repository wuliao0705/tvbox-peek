package dev.yingzhou.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.YzShape
import dev.yingzhou.app.ui.appGlyph

// 作者：无聊
// 优化53 路A 内页统一单选行：播放与详情所有「多选一」内页
// （轨道/顺序/解码缓冲/内核/弹幕历史/播放源）共用同一选中语言——
// 选中 = 暖金主色容器底 + 主色描边 + ✓ 徽标 + 粗体（不大块实心金），一眼可辨，不再靠浅底、
// 描边或单选圆点猜；未选 = 不透明容器底（弹层内不透底防重影）。
// 整行可点（旧解码行只有圆点可点），行高走内页规格 ≥56dp。
// badgeLabel 给「当前」这类需要文字徽标的场景，徽标内仍带 ✓。

@Composable
internal fun PlayerSelectionRow(
    title: String,
    subtitle: String = "",
    selected: Boolean,
    enabled: Boolean = true,
    badgeLabel: String? = null,
    trailingText: String = "",
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth()
            .clip(shape)
            .background(if (selected) c.primaryContainer else c.surfaceContainer.copy(alpha = .55f))
            .border(if (selected) 1.5.dp else 1.dp,
                if (selected) c.primary else c.outlineVariant.copy(alpha = .5f), shape)
            .alpha(if (enabled || selected) 1f else .55f)
            .selectable(selected = selected, enabled = enabled,
                role = Role.RadioButton, onClick = onClick)
            .semantics {
                this.selected = selected
                contentDescription = title +
                    if (selected) "，当前选中" else ""
            }
            .heightIn(min = PlayerFunctionLayoutRules.SELECTION_ROW_MIN_HEIGHT.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) c.onPrimaryContainer else c.onSurface,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = if (selected) c.onPrimaryContainer.copy(alpha = .85f)
                        else c.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (trailingText.isNotBlank()) Text(trailingText,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) c.onPrimaryContainer.copy(alpha = .85f)
                    else c.onSurfaceVariant,
            maxLines = 1, softWrap = false)
        if (selected) {
            if (badgeLabel != null) {
                Row(Modifier.clip(YzShape.prowBadge).background(c.primary)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Icon(appGlyph("check"), null, Modifier.size(14.dp),
                        tint = c.onPrimary)
                    Text(badgeLabel, style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold, color = c.onPrimary,
                        maxLines = 1, softWrap = false)
                }
            } else {
                Box(Modifier.size(24.dp).clip(CircleShape)
                    .background(c.primary),
                    contentAlignment = Alignment.Center) {
                    Icon(appGlyph("check"), null, Modifier.size(16.dp),
                        tint = c.onPrimary)
                }
            }
        }
    }
}
