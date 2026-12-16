package dev.yingzhou.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * 全 App 设计令牌：间距走 4 的倍数，页边距 16，圆角三档。
 * 页面只用这里的数值，避免各写一套造成土味参差。
 */
object YzSpace {
    val page = 16.dp
    val sectionGap = 24.dp
    val cardGap = 12.dp
    val itemGap = 8.dp
    val tight = 4.dp
}

object YzRadius {
    val card = 14.dp
    val poster = 10.dp
    val chip = 999.dp
    val sheet = 20.dp
}

/** 区块标题：标题左、弱化副题/动作右，层级靠字重与留白，不靠色块。 */
@Composable
fun YzSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    actionLabel: String = "",
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = YzSpace.page),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(YzSpace.itemGap),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (subtitle.isNotBlank()) {
            Text(
                subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (actionLabel.isNotBlank() && onAction != null) {
            Text(
                actionLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clip(RoundedCornerShape(YzRadius.chip))
                    .clickable(onClick = onAction)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
    }
}

/** 克制标签：静默底色小字，选中才上强调色，不用描边大胶囊堆叠。 */
@Composable
fun YzChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val c = MaterialTheme.colorScheme
    Box(
        modifier
            .clip(RoundedCornerShape(YzRadius.chip))
            .background(if (selected) c.primaryContainer else c.surfaceVariant.copy(alpha = .55f))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) c.onPrimaryContainer else c.onSurfaceVariant,
            maxLines = 1,
        )
    }
}
