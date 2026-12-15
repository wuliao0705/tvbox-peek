package dev.yingzhou.app.ui.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.ui.appearance.LocalWallpaperActive
import dev.yingzhou.app.ui.selection.SelectionPanel

/** Shares the same source-address based directory as video and the aggregate entry screen. */
@Composable
internal fun ReaderSectionDrawer(item: PlaybackItem, images: Boolean, focusSearch: Boolean,
    dismiss: () -> Unit, select: (Int, Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val wallpaper = LocalWallpaperActive.current
    val largeFont = LocalDensity.current.fontScale >= 1.3f
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = (maxWidth * if (largeFont) .94f else .88f)
            .coerceAtLeast(minOf(280.dp, maxWidth)).coerceAtMost(560.dp)
        val drawerContent: @Composable () -> Unit = {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .32f)).clickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = null,
                    onClickLabel = "关闭目录", onClick = dismiss))
                Surface(Modifier.align(Alignment.CenterStart).fillMaxHeight().width(width),
                    shape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
                    color = colors.surface.copy(alpha = if (wallpaper) .95f else 1f),
                    shadowElevation = 16.dp) {
                    SelectionPanel(item.groups, item.groupIndex, item.episodeIndex, select,
                        modifier = Modifier.fillMaxSize().imePadding(),
                title = ReaderContentLabels.directoryTitle(images, manga = images && ReaderContentLabels.isManga(item.vod, item.groups)),
                unit = ReaderContentLabels.unit(images, manga = images && ReaderContentLabels.isManga(item.vod, item.groups)),
                        preferList = true, onClose = dismiss, focusSearch = focusSearch,
                        stateKey = "reader:${item.sourceId}:${item.vodId}")
                }
            }
        }
        val drawerState = remember { MutableTransitionState(false).apply { targetState = true } }
        AnimatedVisibility(visibleState = drawerState, enter = fadeIn(tween(150)) + slideInHorizontally(
            animationSpec = tween(220), initialOffsetX = { -it }),
            exit = fadeOut(tween(130)) + slideOutHorizontally(
                animationSpec = tween(180), targetOffsetX = { -it })) { drawerContent() }
    }
}
