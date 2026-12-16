package dev.yingzhou.app.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import kotlin.math.ceil

internal const val NavLift = 12

/** A single shared height and bottom inset for root, reader and drama rails. */
internal fun navigationHeight(fontScale: Float): Int =
    62 + ceil((fontScale.coerceAtLeast(1.25f) - 1.25f) * 22f).toInt()

@Composable
internal fun bottomBarClearance(): Dp =
    (navigationHeight(LocalDensity.current.fontScale) + NavLift).dp +
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

/** Extra scrollable tail space, never a separate painted bottom slot. */
val LocalBottomBarClearance = staticCompositionLocalOf { 0.dp }
