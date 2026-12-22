package io.nekohasekai.sagernet.chengliu.ui.theme

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import org.json.JSONObject

/**
 * 澄流主题引擎 v2（2026-12-22 从零重做）。
 *
 * 旧实现是布局写死旧色板 + ChengliuAppearance.paint() 运行时遍历视图树
 * 事后染色，浅/深互染、原生页不吃主题。新引擎是 token 驱动：
 * 组件构建时直接从 [Tokens] 取值，切换主题 = 换 token 重组界面，
 * 不存在染色残留。旧外观页与 paint 机制整体删除。
 */
object ClTheme {

    enum class Mode { DARK, LIGHT, SYSTEM }
    enum class NodeLayout { DOUBLE, SINGLE, COMPACT }
    enum class BottomBar { FLOATING, DOCKED, HIDDEN }
    enum class StatusCard { STANDARD, MINI, BIG_BUTTON }
    enum class Wallpaper { NONE, AURORA, SUNSET, OCEAN }

    data class Settings(
        val mode: Mode = Mode.DARK,
        val accent: Int = 0xFF2EE6A8.toInt(),
        val nodeLayout: NodeLayout = NodeLayout.DOUBLE,
        val bottomBar: BottomBar = BottomBar.FLOATING,
        val statusCard: StatusCard = StatusCard.STANDARD,
        val wallpaper: Wallpaper = Wallpaper.NONE,
        val wallpaperBlur: Int = 40,          // 0..100
        val fontScale: Float = 1.0f,          // 0.85..1.25
        val density: Float = 1.0f,            // 0.85..1.2 卡片间距系数
        val reduceMotion: Boolean = false,
        val latencyAsSignal: Boolean = false,
        val presetName: String = "澄夜",
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("mode", mode.name)
            .put("accent", accent)
            .put("nodeLayout", nodeLayout.name)
            .put("bottomBar", bottomBar.name)
            .put("statusCard", statusCard.name)
            .put("wallpaper", wallpaper.name)
            .put("wallpaperBlur", wallpaperBlur)
            .put("fontScale", fontScale.toDouble())
            .put("density", density.toDouble())
            .put("reduceMotion", reduceMotion)
            .put("latencyAsSignal", latencyAsSignal)
            .put("presetName", presetName)

        companion object {
            fun fromJson(o: JSONObject): Settings = Settings(
                mode = runCatching { Mode.valueOf(o.optString("mode", "DARK")) }.getOrDefault(Mode.DARK),
                accent = o.optInt("accent", 0xFF2EE6A8.toInt()),
                nodeLayout = runCatching { NodeLayout.valueOf(o.optString("nodeLayout", "DOUBLE")) }
                    .getOrDefault(NodeLayout.DOUBLE),
                bottomBar = runCatching { BottomBar.valueOf(o.optString("bottomBar", "FLOATING")) }
                    .getOrDefault(BottomBar.FLOATING),
                statusCard = runCatching { StatusCard.valueOf(o.optString("statusCard", "STANDARD")) }
                    .getOrDefault(StatusCard.STANDARD),
                wallpaper = runCatching { Wallpaper.valueOf(o.optString("wallpaper", "NONE")) }
                    .getOrDefault(Wallpaper.NONE),
                wallpaperBlur = o.optInt("wallpaperBlur", 40).coerceIn(0, 100),
                fontScale = o.optDouble("fontScale", 1.0).toFloat().coerceIn(0.85f, 1.25f),
                density = o.optDouble("density", 1.0).toFloat().coerceIn(0.85f, 1.2f),
                reduceMotion = o.optBoolean("reduceMotion", false),
                latencyAsSignal = o.optBoolean("latencyAsSignal", false),
                presetName = o.optString("presetName", "自定义"),
            )
        }
    }

