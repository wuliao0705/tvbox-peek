package io.nekohasekai.sagernet.ui

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.card.MaterialCardView
import io.nekohasekai.sagernet.R
import org.json.JSONObject

/**
 * 澄流外观中心核心（设计规格 §10）：主题 token 驱动，禁止硬编码深色/双列。
 *
 * 维度：明暗(深/浅/跟随系统)、强调色、节点布局(双列/单列/紧凑)、
 * 底栏(悬浮胶囊/贴底/隐藏)、状态卡(标准/迷你/大按钮)、字体缩放、
 * 壁纸(无/极光/晚霞/用户图片)+模糊、密度、减少动效、延迟显示(数字/信号格)。
 * 预设：澄夜/澄昼/极客，切换布局真变；用户改任意维度后可保存为我的预设，
 * 预设可导出/导入 JSON。
 *
 * 落地方式：布局 XML 仍引用旧色板 @color/cl_*（澄夜取值），[paint] 在
 * onViewCreated 后按当前 token 把旧色值映射重绘（文字/背景/卡面/描边/开关），
 * 浅色与强调色因此全页生效，不必逐布局改 ?attr。改外观后 Activity recreate。
 */
object ChengliuAppearance {

    // ---- 维度取值 ----
    const val MODE_DARK = "dark"
    const val MODE_LIGHT = "light"
    const val MODE_SYSTEM = "system"

    const val NODE_GRID2 = "grid2"
    const val NODE_SINGLE = "single"
    const val NODE_COMPACT = "compact"

    const val BAR_CAPSULE = "capsule"
    const val BAR_DOCKED = "docked"
    const val BAR_HIDDEN = "hidden"

    const val CARD_STANDARD = "standard"
    const val CARD_MINI = "mini"
    const val CARD_BIG = "big"

    const val WALL_NONE = "none"
    const val WALL_AURORA = "aurora"
    const val WALL_SUNSET = "sunset"
    const val WALL_CUSTOM = "custom"

    const val LATENCY_NUMBER = "number"
    const val LATENCY_SIGNAL = "signal"

    const val PRESET_NIGHT = "chengye"
    const val PRESET_DAY = "chengzhou"
    const val PRESET_GEEK = "geek"
    const val PRESET_CUSTOM = "custom"

    /** 强调色选项（规格 §10.1）：青绿/电光蓝/紫/粉/橙 + 自定义取色存 accent_custom。 */
    val ACCENTS = linkedMapOf(
        "teal" to 0xFF2EE6A8.toInt(),
        "blue" to 0xFF4D7CFE.toInt(),
        "purple" to 0xFF9B6BFF.toInt(),
        "pink" to 0xFFFF5C8A.toInt(),
        "orange" to 0xFFFF9F43.toInt(),
    )

    data class Palette(
        val dark: Boolean,
        val bg: Int,
        val card: Int,
        val card2: Int,
        val border: Int,
        val text: Int,
        val muted: Int,
        val faint: Int,
        val accent: Int,
        val accentBright: Int,
        val accentSoft: Int,
        val onAccent: Int,
        val blue: Int,
        val protocol: Int,
        val warn: Int,
        val bad: Int,
        val latencyGood: Int,
        val latencyMid: Int,
        val latencySlow: Int,
    )

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences("chengliu_appearance", Context.MODE_PRIVATE)

    private fun get(ctx: Context, key: String, def: String): String =
        prefs(ctx).getString(key, def) ?: def

    private fun put(ctx: Context, key: String, value: String) {
        prefs(ctx).edit().putString(key, value).apply()
    }

