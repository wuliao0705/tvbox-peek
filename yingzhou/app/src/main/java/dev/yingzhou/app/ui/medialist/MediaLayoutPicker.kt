package dev.yingzhou.app.ui.medialist

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.yingzhou.app.ui.YzSegmented

/**
 * 视图切换（列表/双列/三列）：委托设计系统 YzSegmented（玻璃轨道+选中胶囊），
 * 不再自绘 surfaceVariant 灰轨 + 反色选中块。
 */
@Composable
internal fun MediaLayoutPicker(
    layout: MediaListLayout,
    onLayoutChange: (MediaListLayout) -> Unit,
    modifier: Modifier = Modifier,
) {
    val options = MediaListLayout.entries
    YzSegmented(
        // 选中段实心面 + ✓（内页统一选中态），不只靠颜色。
        labels = options.map { option ->
            InnerPageRules.selectedLabel(
                when (option) {
                    MediaListLayout.ONE -> "列表"
                    MediaListLayout.TWO -> "双列"
                    MediaListLayout.THREE -> "三列"
                },
                option == layout,
            )
        },
        selected = options.indexOf(layout).coerceAtLeast(0),
        onSelect = { index -> onLayoutChange(options[index]) },
        modifier = modifier,
        icons = options.map { if (it == MediaListLayout.ONE) "list" else "grid" },
        fillWidth = false,
    )
}
