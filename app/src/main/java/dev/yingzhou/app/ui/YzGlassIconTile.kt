package dev.yingzhou.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 全 App 彩色液态玻璃图标块：入口图标不再全是同一主色浅底，
 * 按入口 key 确定性取一对相邻色相（同入口永远同色、不同入口
 * 彼此区分），叠液态玻璃三层——彩色透光底、左上高光、亮色
 * 内描边 + 同色微光晕。设置入口、书架、阅读详情等主要处共用，
 * 页面只传 glyph + seed，不再各绘一套图标座。
 *
 * 颜色只由 seed 哈希决定（纯规则 [YzGlassIconPalette] 可单测），
 * 不随机、不随重组变色；深浅主题只调明度/透明度，色相不变。
 */
object YzGlassIconPalette {
    /** 色相对（起始色相, 结束色相偏移）：相邻色相渐变，液态感不撞色。 */
    data class HuePair(val startHue: Float, val endHue: Float)

    // 精选色相带：避开纯红警告感与灰色，覆盖蓝/青/绿/橙/粉/紫。
    private val HUES = floatArrayOf(
        212f, // 蓝
        188f, // 青
        158f, // 翠绿
        96f,  // 黄绿
        38f,  // 橙
        16f,  // 珊瑚
        338f, // 粉红
        288f, // 紫
        258f, // 蓝紫
        232f, // 靛蓝
    )

    /** seed（入口 key/glyph 名）→ 确定性色相对；空 seed 落主蓝色。 */
    fun huePair(seed: String): HuePair {
        val normalized = seed.trim().lowercase()
        if (normalized.isEmpty()) return HuePair(HUES[0], HUES[0] + 28f)
        // FNV-1a：短字符串分布均匀且跨进程稳定（String.hashCode 亦可，
        // 但显式算法防未来口径漂移导致全 App 图标集体变色）。
        var hash = 0x811c9dc5.toInt()
        for (ch in normalized) {
            hash = hash xor ch.code
            hash *= 0x01000193
        }
        val start = HUES[(hash and Int.MAX_VALUE) % HUES.size]
        return HuePair(start, start + 28f)
    }
}

@Composable
fun YzGlassIconTile(
    glyph: String?,
    seed: String,
    modifier: Modifier = Modifier,
    size: Dp = 42.dp,
    active: Boolean = false,
    contentDescription: String? = null,
) {
    val dark = LocalThemeDark.current
    val pair = remember(seed) { YzGlassIconPalette.huePair(seed) }
    val shape = RoundedCornerShape(
        topStart = size * 0.42f, topEnd = size * 0.16f,
        bottomEnd = size * 0.42f, bottomStart = size * 0.16f,
    )
    val saturation = if (dark) 0.72f else 0.78f
    val lightness = if (dark) 0.52f else 0.55f
    val start = Color.hsl(pair.startHue % 360f, saturation, lightness)
    val end = Color.hsl(pair.endHue % 360f, saturation, lightness - 0.08f)
    Box(
        modifier
            .size(size)
            .then(
                if (active) Modifier.shadow(
                    10.dp, shape, clip = false,
                    ambientColor = start.copy(alpha = .45f),
                    spotColor = start.copy(alpha = .45f),
                ) else Modifier,
            )
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        start.copy(alpha = if (active) .98f else .88f),
                        end.copy(alpha = if (active) .95f else .82f),
                    ),
                ),
            )
            .border(
                1.dp,
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = if (dark) .55f else .75f),
                        Color.White.copy(alpha = .12f),
                        start.copy(alpha = .35f),
                    ),
                ),
                shape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        // 左上液态高光：椭圆白光晕压在底色上、图标之下。
        Box(
            Modifier
                .fillMaxSize()
                .offset(x = (-size * 0.22f), y = (-size * 0.30f))
                .clip(RoundedCornerShape(percent = 50))
                .background(
                    Brush.radialGradient(
                        listOf(Color.White.copy(alpha = .38f), Color.Transparent),
                    ),
                ),
        )
        if (glyph != null) {
            SvgIcon(
                glyph, contentDescription,
                Modifier.size(size * 0.5f),
                tint = Color.White,
            )
        }
    }
}
