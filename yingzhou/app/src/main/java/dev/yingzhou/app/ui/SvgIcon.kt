package dev.yingzhou.app.ui

// 作者：无聊
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 全 App 唯一图标入口：一套 Phosphor 线性字形 + 自绘补齐，同 256 网格同笔画。
 * 语义别名在这里收口，页面只写功能名；未知名字回退 info（不再冒充齿轮误导用户）。
 */
private val GLYPH_ALIASES = mapOf(
    "broadcast" to "live", "radio" to "live", "tv" to "live",
    "telegram" to "send", "tg" to "send",
    "plugin" to "plug", "plugins" to "plug",
    "trend" to "chart", "stats" to "chart", "ranking" to "chart",
    "security" to "shield", "voice" to "mic", "note" to "music-note",
    "discover" to "compass", "save" to "download", "star" to "favorite",
    "star-filled" to "favorite-filled", "back" to "arrow",
)

internal fun appGlyph(name: String): ImageVector =
    YingzhouGlyphs.get(GLYPH_ALIASES[name] ?: name)
        ?: requireNotNull(YingzhouGlyphs.get("info"))

/**
 * 标准尺寸 22dp（YzIcon.standard）；行内小图标传 size=18.dp。
 * 图标适配（2026-12-25 哥哥定）：等比方形尺寸不拉伸不变形；
 * 调用方 modifier 里已写 size 时以其为准（size 先行、modifier
 * 后叠覆盖），不再双重尺寸互相挤压。颜色由调用方 tint 随
 * 主题/日夜传，选中态与文字同色由各按键统一口径。
 */
@Composable
fun SvgIcon(
    name: String,
    description: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    size: Dp = 22.dp,
) {
    Icon(appGlyph(name), contentDescription = description,
        modifier = Modifier.size(size).then(modifier), tint = tint)
}
