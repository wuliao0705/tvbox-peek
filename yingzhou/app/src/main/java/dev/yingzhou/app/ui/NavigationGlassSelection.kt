package dev.yingzhou.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** Shared glass lens: local tint, bright rim, inner edge and a spring-driven travelling sheen.
 * Drawn inside the selected cell; it never captures another screen or retains a bitmap. */
@Composable
internal fun NavigationGlassSelection(modifier: Modifier, tint: Color, dark: Boolean, motion: Float) {
    val lens = RoundedCornerShape(YzRadius.control)
    val travel = motion.coerceIn(-1f, 1f)
    Box(modifier.graphicsLayer {
        scaleX = 1f + abs(travel) * .055f
        translationY = -abs(travel) * 1.5.dp.toPx()
    }.clip(lens).background(Brush.verticalGradient(listOf(
        Color.White.copy(alpha = if (dark) .17f else .58f),
        tint.copy(alpha = if (dark) .13f else .09f),
        tint.copy(alpha = if (dark) .20f else .14f),
    ))).drawWithCache {
        val radius = CornerRadius(YzRadius.control.toPx())
        val shine = Brush.radialGradient(listOf(Color.White.copy(alpha = if (dark) .18f else .64f), Color.Transparent),
            center = Offset(size.width * (.28f + travel * .2f), -size.height * .12f),
            radius = size.width.coerceAtLeast(1f) * .85f)
        val rim = Brush.verticalGradient(listOf(Color.White.copy(alpha = if (dark) .40f else .88f),
            tint.copy(alpha = .04f), tint.copy(alpha = .28f)))
        onDrawWithContent {
            drawContent()
            drawRoundRect(shine, cornerRadius = radius)
            drawRoundRect(rim, topLeft = Offset(.5.dp.toPx(), .5.dp.toPx()),
                size = androidx.compose.ui.geometry.Size((size.width - 1.dp.toPx()).coerceAtLeast(0f),
                    (size.height - 1.dp.toPx()).coerceAtLeast(0f)),
                cornerRadius = radius, style = Stroke(.9.dp.toPx()))
        }
    }) {
        Box(Modifier.fillMaxSize().padding(2.dp).drawWithCache {
            onDrawBehind {
                drawRoundRect(tint.copy(alpha=.10f), cornerRadius=CornerRadius(YzRadius.small.toPx()),
                    style=Stroke(.5.dp.toPx()))
            }
        })
    }
}
