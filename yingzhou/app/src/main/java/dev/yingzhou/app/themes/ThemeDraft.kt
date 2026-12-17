package dev.yingzhou.app.themes

import org.json.JSONObject
import kotlin.math.pow
import kotlin.math.round

// 作者：无聊
// 主题制作草稿：可视化编辑的字段集，导出为 yingzhou.theme v1 清单 JSON。
// 保存前必须过 ThemeManifest.parse 全量校验，预览与真机同协议。

data class ThemeDraft(
    val id: String = "my-theme",
    val name: String = "我的主题",
    val author: String = "无聊",
    val description: String = "",
    val mode: String = "system",          // system/light/dark
    val palette: String = "ocean",        // ocean/teal/slate
    val navigation: String = "liquid",    // liquid/frosted/minimal
    val fontScale: Float = 0.95f,
    val heroStyle: String = "immersive",
    val cardStyle: String = "posterGrid",
    val filterStyle: String = "compact",
    val gridColumns: Int = 3,
    val radiusDp: Int = 14,
    val heroHeightDp: Int = 280,
    val light: Map<String, String> = DEFAULT_LIGHT,
    val dark: Map<String, String> = DEFAULT_DARK,
    // 以此改/导入编辑时保留原主题的版本、首页色调与边框，不在保存时被默认值悄悄覆盖。
    val version: String = "1.0.0",
    val tone: String = "inherit",          // inherit/white/ice
    val borderWidthDp: Float = 0.5f,
) {
    fun toJson(): String {
        fun colors(map: Map<String, String>): JSONObject {
            val obj = JSONObject()
            ThemeManifest.roles.forEach { role -> map[role]?.let { obj.put(role, it) } }
            return obj
        }
        // Float.toDouble 会把 1.1f 变成 1.1000000238，越过清单的闭区间上限；先四舍五入到 4 位小数。
        fun scale(v: Float): Double = round(v.toDouble() * 10000) / 10000.0
        return JSONObject()
            .put("format", ThemeManifest.FORMAT).put("schemaVersion", 1)
            .put("id", id.trim()).put("name", name.trim()).put("version", version.trim())
            .put("author", author.trim()).put("description", description.trim())
            .put("minAppVersion", "0.11.0")
            .put("appearance", JSONObject().put("mode", mode).put("palette", palette)
                .put("fontScale", scale(fontScale.coerceIn(.85f, 1.15f))).put("navigation", navigation))
            .put("colors", JSONObject().put("light", colors(light)).put("dark", colors(dark)))
            .put("home", JSONObject().put("schemaVersion", 2).put("id", "custom")
                .put("heroStyle", heroStyle).put("heroHeightDp", heroHeightDp)
                .put("accentRole", "primary").put("filterStyle", filterStyle)
                .put("cardStyle", cardStyle).put("toolbarStyle", "pill-scroll")
                .put("gridColumns", gridColumns).put("radiusDp", radiusDp)
                .put("tone", tone).put("fontScale", scale(fontScale.coerceIn(.9f, 1.1f)))
                .put("borderWidthDp", scale(borderWidthDp.coerceIn(0f, 1f))))
            .toString(2)
    }

    /**
     * 改一个角色色，关联角色自动跟随：只改主色时按钮字/容器色一起变，
     * 只改正文时卡片字/次级字/描边一起变，不用逐个角色手调。
     */
    fun withColor(darkSet: Boolean, role: String, hex: String): ThemeDraft {
        val normalized = normalizeHex(hex) ?: return this
        val base = (if (darkSet) dark else light) + (role to normalized)
        val bg = base["background"] ?: "#FFFFFF"
        val surface = base["surface"] ?: bg
        val onBg = base["onBackground"] ?: bestInk(bg)
        val primary = base["primary"] ?: "#0B6BCB"
        val derived = when (role) {
            "primary" -> mapOf(
                "onPrimary" to bestInk(primary),
                "primaryContainer" to mixHex(primary, bg, if (darkSet) .68 else .84),
                "onPrimaryContainer" to if (contrastRatio(onBg, mixHex(primary, bg, if (darkSet) .68 else .84)) >= 4.5)
                    onBg else mixHex(primary, onBg, .45),
            )
            "background" -> mapOf(
                "onBackground" to if (contrastRatio(onBg, bg) >= 4.5) onBg else bestInk(bg),
                "surfaceVariant" to mixHex(surface, bg, .45),
                "outlineVariant" to mixHex(onBg, bg, .82),
            )
            "surface" -> mapOf(
                "onSurface" to if (contrastRatio(onBg, surface) >= 4.5) onBg else bestInk(surface),
                "surfaceVariant" to mixHex(surface, primary, .10),
                "onSurfaceVariant" to mixHex(onBg, surface, .32),
            )
            "onBackground" -> mapOf(
                "onSurface" to onBg,
                "onSurfaceVariant" to mixHex(onBg, bg, .34),
                "outline" to mixHex(onBg, bg, .52),
                "outlineVariant" to mixHex(onBg, bg, .80),
            )
            "surfaceVariant" -> mapOf(
                "onSurfaceVariant" to if (contrastRatio(onBg, base.getValue(role)) >= 4.5) onBg
                    else bestInk(base.getValue(role)),
            )
            else -> emptyMap()
        }
        val merged = base + derived
        return if (darkSet) copy(dark = merged) else copy(light = merged)
    }

    /** 以现有主题为底改：新名字新 ID，保存不会覆盖原主题。 */
    fun copyAsNew(): ThemeDraft {
        // ID 已达 64 上限时简单截断会与原 ID 相同、保存即覆盖原主题；改尾部保证不同。
        var newId = (id.removeSuffix("-copy") + "-copy").take(64).trimEnd('-', '.', '_')
        if (newId == id) newId = id.dropLast(5).trimEnd('-', '.', '_') + "-copy"
        return copy(id = newId, name = (name.removeSuffix(" 副本") + " 副本").take(48))
    }

    /** 全量校验：返回错误文案，null 表示可保存。 */
    fun validate(): String? = runCatching {
        ThemeManifest.parse(toJson().toByteArray(Charsets.UTF_8)); null
    }.getOrElse { dev.yingzhou.app.diagnostics.HumanError.describe(it, "主题无效") }

    /** 对比度警告：正文/背景低于 WCAG 4.5 时提醒，不阻断保存。 */
    fun contrastWarnings(): List<String> {
        val warnings = mutableListOf<String>()
        listOf("浅色" to light, "深色" to dark).forEach { (label, map) ->
            val bg = map["background"]; val fg = map["onBackground"]
            if (bg != null && fg != null && contrastRatio(bg, fg) < 4.5) {
                warnings += "${label}正文与背景对比度不足（${"%.1f".format(java.util.Locale.ROOT, contrastRatio(bg, fg))}:1），文字可能看不清"
            }
            val primary = map["primary"]; val onPrimary = map["onPrimary"]
            if (primary != null && onPrimary != null && contrastRatio(primary, onPrimary) < 3.0) {
                warnings += "${label}主色按钮文字对比度不足"
            }
            val surface = map["surface"]; val onSurface = map["onSurface"]
            if (surface != null && onSurface != null && contrastRatio(surface, onSurface) < 4.5) {
                warnings += "${label}卡片文字与卡片底色对比度不足"
            }
            val variant = map["surfaceVariant"]; val onVariant = map["onSurfaceVariant"]
            if (variant != null && onVariant != null && contrastRatio(variant, onVariant) < 4.5) {
                warnings += "${label}次级文字对比度不足"
            }
        }
        return warnings
    }

    companion object {
        val DEFAULT_LIGHT = mapOf(
            "primary" to "#0B6BCB", "onPrimary" to "#FFFFFF",
            "primaryContainer" to "#D6E9FF", "onPrimaryContainer" to "#0A2A4A",
            "background" to "#EAF1F7", "onBackground" to "#16222E",
            "surface" to "#FCFEFF", "onSurface" to "#16222E",
            "surfaceVariant" to "#D9E6F0", "onSurfaceVariant" to "#3F5568",
            "outline" to "#8299AE", "outlineVariant" to "#BCCFDE",
        )
        val DEFAULT_DARK = mapOf(
            "primary" to "#7FC4FF", "onPrimary" to "#06263F",
            "primaryContainer" to "#0E3A5C", "onPrimaryContainer" to "#D6E9FF",
            "background" to "#101A28", "onBackground" to "#E8F0F8",
            "surface" to "#1B2A3C", "onSurface" to "#E8F0F8",
            "surfaceVariant" to "#2A3E56", "onSurfaceVariant" to "#B2C6D8",
            "outline" to "#607A94", "outlineVariant" to "#3C526C",
        )
        val SWATCHES = listOf(
            "#0B6BCB", "#0E7C7B", "#7C4DFF", "#E11D48", "#F59E0B", "#16A34A",
            "#0F172A", "#F6F9FC", "#FFFFFF", "#14202B", "#7FC4FF", "#FFD166",
        )

        fun isHexColor(text: String): Boolean = normalizeHex(text) != null

        /** 入口统一 trim+大写规范化；带空格色值不再校验过、取通道时崩。 */
        fun normalizeHex(text: String): String? =
            text.trim().takeIf { Regex("#[0-9a-fA-F]{6}").matches(it) }?.uppercase()

        /** a 向 b 混合 amount（0=a，1=b），返回 #RRGGBB。 */
        fun mixHex(a: String, b: String, amount: Double): String {
            val na = normalizeHex(a) ?: return a
            val nb = normalizeHex(b) ?: return na
            @Suppress("NAME_SHADOWING") val a = na
            @Suppress("NAME_SHADOWING") val b = nb
            val t = amount.coerceIn(0.0, 1.0)
            fun channel(hex: String, i: Int) = hex.substring(i, i + 2).toInt(16)
            val rgb = listOf(1, 3, 5).map { i ->
                (channel(a, i) + (channel(b, i) - channel(a, i)) * t).toInt().coerceIn(0, 255)
            }
            return "#%02X%02X%02X".format(rgb[0], rgb[1], rgb[2])
        }

        /** 在黑/白里选与底色对比度更高的字色。 */
        fun bestInk(background: String): String =
            if (contrastRatio("#FFFFFF", background) >= contrastRatio("#111111", background)) "#FFFFFF" else "#111111"

        fun contrastRatio(a: String, b: String): Double {
            fun luminance(raw: String): Double {
                val hex = normalizeHex(raw) ?: return 0.0
                val channels = listOf(1, 3, 5).map {
                    val c = hex.substring(it, it + 2).toInt(16) / 255.0
                    if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
                }
                return 0.2126 * channels[0] + 0.7152 * channels[1] + 0.0722 * channels[2]
            }
            val la = luminance(a); val lb = luminance(b)
            val (hi, lo) = if (la >= lb) la to lb else lb to la
            return (hi + 0.05) / (lo + 0.05)
        }

        fun fromManifest(m: ThemeManifest): ThemeDraft {
            fun hex(map: Map<String, Long>): Map<String, String> =
                map.mapValues { (_, v) -> "#%06X".format(v and 0xFFFFFF) }
            return ThemeDraft(
                id = m.id, name = m.name, author = m.author, description = m.description,
                mode = m.mode, palette = m.palette, navigation = m.navigation,
                fontScale = m.fontScale, heroStyle = m.home.heroStyle,
                cardStyle = m.home.cardStyle, filterStyle = m.home.filterStyle,
                gridColumns = m.home.gridColumns, radiusDp = m.home.radiusDp,
                heroHeightDp = m.home.heroHeightDp.coerceIn(140, 360),
                light = DEFAULT_LIGHT + hex(m.light), dark = DEFAULT_DARK + hex(m.dark),
                version = m.version, tone = m.home.tone, borderWidthDp = m.home.borderWidthDp,
            )
        }
    }
}
