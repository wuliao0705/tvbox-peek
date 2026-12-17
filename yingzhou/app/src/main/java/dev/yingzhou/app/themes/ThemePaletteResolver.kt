package dev.yingzhou.app.themes

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

// 作者：无聊
// 蒸馏思路：种子色生成完整色板（material-color-utilities Apache-2.0、
// jordond/MaterialKolor 许可证未核，只学「单种子→多角色+对比度审计」思路）。
// 本实现为自写 HSL 色调近似（非 HCT），纯 Long ARGB、无 Compose 依赖可单测；
// 解决旧 ThemeColors secondary/tertiary 直接复用 primary 的层级塌陷。

object ThemePaletteResolver {
    /** seedArgb 生成 12 角色（与 ThemeManifest.roles 对齐）；overrides 显式覆盖优先。 */
    fun fromSeed(seedArgb: Long, dark: Boolean,
        overrides: Map<String, Long> = emptyMap()): Map<String, Long> {
        val (h, s, _) = hsl(seedArgb)
        val sat = s.coerceIn(0.25, 0.85)
        fun tone(hue: Double, saturation: Double, lightness: Double) =
            argb(hue, saturation.coerceIn(0.0, 1.0), lightness)
        val base = if (!dark) mapOf(
            "primary" to tone(h, sat, 0.42), "onPrimary" to tone(h, sat * 0.3, 0.98),
            "primaryContainer" to tone(h, sat * 0.75, 0.88),
            "onPrimaryContainer" to tone(h, sat, 0.18),
            "background" to tone(h, sat * 0.18, 0.98), "onBackground" to tone(h, sat * 0.25, 0.12),
            "surface" to tone(h, sat * 0.15, 0.97), "onSurface" to tone(h, sat * 0.25, 0.12),
            "surfaceVariant" to tone(h, sat * 0.3, 0.90),
            "onSurfaceVariant" to tone(h, sat * 0.3, 0.32),
            "outline" to tone(h, sat * 0.3, 0.52), "outlineVariant" to tone(h, sat * 0.25, 0.80),
        ) else mapOf(
            "primary" to tone(h, sat * 0.85, 0.78), "onPrimary" to tone(h, sat, 0.20),
            "primaryContainer" to tone(h, sat * 0.7, 0.32),
            "onPrimaryContainer" to tone(h, sat * 0.6, 0.90),
            "background" to tone(h, sat * 0.2, 0.07), "onBackground" to tone(h, sat * 0.2, 0.90),
            "surface" to tone(h, sat * 0.18, 0.09), "onSurface" to tone(h, sat * 0.2, 0.90),
            "surfaceVariant" to tone(h, sat * 0.3, 0.22),
            "onSurfaceVariant" to tone(h, sat * 0.25, 0.78),
            "outline" to tone(h, sat * 0.3, 0.58), "outlineVariant" to tone(h, sat * 0.25, 0.30),
        )
        return base + overrides.filterKeys { it in ThemeManifest.roles }
    }