    // ---- 读取（默认值 = 澄夜预设） ----
    fun preset(ctx: Context) = get(ctx, "preset", PRESET_NIGHT)
    fun mode(ctx: Context) = get(ctx, "mode", MODE_DARK)
    fun accentKey(ctx: Context) = get(ctx, "accent", "teal")
    fun nodeLayout(ctx: Context) = get(ctx, "node_layout", NODE_GRID2)
    fun bottomBar(ctx: Context): String {
        val v = get(ctx, "bottom_bar", BAR_CAPSULE)
        // 0.3.1: 预设底栏不默认隐藏（隐藏只允许用户手动自定义），保证助手页入口常在
        return if (v == BAR_HIDDEN && preset(ctx) != PRESET_CUSTOM) BAR_CAPSULE else v
    }
    fun statusCard(ctx: Context) = get(ctx, "status_card", CARD_STANDARD)
    fun wallpaper(ctx: Context) = get(ctx, "wallpaper", WALL_NONE)
    fun wallpaperUri(ctx: Context) = get(ctx, "wallpaper_uri", "")
    fun latencyStyle(ctx: Context) = get(ctx, "latency_style", LATENCY_NUMBER)
    fun fontScale(ctx: Context) = prefs(ctx).getFloat("font_scale", 1f).coerceIn(0.85f, 1.25f)
    fun blur(ctx: Context) = prefs(ctx).getInt("blur", 40).coerceIn(0, 100)
    fun density(ctx: Context) = prefs(ctx).getFloat("density", 1f).coerceIn(0.7f, 1.3f)
    fun reduceMotion(ctx: Context) = prefs(ctx).getBoolean("reduce_motion", false)
    fun customAccent(ctx: Context) = prefs(ctx).getInt("accent_custom", 0)

    fun accentColor(ctx: Context): Int {
        val custom = customAccent(ctx)
        if (accentKey(ctx) == "custom" && custom != 0) return custom
        return ACCENTS[accentKey(ctx)] ?: ACCENTS.getValue("teal")
    }

