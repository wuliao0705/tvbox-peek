package dev.yingzhou.app.ui.appearance

import kotlin.math.pow

/** Small RGB helpers shared by theme resolution and local contrast regression. */
internal fun blendInk(a: Long, b: Long, amount: Float): Long {
    val f = amount.coerceIn(0f, 1f).toDouble()
    fun channel(shift: Int): Long {
        val x = ((a ushr shift) and 255).toDouble()
        val y = ((b ushr shift) and 255).toDouble()
        return (x + (y - x) * f + .5).toLong().coerceIn(0, 255)
    }
    return 0xff000000L or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
}

internal fun inkContrast(a: Long, b: Long): Double {
    fun luminance(value: Long): Double {
        fun channel(shift: Int): Double {
            val s = ((value ushr shift) and 255) / 255.0
            return if (s <= .04045) s / 12.92 else ((s + .055) / 1.055).pow(2.4)
        }
        return .2126 * channel(16) + .7152 * channel(8) + .0722 * channel(0)
    }
    val x = luminance(a); val y = luminance(b)
    return (maxOf(x, y) + .05) / (minOf(x, y) + .05)
}

/** Worst pixel under a text panel, including the root wash. Wallpaper opacity and
 * black scrim can only improve this bound on a white (night) / black (day) image.
 * Leave a little headroom for alpha quantization in the compositor. */
internal fun panelLimit(dark: Boolean, background: Long, surface: Long, variant: Long): Long {
    val photo = if (dark) 0xffffffffL else 0xff000000L
    val page = blendInk(photo, background, pageAppearanceAlpha(true, false))
    return listOf(surface, background, variant).map {
        blendInk(page, it, .78f)
    }.minBy { inkContrast(it, if (dark) 0xffffffffL else 0xff000000L) }
}

/** Reduce the local tint when the wallpaper itself is already subdued. Use the
 * worst possible pixel after opacity, scrim and root wash, not an image average. */
internal fun panelAlpha(dark: Boolean, opacity: Float, scrim: Float): Float {
    val maxAlpha = .80f
    // At most this fraction of an extreme pixel survives over the neutral base.
    val exposure = if (dark) opacity * (1f - scrim) else opacity + (1f - opacity) * scrim
    return (1f - (1f - maxAlpha) / exposure.coerceAtLeast(.01f)).coerceIn(.64f, maxAlpha)
}

/** Raise low-contrast theme text, preserving the requested ink whenever it already passes. */
internal fun legibleInk(ink: Long, surface: Long, minimum: Double = 7.0): Long {
    if (inkContrast(ink, surface) >= minimum) return ink
    val end = if (inkContrast(0xff000000, surface) > inkContrast(0xffffffff, surface)) 0xff000000 else 0xffffffff
    for (step in 1..20) {
        val next = blendInk(ink, end, step / 20f)
        if (inkContrast(next, surface) >= minimum) return next
    }
    return end
}