    /** secondary/tertiary 派生色（色相偏移+降饱和），供 ThemeColors 不再复用 primary。 */
    fun derived(seedArgb: Long, dark: Boolean): Map<String, Long> {
        val (h, s, _) = hsl(seedArgb)
        val sat = s.coerceIn(0.25, 0.85)
        fun tone(hue: Double, saturation: Double, lightness: Double) =
            argb(hue, saturation.coerceIn(0.0, 1.0), lightness)
        return if (!dark) mapOf(
            "secondary" to tone(h + 32, sat * 0.55, 0.45),
            "onSecondary" to tone(h + 32, sat * 0.2, 0.98),
            "secondaryContainer" to tone(h + 32, sat * 0.5, 0.90),
            "onSecondaryContainer" to tone(h + 32, sat * 0.55, 0.20),
            "tertiary" to tone(h + 64, sat * 0.6, 0.45),
            "onTertiary" to tone(h + 64, sat * 0.2, 0.98),
            "tertiaryContainer" to tone(h + 64, sat * 0.55, 0.90),
            "onTertiaryContainer" to tone(h + 64, sat * 0.6, 0.20),
        ) else mapOf(
            "secondary" to tone(h + 32, sat * 0.5, 0.78),
            "onSecondary" to tone(h + 32, sat * 0.55, 0.20),
            "secondaryContainer" to tone(h + 32, sat * 0.45, 0.32),
            "onSecondaryContainer" to tone(h + 32, sat * 0.4, 0.90),
            "tertiary" to tone(h + 64, sat * 0.55, 0.78),
            "onTertiary" to tone(h + 64, sat * 0.6, 0.20),
            "tertiaryContainer" to tone(h + 64, sat * 0.5, 0.32),
            "onTertiaryContainer" to tone(h + 64, sat * 0.45, 0.90),
        )
    }

    /** WCAG 对比度（1..21）。 */
    fun contrast(aArgb: Long, bArgb: Long): Double {
        fun lum(argb: Long): Double {
            fun chan(v: Long): Double {
                val c = v / 255.0
                return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
            }
            return 0.2126 * chan(argb shr 16 and 0xff) +
                0.7152 * chan(argb shr 8 and 0xff) + 0.0722 * chan(argb and 0xff)
        }
        val (hi, lo) = max(lum(aArgb), lum(bArgb)) to min(lum(aArgb), lum(bArgb))
        return (hi + 0.05) / (lo + 0.05)
    }

    /** 正文色对审计：返回未达 minRatio 的 (前景,背景,实际比)。 */
    fun audit(palette: Map<String, Long>, minRatio: Double = 4.5): List<Triple<String, String, Double>> {
        val pairs = listOf("onPrimary" to "primary", "onPrimaryContainer" to "primaryContainer",
            "onBackground" to "background", "onSurface" to "surface",
            "onSurfaceVariant" to "surfaceVariant")
        return pairs.mapNotNull { (fg, bg) ->
            val f = palette[fg] ?: return@mapNotNull null
            val b = palette[bg] ?: return@mapNotNull null
            val ratio = contrast(f, b)
            if (ratio < minRatio) Triple(fg, bg, ratio) else null
        }
    }

    private fun hsl(argb: Long): Triple<Double, Double, Double> {
        val r = (argb shr 16 and 0xff) / 255.0
        val g = (argb shr 8 and 0xff) / 255.0
        val b = (argb and 0xff) / 255.0
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b)); val d = mx - mn
        val l = (mx + mn) / 2
        if (d == 0.0) return Triple(0.0, 0.0, l)
        val s = if (l > 0.5) d / (2 - mx - mn) else d / (mx + mn)
        val h = when (mx) {
            r -> 60 * (((g - b) / d) % 6)
            g -> 60 * ((b - r) / d + 2)
            else -> 60 * ((r - g) / d + 4)
        }
        return Triple((h + 360) % 360, s, l)
    }

    private fun argb(hue: Double, saturation: Double, lightness: Double): Long {
        val h = ((hue % 360) + 360) % 360
        val c = (1 - kotlin.math.abs(2 * lightness - 1)) * saturation
        val x = c * (1 - kotlin.math.abs(h / 60 % 2 - 1))
        val m = lightness - c / 2
        val (r, g, b) = when {
            h < 60 -> Triple(c, x, 0.0); h < 120 -> Triple(x, c, 0.0)
            h < 180 -> Triple(0.0, c, x); h < 240 -> Triple(0.0, x, c)
            h < 300 -> Triple(x, 0.0, c); else -> Triple(c, 0.0, x)
        }
        fun byte(v: Double) = ((v + m) * 255).toInt().coerceIn(0, 255).toLong()
        return 0xff000000L or (byte(r) shl 16) or (byte(g) shl 8) or byte(b)
    }
}
