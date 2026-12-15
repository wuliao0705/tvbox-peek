package dev.yingzhou.app.themes

import org.json.JSONObject
import kotlin.math.pow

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
) {
    fun toJson(): String {
        fun colors(map: Map<String, String>): JSONObject {
            val obj = JSONObject()
            ThemeManifest.roles.forEach { role -> map[role]?.let { obj.put(role, it) } }
            return obj
        }
        return JSONObject()
            .put("format", ThemeManifest.FORMAT).put("schemaVersion", 1)
            .put("id", id).put("name", name).put("version", "1.0.0")
            .put("author", author).put("description", description)
            .put("minAppVersion", "0.11.0")
            .put("appearance", JSONObject().put("mode", mode).put("palette", palette)
                .put("fontScale", fontScale.toDouble()).put("navigation", navigation))
            .put("colors", JSONObject().put("light", colors(light)).put("dark", colors(dark)))
            .put("home", JSONObject().put("schemaVersion", 2).put("id", "custom")
                .put("heroStyle", heroStyle).put("heroHeightDp", heroHeightDp)
                .put("accentRole", "primary").put("filterStyle", filterStyle)
                .put("cardStyle", cardStyle).put("toolbarStyle", "pill-scroll")
                .put("gridColumns", gridColumns).put("radiusDp", radiusDp)
                .put("tone", "inherit").put("fontScale", 1.0).put("borderWidthDp", 0.5))
            .toString(2)
    }

    /** 全量校验：返回错误文案，null 表示可保存。 */
    fun validate(): String? = runCatching {
        ThemeManifest.parse(toJson().toByteArray(Charsets.UTF_8)); null
    }.getOrElse { it.message ?: "主题无效" }

    /** 对比度警告：正文/背景低于 WCAG 4.5 时提醒，不阻断保存。 */
    fun contrastWarnings(): List<String> {
        val warnings = mutableListOf<String>()
        listOf("浅色" to light, "深色" to dark).forEach { (label, map) ->
            val bg = map["background"]; val fg = map["onBackground"]
            if (bg != null && fg != null && contrastRatio(bg, fg) < 4.5) {
                warnings += "${label}正文与背景对比度不足（${"%.1f".format(contrastRatio(bg, fg))}:1），文字可能看不清"
            }
            val primary = map["primary"]; val onPrimary = map["onPrimary"]
            if (primary != null && onPrimary != null && contrastRatio(primary, onPrimary) < 3.0) {
                warnings += "${label}主色按钮文字对比度不足"
            }
        }
        return warnings
    }

    companion object {
        val DEFAULT_LIGHT = mapOf(
            "primary" to "#0B6BCB", "onPrimary" to "#FFFFFF",
            "primaryContainer" to "#D6E9FF", "onPrimaryContainer" to "#0A2A4A",
            "background" to "#F6F9FC", "onBackground" to "#14202B",
            "surface" to "#FFFFFF", "onSurface" to "#14202B",
            "surfaceVariant" to "#E3ECF4", "onSurfaceVariant" to "#44586A",
            "outline" to "#7A8FA3", "outlineVariant" to "#C4D3E0",
        )
        val DEFAULT_DARK = mapOf(
            "primary" to "#7FC4FF", "onPrimary" to "#06263F",
            "primaryContainer" to "#0E3A5C", "onPrimaryContainer" to "#D6E9FF",
            "background" to "#0B1220", "onBackground" to "#E6EEF6",
            "surface" to "#121C2C", "onSurface" to "#E6EEF6",
            "surfaceVariant" to "#1D2A3E", "onSurfaceVariant" to "#A9BCCF",
            "outline" to "#5B7189", "outlineVariant" to "#2C3E55",
        )
        val SWATCHES = listOf(
            "#0B6BCB", "#0E7C7B", "#7C4DFF", "#E11D48", "#F59E0B", "#16A34A",
            "#0F172A", "#F6F9FC", "#FFFFFF", "#14202B", "#7FC4FF", "#FFD166",
        )

        fun isHexColor(text: String): Boolean = Regex("#[0-9a-fA-F]{6}").matches(text.trim())

        fun contrastRatio(a: String, b: String): Double {
            fun luminance(hex: String): Double {
                if (!isHexColor(hex)) return 0.0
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
            )
        }
    }
}
