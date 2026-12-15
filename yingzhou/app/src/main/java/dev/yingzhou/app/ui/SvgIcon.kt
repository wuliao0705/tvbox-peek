package dev.yingzhou.app.ui

// 作者：无聊
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/** One vector family, no ImageLoader/OkHttp pool per glyph. Name compatibility for existing pages. */
internal fun appGlyph(name: String): ImageVector =
    YingzhouGlyphs.get(name) ?: requireNotNull(YingzhouGlyphs.get("settings"))

@Composable
fun SvgIcon(name: String, description: String?, modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current) {
    Icon(appGlyph(name), contentDescription = description, modifier = modifier.size(22.dp), tint = tint)
}
