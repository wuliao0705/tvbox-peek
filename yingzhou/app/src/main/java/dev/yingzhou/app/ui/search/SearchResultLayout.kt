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
