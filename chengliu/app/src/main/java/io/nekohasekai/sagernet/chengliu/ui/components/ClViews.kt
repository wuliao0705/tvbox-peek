package io.nekohasekai.sagernet.chengliu.ui.components

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import io.nekohasekai.sagernet.chengliu.ui.theme.ClTheme
import kotlin.math.roundToInt

/**
 * 澄流自研组件库（程序化 View，无 XML 布局、无 NekoBox 组件）。
 * 所有颜色/圆角/字号来自 ClTheme.Tokens，切换主题重组即生效。
 */
class ClViews(val context: Context, val t: ClTheme.Tokens) {

    fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).toInt()
    fun dp(v: Float): Int = (v * context.resources.displayMetrics.density).toInt()

    /**
     * 布局留白像素：dp 再乘主题 density 系数（0.85..1.2），让「密度」
     * 设置真正影响组件间距（Ai868 主题审查）。圆角/描边/触控下限仍用 dp()。
     */
    fun spacePx(valueDp: Int): Int =
        (valueDp.coerceAtLeast(0) * t.density *
            context.resources.displayMetrics.density).roundToInt()

    private fun View.padSpace(start: Int, top: Int, end: Int, bottom: Int) {
        setPaddingRelative(spacePx(start), spacePx(top), spacePx(end), spacePx(bottom))
    }

    fun bg(color: Int, radiusDp: Int, strokeColor: Int = 0, strokeDp: Int = 1): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(color)
            if (strokeColor != 0) setStroke(dp(strokeDp), strokeColor)
        }

    fun circleBg(color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    fun text(
        s: CharSequence, sizeSp: Float = 14f, color: Int = t.text,
        bold: Boolean = false, gravity: Int = Gravity.START,
    ): TextView = TextView(context).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp * t.fontScale)
        setTextColor(color)
        if (bold) typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        this.gravity = gravity
        includeFontPadding = false
    }

    fun numText(s: CharSequence, sizeSp: Float, color: Int, bold: Boolean = true): TextView =
        text(s, sizeSp, color, bold).apply {
            fontFeatureSettings = "tnum"
        }

    fun vbox(pad: Int = 0): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        if (pad > 0) padSpace(pad, pad, pad, pad)
    }

    fun hbox(gravity: Int = Gravity.CENTER_VERTICAL): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            this.gravity = gravity
        }

    fun card(pad: Int = 16, radius: Int = t.radiusCard): LinearLayout = vbox(pad).apply {
        background = bg(t.card, radius, t.stroke)
    }

    fun spacer(hDp: Int): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, spacePx(hDp).coerceAtLeast(2),
        )
    }

    fun hSpacer(wDp: Int): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(spacePx(wDp), 1)
    }

    fun scroll(child: View): ScrollView = ScrollView(context).apply {
        isFillViewport = true
        overScrollMode = View.OVER_SCROLL_NEVER
        addView(child, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    fun chip(label: String, selected: Boolean, onClick: () -> Unit): TextView =
        text(label, 13f, if (selected) t.onAccent else t.textSub, selected).apply {
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            padSpace(14, 8, 14, 8)
            background = bg(if (selected) t.accent else t.cardAlt, 999,
                if (selected) 0 else t.stroke)
            isClickable = true
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = spacePx(8) }
        }

    fun primaryButton(label: String, onClick: () -> Unit): TextView =
        text(label, 15f, t.onAccent, true, Gravity.CENTER).apply {
            minimumHeight = dp(48)
            padSpace(18, 13, 18, 13)
            background = bg(t.accent, 999)
            isClickable = true
            setOnClickListener { onClick() }
        }

    fun ghostButton(label: String, color: Int = t.text, onClick: () -> Unit): TextView =
        text(label, 14f, color, false, Gravity.CENTER).apply {
            minimumHeight = dp(48)
            padSpace(16, 11, 16, 11)
            background = bg(t.cardAlt, 999, t.stroke)
            isClickable = true
            setOnClickListener { onClick() }
        }

    /**
     * 自研开关行。不用 SwitchCompat（0.1.0 空文本测量崩溃的根源），
     * 用系统 Switch 并关掉文本，主题色直接上 track/thumb tint。
     */
    fun switchRow(
        title: String, sub: String? = null, checked: Boolean,
        onChange: (Boolean) -> Unit,
    ): LinearLayout {
        val row = hbox()
        row.minimumHeight = dp(48)
        row.padSpace(16, 12, 12, 12)
        val texts = vbox()
        texts.addView(text(title, 15f))
        if (sub != null) {
            texts.addView(spacer(3))
            texts.addView(text(sub, 12f, t.textSub))
        }
        row.addView(texts, LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sw = Switch(context).apply {
            isChecked = checked
            showText = false
            minimumWidth = dp(48)
            minimumHeight = dp(48)
            contentDescription = if (sub.isNullOrEmpty()) title else "$title，$sub"
            textOn = ""
            textOff = ""
            trackTintList = android.content.res.ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(t.accent, t.cardAlt),
            )
            thumbTintList = android.content.res.ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(t.onAccent, t.textSub),
            )
            setOnCheckedChangeListener { _, v -> onChange(v) }
        }
        row.addView(sw)
        row.isClickable = true
        row.setOnClickListener { sw.isChecked = !sw.isChecked }
        return row
    }

    fun navRow(title: String, value: String? = null, danger: Boolean = false,
               onClick: () -> Unit): LinearLayout {
        val row = hbox()
        row.minimumHeight = dp(48)
        row.padSpace(16, 14, 16, 14)
        row.addView(
            text(title, 15f, if (danger) t.danger else t.text),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        if (value != null) row.addView(text(value, 13f, t.textSub))
        row.addView(text("  ›", 16f, t.textFaint))
        row.isClickable = true
        row.setOnClickListener { onClick() }
        return row
    }

    fun sectionTitle(s: String): TextView = text(s, 13f, t.textSub, true).apply {
        padSpace(4, 6, 4, 8)
    }

    fun divider(): View = View(context).apply {
        setBackgroundColor(t.stroke)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(1).coerceAtLeast(1),
        ).apply { marginStart = spacePx(16); marginEnd = spacePx(16) }
    }

    fun badge(label: String, color: Int): TextView =
        text(label, 11f, color, true, Gravity.CENTER).apply {
            padSpace(8, 3, 8, 3)
            background = bg(
                android.graphics.Color.argb(36, android.graphics.Color.red(color),
                    android.graphics.Color.green(color), android.graphics.Color.blue(color)),
                999,
            )
        }

    fun frame(child: View, w: Int, h: Int): FrameLayout = FrameLayout(context).apply {
        layoutParams = LinearLayout.LayoutParams(dp(w), dp(h))
        addView(child, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    companion object {
        fun fmtBytes(bytes: Long): String = when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
            bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(bytes / 1048576.0)
            else -> "%.2f GB".format(bytes / 1073741824.0)
        }

        fun fmtRate(bytesPerSec: Long): String = fmtBytes(bytesPerSec) + "/s"
    }
}