    fun isDark(ctx: Context): Boolean = when (mode(ctx)) {
        MODE_LIGHT -> false
        MODE_SYSTEM ->
            (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        else -> true
    }

    fun palette(ctx: Context): Palette {
        val accent = accentColor(ctx)
        val bright = lighten(accent, 0.18f)
        return if (isDark(ctx)) Palette(
            dark = true,
            bg = 0xFF0B0E13.toInt(), card = 0xFF161B24.toInt(), card2 = 0xFF1D2431.toInt(),
            border = 0xFF26303F.toInt(), text = 0xFFE9F2F3.toInt(), muted = 0xFF8A94A6.toInt(),
            faint = 0xFF637982.toInt(), accent = accent, accentBright = bright,
            accentSoft = withAlpha(accent, 0x2E), onAccent = 0xFF06110D.toInt(),
            blue = 0xFF4D7CFE.toInt(), protocol = 0xFFFF5C8A.toInt(),
            warn = 0xFFFFB454.toInt(), bad = 0xFFFF5C5C.toInt(),
            latencyGood = 0xFF2EE6A8.toInt(), latencyMid = 0xFFB7E62E.toInt(),
            latencySlow = 0xFFFFB454.toInt(),
        ) else Palette(
            dark = false,
            bg = 0xFFF4F7FA.toInt(), card = 0xFFFFFFFF.toInt(), card2 = 0xFFEAF0F5.toInt(),
            border = 0xFFD9E2EA.toInt(), text = 0xFF16202A.toInt(), muted = 0xFF5B6B7A.toInt(),
            faint = 0xFF8A99A8.toInt(), accent = accent, accentBright = darken(accent, 0.12f),
            accentSoft = withAlpha(accent, 0x26), onAccent = 0xFFFFFFFF.toInt(),
            blue = 0xFF4D7CFE.toInt(), protocol = 0xFFE0447C.toInt(),
            warn = 0xFFD9820B.toInt(), bad = 0xFFD93B3B.toInt(),
            latencyGood = 0xFF0E9F6E.toInt(), latencyMid = 0xFF7FA60B.toInt(),
            latencySlow = 0xFFD9820B.toInt(),
        )
    }

    // ---- 写入（任意维度改动后预设标记为 custom，除非正在套预设） ----
    private var applyingPreset = false

    private fun markCustom(ctx: Context) {
        if (!applyingPreset) put(ctx, "preset", PRESET_CUSTOM)
    }

    fun setMode(ctx: Context, v: String) { put(ctx, "mode", v); markCustom(ctx) }
    fun setAccent(ctx: Context, v: String) { put(ctx, "accent", v); markCustom(ctx) }
    fun setCustomAccent(ctx: Context, color: Int) {
        prefs(ctx).edit().putInt("accent_custom", color).apply()
        put(ctx, "accent", "custom"); markCustom(ctx)
    }
    fun setNodeLayout(ctx: Context, v: String) { put(ctx, "node_layout", v); markCustom(ctx) }
    fun setBottomBar(ctx: Context, v: String) { put(ctx, "bottom_bar", v); markCustom(ctx) }
    fun setStatusCard(ctx: Context, v: String) { put(ctx, "status_card", v); markCustom(ctx) }
    fun setWallpaper(ctx: Context, v: String) { put(ctx, "wallpaper", v); markCustom(ctx) }
    fun setWallpaperUri(ctx: Context, uri: String) {
        put(ctx, "wallpaper_uri", uri); put(ctx, "wallpaper", WALL_CUSTOM); markCustom(ctx)
    }
    fun setLatencyStyle(ctx: Context, v: String) { put(ctx, "latency_style", v); markCustom(ctx) }
    fun setFontScale(ctx: Context, v: Float) {
        prefs(ctx).edit().putFloat("font_scale", v.coerceIn(0.85f, 1.25f)).apply(); markCustom(ctx)
    }
    fun setBlur(ctx: Context, v: Int) {
        prefs(ctx).edit().putInt("blur", v.coerceIn(0, 100)).apply(); markCustom(ctx)
    }
    fun setDensity(ctx: Context, v: Float) {
        prefs(ctx).edit().putFloat("density", v.coerceIn(0.7f, 1.3f)).apply(); markCustom(ctx)
    }
    fun setReduceMotion(ctx: Context, v: Boolean) {
        prefs(ctx).edit().putBoolean("reduce_motion", v).apply(); markCustom(ctx)
    }

    /** 套预设：全部维度一起变（布局真变，不是只换色）。 */
    fun applyPreset(ctx: Context, name: String) {
        applyingPreset = true
        try {
            when (name) {
                PRESET_DAY -> {
                    setMode(ctx, MODE_LIGHT); setAccent(ctx, "blue")
                    setNodeLayout(ctx, NODE_SINGLE); setBottomBar(ctx, BAR_DOCKED)
                    setStatusCard(ctx, CARD_MINI); setFontScale(ctx, 1f)
                    setWallpaper(ctx, WALL_NONE); setDensity(ctx, 1f)
                }
                PRESET_GEEK -> {
                    setMode(ctx, MODE_DARK); setAccent(ctx, "purple")
                    setNodeLayout(ctx, NODE_COMPACT); setBottomBar(ctx, BAR_CAPSULE)
                    setStatusCard(ctx, CARD_BIG); setFontScale(ctx, 1.12f)
                    setWallpaper(ctx, WALL_NONE); setDensity(ctx, 0.8f)
                }
                else -> { // 澄夜
                    setMode(ctx, MODE_DARK); setAccent(ctx, "teal")
                    setNodeLayout(ctx, NODE_GRID2); setBottomBar(ctx, BAR_CAPSULE)
                    setStatusCard(ctx, CARD_STANDARD); setFontScale(ctx, 1f)
                    setWallpaper(ctx, WALL_NONE); setDensity(ctx, 1f)
                }
            }
        } finally {
            applyingPreset = false
        }
        put(ctx, "preset", name)
    }

    /** 保存当前全部维度为「我的预设」（独立槽位，套回时用 applySavedCustom）。 */
    fun saveCustomPreset(ctx: Context) {
        put(ctx, "saved_custom", exportJson(ctx))
    }

    fun hasSavedCustom(ctx: Context) = get(ctx, "saved_custom", "").isNotBlank()

    fun applySavedCustom(ctx: Context): Boolean {
        val json = get(ctx, "saved_custom", "")
        if (json.isBlank()) return false
        return importJson(ctx, json)
    }

    fun exportJson(ctx: Context): String = JSONObject().apply {
        put("app", "chengliu-appearance")
        put("version", 1)
        put("preset", preset(ctx))
        put("mode", mode(ctx))
        put("accent", accentKey(ctx))
        put("accent_custom", customAccent(ctx))
        put("node_layout", nodeLayout(ctx))
        put("bottom_bar", bottomBar(ctx))
        put("status_card", statusCard(ctx))
        put("wallpaper", wallpaper(ctx))
        put("latency_style", latencyStyle(ctx))
        put("font_scale", fontScale(ctx).toDouble())
        put("blur", blur(ctx))
        put("density", density(ctx).toDouble())
        put("reduce_motion", reduceMotion(ctx))
    }.toString(2)

    fun importJson(ctx: Context, json: String): Boolean = try {
        val o = JSONObject(json)
        applyingPreset = true
        try {
            setMode(ctx, o.optString("mode", MODE_DARK))
            setAccent(ctx, o.optString("accent", "teal"))
            val ca = o.optInt("accent_custom", 0)
            if (ca != 0) prefs(ctx).edit().putInt("accent_custom", ca).apply()
            setNodeLayout(ctx, o.optString("node_layout", NODE_GRID2))
            setBottomBar(ctx, o.optString("bottom_bar", BAR_CAPSULE))
            setStatusCard(ctx, o.optString("status_card", CARD_STANDARD))
            setWallpaper(ctx, o.optString("wallpaper", WALL_NONE))
            setLatencyStyle(ctx, o.optString("latency_style", LATENCY_NUMBER))
            setFontScale(ctx, o.optDouble("font_scale", 1.0).toFloat())
            setBlur(ctx, o.optInt("blur", 40))
            setDensity(ctx, o.optDouble("density", 1.0).toFloat())
            setReduceMotion(ctx, o.optBoolean("reduce_motion", false))
        } finally {
            applyingPreset = false
        }
        put(ctx, "preset", PRESET_CUSTOM)
        true
    } catch (e: Exception) {
        false
    }

    // ---- 延迟显示（数字/信号格，规格 §10.1；显较差值口径由调用方传入 ping） ----
    fun latencyText(ctx: Context, ping: Int, status: Int): String {
        if (status == 2 || status == 3) return "超时"
        if (status != 1) return "--"
        return if (latencyStyle(ctx) == LATENCY_SIGNAL) {
            when {
                ping < 100 -> "▂▄▆█"
                ping < 200 -> "▂▄▆"
                ping < 400 -> "▂▄"
                else -> "▂"
            }
        } else {
            "$ping"
        }
    }

    fun latencyColor(ctx: Context, ping: Int, status: Int): Int {
        val p = palette(ctx)
        return when {
            status == 2 || status == 3 -> p.bad
            status != 1 -> p.muted
            ping < 100 -> p.latencyGood
            ping < 200 -> p.latencyMid
            ping < 400 -> p.latencySlow
            else -> p.bad
        }
    }

    // ---- 重绘：旧色板 -> 当前 token ----
    // 旧 @color/cl_* 取值（chengliu_colors.xml），布局与代码里硬引用的就是这些。
    private const val OLD_BG = 0xFF0A1015.toInt()
    private const val OLD_CARD = 0xFF101922.toInt()
    private const val OLD_BORDER = 0xFF1C2A35.toInt()
    private const val OLD_ACCENT = 0xFF35D0BA.toInt()
    private const val OLD_ACCENT_BRIGHT = 0xFF4FE3CB.toInt()
    private const val OLD_TEXT = 0xFFE9F2F3.toInt()
    private const val OLD_MUTED = 0xFF8299A2.toInt()
    private const val OLD_FAINT = 0xFF637982.toInt()
    private const val OLD_WARN = 0xFFF5B84C.toInt()
    private const val OLD_BAD = 0xFFF26D6D.toInt()
    private const val OLD_ACCENT_DARK = 0xFF173B36.toInt()

    private fun mapColor(old: Int, p: Palette): Int? = when (old) {
        OLD_BG -> p.bg
        OLD_CARD -> p.card
        OLD_BORDER -> p.border
        OLD_ACCENT -> p.accent
        OLD_ACCENT_BRIGHT -> p.accentBright
        OLD_TEXT -> p.text
        OLD_MUTED -> p.muted
        OLD_FAINT -> p.faint
        OLD_WARN -> p.warn
        OLD_BAD -> p.bad
        OLD_ACCENT_DARK -> p.accentSoft
        // 0.3.1: paint 会改共享 drawable，浅/深两套 token 值都要能映射回来，
        // 否则切过浅色再切深色，节点区底色停在白色染不回来（真机反馈）
        0xFF0B0E13.toInt(), 0xFFF4F7FA.toInt() -> p.bg
        0xFF161B24.toInt() -> p.card
        0xFF1D2431.toInt(), 0xFFEAF0F5.toInt() -> p.card2
        0xFF26303F.toInt(), 0xFFD9E2EA.toInt() -> p.border
        0xFF16202A.toInt() -> p.text
        0xFF8A94A6.toInt(), 0xFF5B6B7A.toInt() -> p.muted
        0xFF8A99A8.toInt() -> p.faint
        0xFFFFB454.toInt(), 0xFFD9820B.toInt() -> p.warn
        0xFFFF5C5C.toInt(), 0xFFD93B3B.toInt() -> p.bad
        0xFFFF5C8A.toInt(), 0xFFE0447C.toInt() -> p.protocol
        0xFF2EE6A8.toInt(), 0xFF4D7CFE.toInt(), 0xFF9B6BFF.toInt(),
        0xFFFF9F43.toInt() -> p.accent
        else -> null
    }

    /** 背景专用映射：白色卡面（浅色 paint 残留）也要染回；文字色不用这个，免得白字变深。 */
    private fun mapBgColor(old: Int, p: Palette): Int? {
        if (old == 0xFFFFFFFF.toInt()) return p.card
        val alpha = (old ushr 24) and 0xFF
        if (alpha in 0x18..0x60) return p.accentSoft // accentSoft 半透明残留
        return mapColor(old, p)
    }

    /**
     * 按当前 token 重绘一棵视图树并应用字体缩放。每个 fragment 在
     * onViewCreated 末尾调一次；列表 item 在 onBindViewHolder 调。
     * 壁纸只作用于带 tag "cl_wallpaper_root" 的根容器（首页/主壳）。
     */
    fun paint(root: View) {
        val ctx = root.context
        val p = palette(ctx)
        val scale = fontScale(ctx)
        paintView(root, p, scale)
        if (root.tag == "cl_wallpaper_root") applyWallpaper(root, p)
    }

    private fun paintView(v: View, p: Palette, scale: Float) {
        when (v) {
            is MaterialCardView -> {
                mapColor(v.cardBackgroundColor.defaultColor, p)?.let { v.setCardBackgroundColor(it) }
                mapColor(v.strokeColor, p)?.let { v.strokeColor = it }
            }
            is SwitchCompat -> {
                // 红线：开关文本已在布局关 showText；这里只贯穿强调色（学 Stash）
                v.thumbTintList = ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(p.onAccent, p.muted),
                )
                v.trackTintList = ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(p.accent, p.border),
                )
            }
            is TextView -> {
                mapColor(v.currentTextColor, p)?.let { v.setTextColor(it) }
                mapColor(v.currentHintTextColor, p)?.let { v.setHintTextColor(it) }
                if (scale != 1f) {
                    val orig = v.getTag(R.id.cl_tag_font) as? Float
                    if (orig == null) {
                        v.setTag(R.id.cl_tag_font, v.textSize)
                        v.setTextSize(TypedValue.COMPLEX_UNIT_PX, v.textSize * scale)
                    }
                }
            }
            is ImageView -> {
                v.imageTintList?.defaultColor?.let { old ->
                    mapColor(old, p)?.let { v.imageTintList = ColorStateList.valueOf(it) }
                }
            }
        }
        recolorDrawable(v.background, p)
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) paintView(v.getChildAt(i), p, scale)
        }
    }

    /** shape drawable 背景+描边按 token 映射（0.3.1 整修：描边/状态/波纹都不漏）。 */
    private fun recolorDrawable(d: android.graphics.drawable.Drawable?, p: Palette) {
        if (d == null) return
        d.mutate()
        when (d) {
            is ColorDrawable -> mapBgColor(d.color, p)?.let { d.color = it }
            is GradientDrawable -> {
                try {
                    d.color?.defaultColor?.let { old ->
                        mapBgColor(old, p)?.let { d.setColor(it) }
                    }
                } catch (e: Exception) { }
                recolorStroke(d, p)
            }
            is android.graphics.drawable.LayerDrawable -> {
                for (i in 0 until d.numberOfLayers) recolorDrawable(d.getDrawable(i), p)
            }
            is android.graphics.drawable.StateListDrawable -> {
                try {
                    for (i in 0 until d.stateCount) recolorDrawable(d.getStateDrawable(i), p)
                } catch (e: Exception) { }
            }
            is android.graphics.drawable.RippleDrawable -> {
                for (i in 0 until d.numberOfLayers) recolorDrawable(d.getDrawable(i), p)
            }
            is android.graphics.drawable.InsetDrawable -> recolorDrawable(d.drawable, p)
        }
    }

    /** GradientDrawable 描边色无公开 getter，反射 GradientState 读宽+色后 setStroke 重设。 */
    private fun recolorStroke(d: GradientDrawable, p: Palette) {
        try {
            val stateField = GradientDrawable::class.java.getDeclaredField("mGradientState")
            stateField.isAccessible = true
            val state = stateField.get(d) ?: return
            val widthField = state.javaClass.getDeclaredField("mStrokeWidth")
            widthField.isAccessible = true
            val width = widthField.getInt(state)
            if (width <= 0) return
            val paintField = state.javaClass.getDeclaredField("mStrokePaint")
            paintField.isAccessible = true
            val paint = paintField.get(state) as? android.graphics.Paint ?: return
            mapBgColor(paint.color, p)?.let { d.setStroke(width, it) }
        } catch (e: Exception) { }
    }

    private fun applyWallpaper(root: View, p: Palette) {
        val ctx = root.context
        when (wallpaper(ctx)) {
            WALL_AURORA -> root.background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF06231D.toInt(), p.bg, 0xFF0A1B33.toInt()),
            )
            WALL_SUNSET -> root.background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF2B1530.toInt(), p.bg, 0xFF331A0A.toInt()),
            )
            WALL_CUSTOM -> {
                val uri = wallpaperUri(ctx)
                if (uri.isNotBlank()) {
                    try {
                        val bmp = ctx.contentResolver.openInputStream(Uri.parse(uri))?.use {
                            BitmapFactory.decodeStream(it)
                        }
                        if (bmp != null) {
                            // 模糊近似：缩小再放大 + 底色蒙层，强度随 blur 滑杆
                            val small = android.graphics.Bitmap.createScaledBitmap(
                                bmp, 48, 48, true,
                            )
                            val d = BitmapDrawable(ctx.resources, small)
                            d.alpha = 255 - (blur(ctx) * 1.6f).toInt().coerceIn(0, 200)
                            root.background = d
                            return
                        }
                    } catch (e: Exception) {
                        // 壁纸读不到就退回纯底色，不崩
                    }
                }
                root.setBackgroundColor(p.bg)
            }
            else -> root.setBackgroundColor(p.bg)
        }
    }

    /**
     * 底栏三样式（规格 §10.1）：悬浮胶囊 / 贴底 / 隐藏。
     * 隐藏时底栏 GONE，由 MainActivity 边缘上滑唤出（临时显示后自动收起）。
     */
    fun styleBottomNav(nav: BottomNavigationView) {
        val ctx = nav.context
        val p = palette(ctx)
        val states = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(p.accent, p.muted),
        )
        nav.itemIconTintList = states
        nav.itemTextColor = states
        val density = ctx.resources.displayMetrics.density
        val lp = nav.layoutParams as? ViewGroup.MarginLayoutParams
        when (bottomBar(ctx)) {
            BAR_CAPSULE -> {
                nav.visibility = View.VISIBLE
                val bg = GradientDrawable().apply {
                    cornerRadius = 32f * density
                    setColor(withAlpha(p.card2, 0xE6))
                    setStroke((1f * density).toInt(), p.border)
                }
                nav.background = bg
                lp?.let {
                    it.leftMargin = (16f * density).toInt()
                    it.rightMargin = (16f * density).toInt()
                    it.bottomMargin = (12f * density).toInt()
                    nav.layoutParams = it
                }
                nav.elevation = 12f * density
            }
            BAR_HIDDEN -> {
                nav.visibility = View.GONE
            }
            else -> { // 贴底
                nav.visibility = View.VISIBLE
                nav.setBackgroundColor(p.bg)
                lp?.let {
                    it.leftMargin = 0
                    it.rightMargin = 0
                    it.bottomMargin = 0
                    nav.layoutParams = it
                }
                nav.elevation = 0f
            }
        }
    }

    // ---- 颜色工具 ----
    fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))

    fun lighten(color: Int, f: Float): Int {
        val r = (Color.red(color) + (255 - Color.red(color)) * f).toInt()
        val g = (Color.green(color) + (255 - Color.green(color)) * f).toInt()
        val b = (Color.blue(color) + (255 - Color.blue(color)) * f).toInt()
        return Color.rgb(r, g, b)
    }

    fun darken(color: Int, f: Float): Int {
        val r = (Color.red(color) * (1 - f)).toInt()
        val g = (Color.green(color) * (1 - f)).toInt()
        val b = (Color.blue(color) * (1 - f)).toInt()
        return Color.rgb(r, g, b)
    }
}
