package dev.yingzhou.app.themes

import org.json.JSONObject

/**
 * 新一代内置主题（哥哥 2026-12-26 重新定：夜间不再整片发蓝，
 * 并准备几个内置主题）。与 2026-12-25 删除的旧九套无关：新 id、
 * 新名字，旧退役清单继续清理旧副本，不会误删这一批。
 *
 * 内置主题不是图片包：清单由代码生成并种子落盘到主题库，预览/套用/
 * 导出/以此为底制作全部走既有真链路；日夜两套角色色写全，套用后
 * 全 App（设置/播放/阅读外壳/底栏）一起跟随，不靠壁纸撑场面。
 */
internal object BuiltinThemes {
    data class Spec(
        val key: String, val id: String, val name: String, val description: String,
        val palette: String, val navigation: String, val homeForm: String,
        val heroStyle: String, val heroHeightDp: Int, val cardStyle: String,
        val gridColumns: Int, val radiusDp: Int,
        val light: List<String>, val dark: List<String>,
    )

    // 角色顺序与 ThemeManifest.roles 一致：
    // primary/onPrimary/primaryContainer/onPrimaryContainer/background/
    // onBackground/surface/onSurface/surfaceVariant/onSurfaceVariant/
    // outline/outlineVariant。
    val specs: List<Spec> = listOf(
        Spec(
            "builtin-warm-ink", "yingzhou.builtin.warm-ink", "暖墨放映厅",
            "暖石墨底配映舟金，夜间不发蓝；沉浸大图与三列海报。",
            "ocean", "liquid", "immersive", "immersive", 420, "posterGrid", 3, 14,
            listOf("#9A6200", "#FFFFFF", "#F6DFB4", "#3D2800", "#F6F1E8", "#2A241C",
                "#FFFCF6", "#2A241C", "#EADFCB", "#62543F", "#A08A68", "#D8C6A4"),
            listOf("#F2C572", "#2A1C05", "#4A3410", "#FFE3B3", "#121110", "#F5EFE6",
                "#1D1B18", "#F5EFE6", "#2B2722", "#C9BBA8", "#8A7A66", "#4A4238"),
        ),
        Spec(
            "builtin-celadon", "yingzhou.builtin.celadon", "青瓷夜话",
            "青瓷釉色配深茶底，清润不冷；轮播三列与液态玻璃底栏。",
            "teal", "liquid", "carousel", "deck", 360, "posterGrid", 3, 16,
            listOf("#087F78", "#FFFFFF", "#CDEEE7", "#073B36", "#EEF5F0", "#1D2B26",
                "#FCFEFC", "#1D2B26", "#DDEAE1", "#445A4F", "#7FA294", "#BFD6C9"),
            listOf("#7FD8C8", "#00332E", "#14524B", "#BFF3E9", "#101816", "#EAF3EF",
                "#1A2723", "#EAF3EF", "#283B35", "#AEC7BB", "#637F73", "#3A5049"),
        ),
        Spec(
            "builtin-crimson", "yingzhou.builtin.crimson", "绯幕首映",
            "酒红幕布配玫瑰金，首映仪式感；沉浸大图与杂志编排。",
            "slate", "frosted", "immersive", "immersive", 440, "magazine", 3, 12,
            listOf("#B4234A", "#FFFFFF", "#FBDCE6", "#570E24", "#FAF0F2", "#2E1620",
                "#FFFBFC", "#2E1620", "#F2DCE3", "#6B4353", "#C08A9B", "#E2C0CC"),
            listOf("#FF9EB8", "#4A0E22", "#6E1B36", "#FFD9E4", "#180F13", "#F7EBEF",
                "#26181E", "#F7EBEF", "#39252E", "#D2B0BE", "#8A6172", "#543A46"),
        ),
        Spec(
            "builtin-wisteria", "yingzhou.builtin.wisteria", "紫藤夜市",
            "紫藤与霓虹粉的夜市气，底色是暖紫黑不是蓝黑；经典货架。",
            "slate", "liquid", "classic", "stacked", 340, "posterGrid", 3, 18,
            listOf("#6D3BD1", "#FFFFFF", "#E7DEFF", "#2C1854", "#F3EFFA", "#271C3D",
                "#FDFCFF", "#271C3D", "#E4DCF4", "#574A73", "#A08AC4", "#CDBFE6"),
            listOf("#CDB4FF", "#2E1A52", "#46306E", "#E9DEFF", "#16121E", "#F0EAF9",
                "#221B30", "#F0EAF9", "#322847", "#BFB0D8", "#77668F", "#483C61"),
        ),
        Spec(
            "builtin-forest", "yingzhou.builtin.forest", "森野电台",
            "深林绿配苔藓金，护眼耐看；轮播三列与磨砂底栏。",
            "teal", "frosted", "carousel", "deck", 360, "posterGrid", 3, 15,
            listOf("#2F6B3A", "#FFFFFF", "#D8EEDB", "#12351B", "#EFF5EC", "#1E2B20",
                "#FCFEFB", "#1E2B20", "#DCE9D8", "#46594A", "#8CA98F", "#C2D8C0"),
            listOf("#9AD8A8", "#0B3317", "#1E4D2A", "#D2F2D8", "#0F1712", "#EAF4EC",
                "#1A2820", "#EAF4EC", "#283B30", "#ACC6B2", "#64806E", "#3A5244"),
        ),
        Spec(
            "builtin-cream-paper", "yingzhou.builtin.cream-paper", "奶油纸页",
            "奶油纸面配焦糖棕，日间像纸、夜间是暖棕黑；清爽片库。",
            "ocean", "minimal", "classic", "banner", 300, "posterGrid", 3, 10,
            listOf("#9A5A24", "#FFFFFF", "#F3DFC4", "#402507", "#FAF4E8", "#33261A",
                "#FFFCF4", "#33261A", "#EFE0C8", "#6B563E", "#B0946E", "#DCC7A2"),
            listOf("#E8B87E", "#38200A", "#573713", "#FBE3C2", "#171310", "#F6EDDF",
                "#241D17", "#F6EDDF", "#362B21", "#D3BEA4", "#8F7A5E", "#514234"),
        ),
    )

