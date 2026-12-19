package dev.yingzhou.app.ui.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.MutableTransitionState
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
import dev.yingzhou.app.ui.YzMotion
import dev.yingzhou.app.ui.appearance.LocalWallpaperActive
import dev.yingzhou.app.ui.rememberYzReducedMotion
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
        // 抽屉从左缘滑入（空间来源可读）；时长走 YzMotion 令牌，入场
        // medium1、退场 short4 关得比开得快。系统关动画时只淡入不滑行。
        val reducedMotion = rememberYzReducedMotion()
        AnimatedVisibility(visibleState = drawerState,
            enter = if (reducedMotion) fadeIn(YzMotion.inPlace(YzMotion.short2))
                else fadeIn(YzMotion.inPlace()) + slideInHorizontally(
                    animationSpec = YzMotion.enter(YzMotion.medium1),
                    initialOffsetX = { -it }),
            exit = if (reducedMotion) fadeOut(YzMotion.inPlace(YzMotion.short2))
                else fadeOut(YzMotion.inPlace()) + slideOutHorizontally(
                    animationSpec = YzMotion.exit(), targetOffsetX = { -it })) {
            drawerContent()
        }
    }
}