    /** 设计 token：组件只读这里，不写死颜色/圆角/间距。 */
    data class Tokens(
        val dark: Boolean,
        val bg: Int,
        val card: Int,
        val cardAlt: Int,
        val sheet: Int,
        val stroke: Int,
        val text: Int,
        val textSub: Int,
        val textFaint: Int,
        val accent: Int,
        val accentSoft: Int,
        val onAccent: Int,
        val blue: Int,
        val pink: Int,
        val warn: Int,
        val danger: Int,
        val good: Int,
        val mid: Int,
        val slow: Int,
        val radiusCard: Int = 20,
        val radiusNode: Int = 16,
        val radiusSheet: Int = 28,
        val pagePad: Int = 16,
        val cardGap: Int = 12,
        val fontScale: Float = 1f,
        val density: Float = 1f,
    ) {
        fun latencyColor(ms: Int, ok: Boolean): Int = when {
            !ok || ms <= 0 -> textFaint
            ms < 100 -> good
            ms < 200 -> mid
            ms < 400 -> warn
            else -> danger
        }
    }

    val presets: List<Pair<String, Settings>> = listOf(
        "澄夜" to Settings(),
        "澄昼" to Settings(
            mode = Mode.LIGHT, accent = 0xFF4D7CFE.toInt(),
            nodeLayout = NodeLayout.SINGLE, bottomBar = BottomBar.DOCKED,
            statusCard = StatusCard.MINI, presetName = "澄昼",
        ),
        "极客" to Settings(
            mode = Mode.DARK, accent = 0xFF9B6BFF.toInt(),
            nodeLayout = NodeLayout.COMPACT, bottomBar = BottomBar.HIDDEN,
            statusCard = StatusCard.BIG_BUTTON, fontScale = 1.1f,
            density = 0.9f, presetName = "极客",
        ),
    )

    val accentChoices: List<Pair<String, Int>> = listOf(
        "青绿" to 0xFF2EE6A8.toInt(),
        "电光蓝" to 0xFF4D7CFE.toInt(),
        "紫" to 0xFF9B6BFF.toInt(),
        "粉" to 0xFFFF5C8A.toInt(),
        "橙" to 0xFFFF9F43.toInt(),
        "青" to 0xFF22C7D6.toInt(),
    )

    private const val PREFS = "chengliu_appearance_v2"
    private const val KEY_CURRENT = "current"
    private const val KEY_MINE = "my_presets"

