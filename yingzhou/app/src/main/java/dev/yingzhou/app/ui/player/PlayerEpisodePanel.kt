package dev.yingzhou.app.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.yingzhou.app.data.PlayGroup
import dev.yingzhou.app.ui.selection.SelectionCell
import dev.yingzhou.app.ui.selection.SelectionPanel
import dev.yingzhou.app.ui.selection.SelectionSourceRow

/** Lower-area inline picker. The host keeps the video visible and owns fullscreen bounds. */
@Composable
fun PlayerEpisodePanel(
    groups: List<PlayGroup>, selectedGroup: Int, selectedEpisode: Int,
    onSelect: (Int, Int) -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier,
) {
    SelectionPanel(groups, selectedGroup, selectedEpisode, onSelect, modifier,
        title = "选集", unit = "集", onClose = onClose)
}

/** Kept for the overview's existing call sites; long source names no longer form a long chip rail. */
@Composable
internal fun PlayerSourceRow(groups: List<PlayGroup>, selected: Int, onSelect: (Int) -> Unit) {
    SelectionSourceRow(groups, selected, onSelect)
}

@Composable
internal fun EpisodeCell(name: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true) {
    SelectionCell(name, selected, onClick, modifier, compactNumber = true, enabled = enabled)
}
