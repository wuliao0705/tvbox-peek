package io.legado.app.ui.book.read.config

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import androidx.core.graphics.ColorUtils as AndroidColorUtils
import io.legado.app.lib.theme.UiCorner
import io.legado.app.lib.theme.accentColor
import io.legado.app.lib.theme.bottomBackground
import io.legado.app.lib.theme.primaryColor
import io.legado.app.lib.theme.primaryTextColor
import io.legado.app.lib.theme.secondaryTextColor
import io.legado.app.lib.theme.themeUiPalette
import io.legado.app.utils.ColorUtils
import io.legado.app.utils.dpToPx

/**
 * 正文外壳（顶/底栏与阅读弹层）配色：只跟随 App 主题，不跟随正文背景/字色。
 *
 * 栏底取投影后的 themeCardColor（有自定义时）或 bottomBackground，半透明玻璃感；
 * 文字优先 ui_font_color（primaryTextColor），与栏底对比度不足时按栏底明暗
 * 推导黑/白，避免白字浅底、黑字深底；选中/进度走 accentColor。
 */
object ReaderSheetStyle {

    /**
     * 栏底不透明（17）：玻璃感靠内层面板分层+发丝描边，不靠透正文。
     * 旧 0.92 在深底亮字正文上透出可读重影，用户明确投诉，故顶/底栏
     * 与阅读弹层一律实底；readMenuAlpha 不再降低栏底不透明度。
     */
    private const val SURFACE_ALPHA = 1f

    /** 文字与栏底的最小对比度，低于此值改用按明暗推导的黑/白。 */
    private const val MIN_TEXT_CONTRAST = 3.0

    /** accent（图标/进度/选中）与栏底的最小对比度，低于此值向文字色靠拢。 */
    private const val MIN_ACCENT_CONTRAST = 2.5

    data class Palette(
        val surface: Int,
        val panel: Int,
        val panelStrong: Int,
        val stroke: Int,
        val textColor: Int,
        val secondaryTextColor: Int,
        val primaryColor: Int,
        val accentColor: Int,
        val onAccentColor: Int
    )

    fun resolve(context: Context, baseColor: Int = context.bottomBackground): Palette {
        val uiPalette = context.themeUiPalette()
        // 栏底：自定义卡片色优先，否则 bottomBackground；不再混 primary 灰蓝、
        // 也不再绑正文 curBg，投影什么色外壳就是什么色。
        val surfaceBase = ColorUtils.stripAlpha(
            if (uiPalette.hasCustomCardColor) uiPalette.cardColor else baseColor
        )
        val isLight = ColorUtils.isColorLight(surfaceBase)

        val preferredText = context.primaryTextColor
        val textColor = readableTextColor(preferredText, surfaceBase)
        val secondaryTextColor = if (textColor == preferredText) {
            context.secondaryTextColor
        } else {
            ColorUtils.withAlpha(textColor, 0.72f)
        }

        val rawAccent = ColorUtils.stripAlpha(context.accentColor)
        val accentColor = if (contrast(rawAccent, surfaceBase) >= MIN_ACCENT_CONTRAST) {
            rawAccent
        } else {
            ColorUtils.blendColors(rawAccent, textColor, 0.4f)
        }
        val onAccentColor = readableTextColor(
            if (ColorUtils.isColorLight(accentColor)) Color.BLACK else Color.WHITE,
            accentColor
        )

        // 内层面板：自定义 muted 色优先；与栏底太接近时向文字色推一档，
        // 保证滑杆槽/chip 在实底上仍分得开（投影 muted=variant 通常已够）。
        val rawPanel = ColorUtils.stripAlpha(
            if (uiPalette.hasCustomMutedColor) {
                uiPalette.mutedColor
            } else {
                ColorUtils.blendColors(surfaceBase, accentColor, if (isLight) 0.05f else 0.08f)
            }
        )
        val panel = if (contrast(rawPanel, surfaceBase) >= 1.12) {
            rawPanel
        } else {
            ColorUtils.blendColors(surfaceBase, textColor, if (isLight) 0.07f else 0.10f)
        }
        val panelStrong = ColorUtils.blendColors(
            panel,
            accentColor,
            if (isLight) 0.14f else 0.20f
        )
        // 发丝描边：与主界面玻璃卡同口径，夜间略强一档。
        val stroke = ColorUtils.withAlpha(textColor, if (isLight) 0.10f else 0.14f)

        val surfaceAlpha = SURFACE_ALPHA

        return Palette(
            surface = ColorUtils.withAlpha(surfaceBase, surfaceAlpha),
            panel = panel,
            panelStrong = panelStrong,
            stroke = stroke,
            textColor = textColor,
            secondaryTextColor = secondaryTextColor,
            primaryColor = context.primaryColor,
            accentColor = accentColor,
            onAccentColor = onAccentColor
        )
    }

    /** 首选文字色与底色对比足够则保留，否则在黑/白中取对比更高者。 */
    private fun readableTextColor(preferred: Int, surface: Int): Int {
        if (contrast(preferred, surface) >= MIN_TEXT_CONTRAST) return preferred
        return if (contrast(Color.BLACK, surface) >= contrast(Color.WHITE, surface)) {
            Color.BLACK
        } else {
            Color.WHITE
        }
    }

    private fun contrast(foreground: Int, surface: Int): Double {
        val opaqueSurface = AndroidColorUtils.setAlphaComponent(surface, 255)
        val opaqueForeground = if (Color.alpha(foreground) == 255) {
            foreground
        } else {
            AndroidColorUtils.compositeColors(foreground, opaqueSurface)
        }
        return AndroidColorUtils.calculateContrast(opaqueForeground, opaqueSurface)
    }

    fun topSheetDrawable(palette: Palette, radiusDp: Float = 10f): GradientDrawable {
        val radius = UiCorner.scaledDp(radiusDp)
        return GradientDrawable().apply {
            cornerRadii = floatArrayOf(
                radius, radius,
                radius, radius,
                0f, 0f,
                0f, 0f
            )
            setColor(palette.surface)
            setStroke(1.dpToPx(), palette.stroke)
        }
    }

    fun blockDrawable(fillColor: Int, strokeColor: Int, radiusDp: Float = 10f): GradientDrawable {
        return GradientDrawable().apply {
            cornerRadius = UiCorner.scaledDp(radiusDp)
            setColor(fillColor)
            setStroke(1.dpToPx(), strokeColor)
        }
    }
}
