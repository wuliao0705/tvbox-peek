package dev.yingzhou.app.ui.home

import dev.yingzhou.app.ui.player.PlayerSearchScope

/** Draft inputs belong to the search owner, so popping the result page cannot discard them. */
data class PlayerSearchFormState(
    val keyword: String = "",
    val scope: PlayerSearchScope = PlayerSearchScope.CURRENT,
    val selected: Set<String> = emptySet(),
    val quick: Boolean = false,
)