    val ids: Set<String> = specs.map { it.id }.toSet()
    fun isBuiltin(id: String): Boolean = id in ids
    fun order(id: String): Int = specs.indexOfFirst { it.id == id }.let { if (it < 0) Int.MAX_VALUE else it }

    private val roles = listOf(
        "primary", "onPrimary", "primaryContainer", "onPrimaryContainer",
        "background", "onBackground", "surface", "onSurface",
        "surfaceVariant", "onSurfaceVariant", "outline", "outlineVariant",
    )

    fun manifestJson(spec: Spec): String {
        fun colors(values: List<String>): JSONObject {
            require(values.size == roles.size) { "内置主题 ${spec.name} 配色角色不全" }
            return JSONObject().also { obj -> roles.zip(values).forEach { (role, hex) -> obj.put(role, hex) } }
        }
        return JSONObject()
            .put("format", ThemeManifest.FORMAT)
            .put("schemaVersion", 1)
            .put("id", spec.id)
            .put("name", spec.name)
            .put("version", "1.0.0")
            .put("author", "映舟")
            .put("description", spec.description)
            .put("minAppVersion", "0.16.42")
            .put("appearance", JSONObject()
                .put("mode", "system")
                .put("palette", spec.palette)
                .put("fontScale", 0.95)
                .put("navigation", spec.navigation))
            .put("colors", JSONObject()
                .put("light", colors(spec.light))
                .put("dark", colors(spec.dark)))
            .put("home", JSONObject()
                .put("schemaVersion", 2)
                .put("id", "custom")
                .put("heroStyle", spec.heroStyle)
                .put("heroHeightDp", spec.heroHeightDp)
                .put("accentRole", "primary")
                .put("filterStyle", "compact")
                .put("cardStyle", spec.cardStyle)
                .put("toolbarStyle", "pill-scroll")
                .put("gridColumns", spec.gridColumns)
                .put("radiusDp", spec.radiusDp)
                .put("tone", "inherit")
                .put("fontScale", 1.0)
                .put("borderWidthDp", 0.5)
                .put("homeForm", spec.homeForm)
                .put("homeShowHistory", true)
                .put("homeShowCategories", true))
            .toString()
    }

    fun manifests(): List<ThemeManifest> =
        specs.map { ThemeManifest.parse(manifestJson(it).toByteArray(Charsets.UTF_8)) }
}
