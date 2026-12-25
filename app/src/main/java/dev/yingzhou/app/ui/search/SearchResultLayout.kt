package dev.yingzhou.app.ui.search

import androidx.compose.runtime.Composable
import dev.yingzhou.app.ui.medialist.MediaListLayout
import dev.yingzhou.app.ui.medialist.rememberMediaListLayout

/** Stable names keep the saved preference independent of display labels and enum order. */
internal enum class SearchResultLayout(val preference: String, val label: String, val columns: Int) {
    CARDS("cards_2", "双列卡片", 2), LIST("list", "列表", 1), THREE("cards_3", "三列卡片", 3);

    companion object {
        fun fromPreference(value: String?): SearchResultLayout = when (MediaListLayout.fromPreference(value)) {
            MediaListLayout.ONE -> LIST
            MediaListLayout.TWO -> CARDS
            MediaListLayout.THREE -> THREE
        }
    }
}

private const val LAYOUT_KEY = "result_layout"

/** Shared by standalone search and inline player search; legacy preference is migrated. */
@Composable
internal fun rememberSearchResultLayout(): Pair<SearchResultLayout, (SearchResultLayout) -> Unit> {
    val (layout, setLayout) = rememberMediaListLayout(
        preferenceFile = "search_ui", key = LAYOUT_KEY, default = MediaListLayout.TWO,
        legacyPreferenceFile = "yingzhou_ui", legacyKey = "search_result_layout",
    )
    return SearchResultLayout.fromPreference(layout.preference) to { value ->
        setLayout(when (value) {
            SearchResultLayout.LIST -> MediaListLayout.ONE
            SearchResultLayout.THREE -> MediaListLayout.THREE
            SearchResultLayout.CARDS -> MediaListLayout.TWO
        })
    }
}

/** 定稿预览紧凑规格（搜索页）：搜索框/工具行/分段高度，单测守住不回大。 */
internal object SearchCompactSpec {
    const val SEARCH_BOX_DP = 48
    const val TOOL_CHIP_DP = 36
    const val SEGMENT_DP = 36
    const val HISTORY_CHIP_DP = 40
    const val BEST_STRIP_DP = 40
    const val LIST_POSTER_DP = 54
}

/** 无海报占位标题：完整标题优先，过长截 12 字，不再只剩首两字像空白卡。 */
internal fun posterPlaceholderTitle(title: String): String {
    val clean = title.trim()
    return if (clean.length <= 12) clean else clean.take(12)
}
