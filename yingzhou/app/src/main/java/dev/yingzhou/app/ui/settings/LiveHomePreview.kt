package dev.yingzhou.app.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.themes.LibraryTheme
import dev.yingzhou.app.ui.GlassBottomBar
import dev.yingzhou.app.ui.LocalBottomBarClearance
import dev.yingzhou.app.ui.NavLift
import dev.yingzhou.app.ui.navigationHeight
import dev.yingzhou.app.ui.appearance.PageAppearanceSurface
import dev.yingzhou.app.ui.home.*

/** Real home data, no source changes or paging. Scroll and carousel state are preview-local. */
@Composable
internal fun LiveHomePreview(entry: LibraryTheme?, homeVm: HomeViewModel, dark: Boolean?, layout: HomeLayoutSpec?,
    focus: String? = null, compact: Boolean = false) {
    HomePresentation(entry, dark, allowPersonal = layout != null) {
        Box(Modifier.fillMaxSize()) {
            HomeBackground(entry)
            PageAppearanceSurface(Modifier.fillMaxSize()) {
                CompositionLocalProvider(LocalBottomBarClearance provides
                    (if (compact) 0.dp else (navigationHeight(LocalDensity.current.fontScale) + NavLift).dp)) {
                    HomeScreen(onOpenDetail = {}, onOpenSettings = {}, vm = homeVm,
                        previewLayout = layout ?: entry?.manifest?.home ?: HomeLayoutSpec(), previewFocus = focus)
                }
                if (!compact) GlassBottomBar(0, {}, Modifier.align(Alignment.BottomCenter),
                    dev.yingzhou.app.ui.LocalThemeNavigation.current, rootFive = true)
            }
        }
    }
}
