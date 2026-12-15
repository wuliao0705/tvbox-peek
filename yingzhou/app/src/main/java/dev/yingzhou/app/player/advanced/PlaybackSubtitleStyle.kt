package dev.yingzhou.app.player.advanced

import android.graphics.Color
import android.util.TypedValue
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView

@OptIn(UnstableApi::class)
object PlaybackSubtitleStyle {
    /** Apply to the unmirrored SubtitleView; only mirror the video Surface/TextureView.
     * Explicit user style overrides embedded ASS/WebVTT font sizes and colors.
     * Bottom padding is the fallback position for cues without an explicit line.
     */
    fun apply(view: SubtitleView, options: PlaybackAdvancedOptions) {
        val safe = options.normalized()
        view.setApplyEmbeddedStyles(false)
        view.setApplyEmbeddedFontSizes(false)
        view.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, safe.subtitleSizeSp)
        view.setBottomPaddingFraction(safe.subtitleBottomPadding)
        view.setStyle(CaptionStyleCompat(safe.subtitleColor, safe.subtitleBackground, Color.TRANSPARENT,
            CaptionStyleCompat.EDGE_TYPE_OUTLINE, Color.BLACK, null))
    }
}
