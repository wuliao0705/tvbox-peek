package dev.yingzhou.app.ui.medialist

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * 视图切换：图标+文字的分段控件（列表/双列/三列）。
 * 旧版只有裸数字 1/2/3，看不懂是什么；现在一眼知道每档长什么样。
 */
@Composable
internal fun MediaLayoutPicker(
    layout: MediaListLayout,
    onLayoutChange: (MediaListLayout) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.background(
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .45f),
            RoundedCornerShape(12.dp),
        ).padding(3.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MediaListLayout.entries.forEach { option ->
            val selected = layout == option
            val label = when (option) {
                MediaListLayout.ONE -> "列表"
                MediaListLayout.TWO -> "双列"
                MediaListLayout.THREE -> "三列"
            }
            val glyph = if (option == MediaListLayout.ONE) "list" else "grid"
            val ink = if (selected) MaterialTheme.colorScheme.surface
                      else MaterialTheme.colorScheme.onSurfaceVariant
            Row(
                Modifier.heightIn(min = 42.dp)
                    .background(
                        if (selected) MaterialTheme.colorScheme.onSurface
                        else androidx.compose.ui.graphics.Color.Transparent,
                        RoundedCornerShape(9.dp),
                    )
                    .selectable(selected, role = Role.RadioButton,
                        onClick = { onLayoutChange(option) })
                    .semantics { contentDescription = "${label}视图，每行${option.columns}项" }
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(dev.yingzhou.app.ui.appGlyph(glyph), null,
                    Modifier.size(16.dp), tint = ink)
                Text(label, style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = ink, maxLines = 1)
            }
        }
    }
}
