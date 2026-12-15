package dev.yingzhou.app.ui.reader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import dev.yingzhou.app.ui.player.SourceSearchResult

/** Retains the metadata page while a chapter owns the player destination. */
class ReadingWorkspaceViewModel : ViewModel() {
    var detail by mutableStateOf<SourceSearchResult?>(null)
    var sourceName by mutableStateOf("")
    var resumeRequested by mutableStateOf(false)
}
