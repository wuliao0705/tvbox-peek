package dev.yingzhou.app.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.yingzhou.app.data.Vod

@Composable
fun VodCard(vod: Vod, onClick: () -> Unit, modifier: Modifier = Modifier) {
    HomeThemeVodCard(vod, onClick, modifier)
}