    fun load(context: Context): Settings {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_CURRENT, null) ?: return Settings()
        return runCatching { Settings.fromJson(JSONObject(raw)) }.getOrDefault(Settings())
    }

    fun save(context: Context, settings: Settings) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_CURRENT, settings.toJson().toString()).apply()
    }

    fun myPresets(context: Context): List<Pair<String, Settings>> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_MINE, null) ?: return emptyList()
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyList()
        return obj.keys().asSequence().mapNotNull { name ->
            runCatching { name to Settings.fromJson(obj.getJSONObject(name)) }.getOrNull()
        }.toList()
    }

    fun saveMyPreset(context: Context, name: String, settings: Settings) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val obj = runCatching { JSONObject(prefs.getString(KEY_MINE, "{}")) }
            .getOrDefault(JSONObject())
        obj.put(name, settings.copy(presetName = name).toJson())
        prefs.edit().putString(KEY_MINE, obj.toString()).apply()
    }

    fun deleteMyPreset(context: Context, name: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val obj = runCatching { JSONObject(prefs.getString(KEY_MINE, "{}")) }
            .getOrDefault(JSONObject())
        obj.remove(name)
        prefs.edit().putString(KEY_MINE, obj.toString()).apply()
    }

    fun exportJson(settings: Settings): String =
        JSONObject().put("chengliuPreset", 1).put("settings", settings.toJson()).toString(2)

    /**
     * 严格导入预设：任何字段类型不对、枚举值非法、accent 不是不透明色、
     * 数值越界，都整体返回 null（导入失败），绝不静默重置成默认主题。
     * 与之相对，[Settings.fromJson] 是宽容版，只用于读本机已存的设置/预设。
     * 未知字段忽略（向前兼容新版本导出的预设）。
     */
    fun importJson(text: String): Settings? {
        // 预设文件很小：空/超大文本直接拒绝，避免拿任意大文件当预设解析。
        if (text.isBlank() || text.length > 64 * 1024) return null
        val obj = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val inner: JSONObject = if (obj.has("settings")) {
            // 带 settings 的必须是导出格式：版本号若存在须为整数 1，settings 须为对象。
            if (obj.has("chengliuPreset") && integralValue(obj.get("chengliuPreset")) != 1L) {
                return null
            }
            obj.optJSONObject("settings") ?: return null
        } else {
            obj
        }
        return strictFromJson(inner)
    }

    /** JSON 整数值：只认 Integer/Long（以及无小数部分的 Double），其余返回 null。 */
    private fun integralValue(value: Any?): Long? = when (value) {
        is Int -> value.toLong()
        is Long -> value
        is Double -> if (value.isFinite() && value == Math.floor(value)) value.toLong() else null
        else -> null
    }

    private fun strictFromJson(o: JSONObject): Settings? {
        // mode 与 accent 是预设的身份字段，必须存在且合法；
        // 空对象 / 无关 JSON 因此直接判失败，而不是导入成默认主题。
        if (!o.has("mode") || !o.has("accent")) return null
        val defaults = Settings()

        fun <E : Enum<E>> enumField(name: String, values: Array<E>, fallback: E): E? {
            if (!o.has(name)) return fallback
            val raw = o.get(name) as? String ?: return null
            return values.firstOrNull { it.name == raw }
        }

        fun boolField(name: String, fallback: Boolean): Boolean? {
            if (!o.has(name)) return fallback
            return o.get(name) as? Boolean
        }

        fun floatField(name: String, fallback: Float, min: Float, max: Float): Float? {
            if (!o.has(name)) return fallback
            val raw = (o.get(name) as? Number)?.toDouble() ?: return null
            if (!raw.isFinite() || raw < min || raw > max) return null
            return raw.toFloat()
        }

        val mode = enumField("mode", Mode.values(), defaults.mode) ?: return null

        val accentLong = integralValue(o.get("accent")) ?: return null
        if (accentLong < Int.MIN_VALUE || accentLong > Int.MAX_VALUE) return null
        val accent = accentLong.toInt()
        // accent 必须不透明：透明/半透明强调色会让按钮与选中态直接消失。
        if (Color.alpha(accent) != 0xFF) return null

        val nodeLayout =
            enumField("nodeLayout", NodeLayout.values(), defaults.nodeLayout) ?: return null
        val bottomBar =
            enumField("bottomBar", BottomBar.values(), defaults.bottomBar) ?: return null
        val statusCard =
            enumField("statusCard", StatusCard.values(), defaults.statusCard) ?: return null
        val wallpaper =
            enumField("wallpaper", Wallpaper.values(), defaults.wallpaper) ?: return null

        val wallpaperBlur = if (!o.has("wallpaperBlur")) {
            defaults.wallpaperBlur
        } else {
            val raw = integralValue(o.get("wallpaperBlur")) ?: return null
            if (raw < 0 || raw > 100) return null
            raw.toInt()
        }

        val fontScale = floatField("fontScale", defaults.fontScale, 0.85f, 1.25f) ?: return null
        val density = floatField("density", defaults.density, 0.85f, 1.2f) ?: return null
        val reduceMotion = boolField("reduceMotion", defaults.reduceMotion) ?: return null
        val latencyAsSignal =
            boolField("latencyAsSignal", defaults.latencyAsSignal) ?: return null

        val presetName = if (!o.has("presetName")) {
            "自定义"
        } else {
            val raw = o.get("presetName") as? String ?: return null
            if (raw.isBlank() || raw.length > 64 ||
                raw.any { it.isISOControl() }) return null
            raw
        }

        return Settings(
            mode = mode,
            accent = accent,
            nodeLayout = nodeLayout,
            bottomBar = bottomBar,
            statusCard = statusCard,
            wallpaper = wallpaper,
            wallpaperBlur = wallpaperBlur,
            fontScale = fontScale,
            density = density,
            reduceMotion = reduceMotion,
            latencyAsSignal = latencyAsSignal,
            presetName = presetName,
        )
    }

    /**
     * 强调色上的文字色：按 accent 的相对亮度（WCAG sRGB 线性化）选黑/白，
     * 保证任意强调色（含用户导入的）上文字都可读。亮度约 0.179 是黑白
     * 对比度相等的分界点。
     */
    private fun onAccentFor(accent: Int): Int {
        fun linear(channel: Int): Double {
            val c = channel / 255.0
            return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        val luminance = 0.2126 * linear(Color.red(accent)) +
            0.7152 * linear(Color.green(accent)) +
            0.0722 * linear(Color.blue(accent))
        return if (luminance > 0.179) 0xFF0B0E13.toInt() else 0xFFFFFFFF.toInt()
    }

    fun tokens(context: Context, s: Settings): Tokens {
        val systemDark = (context.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val dark = when (s.mode) {
            Mode.DARK -> true
            Mode.LIGHT -> false
            Mode.SYSTEM -> systemDark
        }
        // 本地旧记录的 accent 可能带透明通道：统一补不透明，保证实色底
        // 与 onAccent 对比度计算用的是同一个颜色（Ai868 主题审查）。
        val accent = s.accent or Color.BLACK
        val accentSoft = Color.argb(
            if (dark) 38 else 30,
            Color.red(accent), Color.green(accent), Color.blue(accent),
        )
        // fontScale/density 非有限值（NaN/Inf）回退 1 并夹回合法区间，
        // 防止坏记录让字号/间距计算出 NaN 尺寸。
        val fontScale = if (s.fontScale.isFinite())
            s.fontScale.coerceIn(0.85f, 1.25f) else 1f
        val density = if (s.density.isFinite())
            s.density.coerceIn(0.85f, 1.2f) else 1f
        return if (dark) Tokens(
            dark = true,
            bg = 0xFF0B0E13.toInt(), card = 0xFF161B24.toInt(),
            cardAlt = 0xFF1D2431.toInt(), sheet = 0xFF171D28.toInt(),
            stroke = 0x1FFFFFFF, text = 0xFFF2F5F9.toInt(),
            textSub = 0xFF9AA6B8.toInt(), textFaint = 0xFF5E6B7E.toInt(),
            accent = accent, accentSoft = accentSoft, onAccent = onAccentFor(accent),
            blue = 0xFF4D7CFE.toInt(), pink = 0xFFFF5C8A.toInt(),
            warn = 0xFFFFB454.toInt(), danger = 0xFFFF5C5C.toInt(),
            good = 0xFF2EE6A8.toInt(), mid = 0xFFB7E62E.toInt(),
            slow = 0xFFFFB454.toInt(),
            fontScale = fontScale, density = density,
        ) else Tokens(
            dark = false,
            bg = 0xFFF2F4F8.toInt(), card = 0xFFFFFFFF.toInt(),
            cardAlt = 0xFFE9EDF4.toInt(), sheet = 0xFFFFFFFF.toInt(),
            stroke = 0x14000000, text = 0xFF141A24.toInt(),
            textSub = 0xFF5B6B80.toInt(), textFaint = 0xFF93A2B5.toInt(),
            accent = accent, accentSoft = accentSoft, onAccent = onAccentFor(accent),
            blue = 0xFF3B6FE0.toInt(), pink = 0xFFE0447C.toInt(),
            warn = 0xFFE08A1E.toInt(), danger = 0xFFE04444.toInt(),
            good = 0xFF0FA97C.toInt(), mid = 0xFF7FB80E.toInt(),
            slow = 0xFFE08A1E.toInt(),
            fontScale = fontScale, density = density,
        )
    }
}
