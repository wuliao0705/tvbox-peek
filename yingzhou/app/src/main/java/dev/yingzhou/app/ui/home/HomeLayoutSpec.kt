package dev.yingzhou.app.ui.home

// 作者：无聊
import android.content.Context
import androidx.compose.runtime.Immutable
import org.json.JSONObject

/** Presentation only. Category ids, filter values, paging and sources never enter this schema. */
@Immutable
data class HomeLayoutSpec(
    val schemaVersion: Int = 2,
    val id: String = "layered-default",
    val heroStyle: String = "cinema",
    val heroHeightDp: Int = 400,
    val accentRole: String = "primary",
    val filterStyle: String = "compact",
    val cardStyle: String = "posterGrid",
    val toolbarStyle: String = "pill-scroll",
    val gridColumns: Int = 3,
    val radiusDp: Int = 8,
    val tone: String = "inherit",
    val fontScale: Float = 1f,
    val borderWidthDp: Float = 0f,
    val detail: HomeDetail = HomeDetail(),
) {
    val effectiveColumns: Int get() = when (cardStyle) {
        "list" -> 1
        "landscape" -> gridColumns.coerceIn(1, 2)
        else -> gridColumns.coerceIn(2, 4)
    }

    /**
     * 普通海报保持精确 2:3。
     * 只有明确设置 coverRatio 时才覆盖各卡片样式的自然比例。
     */
    internal val coverAspectRatio: Float
        get() {
            val naturalRatio = when (cardStyle) {
                "square" -> 1f
                "landscape" -> 16f / 9f
                else -> 2f / 3f
            }
            return detail.n("coverRatio", naturalRatio)
                .coerceIn(.55f, 2f)
        }

    /**
     * 使用实际布局视口计算，适配分屏、折叠屏及平板窗口。
     * 不读取设备物理屏幕宽度，避免嵌套布局错误套用宽屏列数。
     */
    internal fun columnsForViewport(widthDp: Float): Int {
        if (cardStyle == "list") return 1
        if (!widthDp.isFinite() || widthDp <= 0f) return effectiveColumns

        val inset = detail.n("pageInsetDp")
        val gap = detail.n("columnGapDp")
        val available = (widthDp - inset * 2f).coerceAtLeast(1f)
        val wide = widthDp >= 600f
        val requested = when {
            cardStyle == "landscape" -> effectiveColumns
            wide -> detail.n("wideColumns").toInt().coerceIn(3, 8)
            else -> effectiveColumns
        }

        val minimumCardWidth = when (cardStyle) {
            "landscape" -> 142f
            "square" -> 92f
            "magazine" -> 100f
            else -> 96f
        }
        val fitting = ((available + gap) / (minimumCardWidth + gap))
            .toInt()
            .coerceAtLeast(1)

        return minOf(requested, fitting).coerceAtLeast(1)
    }

    fun normalized(): HomeLayoutSpec = copy(
        schemaVersion = 2,
        id = id.takeIf { it in HomeThemeOptions.presets.map { p -> p.id } || it == "custom" } ?: "custom",
        heroStyle = when (heroStyle) { "coverflow" -> "portrait"; else -> heroStyle }
            .takeIf { it in HomeThemeOptions.heroes.map { o -> o.value } } ?: "portrait",
        filterStyle = when (filterStyle) { "rounded-rows" -> "compact"; else -> filterStyle }
            .takeIf { it in HomeThemeOptions.filters.map { o -> o.value } } ?: "compact",
        cardStyle = when (cardStyle) { "poster" -> "posterGrid"; else -> cardStyle }
            .takeIf { it in HomeThemeOptions.cards.map { o -> o.value } } ?: "posterGrid",
        heroHeightDp = heroHeightDp.coerceIn(140, 460), gridColumns = gridColumns.coerceIn(2, 4),
        radiusDp = radiusDp.coerceIn(8, 20),
        tone = tone.takeIf { it in HomeThemeOptions.tones.map { o -> o.value } } ?: "inherit",
        fontScale = if (fontScale.isFinite()) fontScale.coerceIn(.9f, 1.1f) else 1f,
        borderWidthDp = if (borderWidthDp.isFinite()) borderWidthDp.coerceIn(0f, 1f) else .5f,
        accentRole = "primary", toolbarStyle = "pill-scroll",
    )
    companion object {
        internal fun parseOrNull(text: String?): HomeLayoutSpec? = runCatching {
            if (text.isNullOrBlank()) return null
            val j = JSONObject(text)
            require(j.optInt("schemaVersion", 1) in 1..2)
            HomeLayoutSpec(detail = HomeDetail.parse(j), id = j.optString("id", "layered-default"),
                heroStyle = j.optString("heroStyle", "portrait"),
                heroHeightDp = j.optInt("heroHeightDp", 224),
                filterStyle = j.optString("filterStyle", "compact"),
                cardStyle = j.optString("cardStyle", "posterGrid"),
                gridColumns = j.optInt("gridColumns", 3), radiusDp = j.optInt("radiusDp", 8),
                tone = j.optString("tone", "inherit"), fontScale = j.optDouble("fontScale", 1.0).toFloat(),
                borderWidthDp = j.optDouble("borderWidthDp", 0.0).toFloat()).normalized()
        }.getOrNull()
        fun parse(text: String): HomeLayoutSpec = parseOrNull(text) ?: HomeLayoutSpec()
        fun load(context: Context): HomeLayoutSpec = HomeThemeStore.get(context).state.value
    }
    fun toJson(): String {
        val s = normalized()
        return JSONObject().put("schemaVersion", 2).put("id", s.id).put("heroStyle", s.heroStyle)
            .put("heroHeightDp", s.heroHeightDp).put("accentRole", s.accentRole)
            .put("filterStyle", s.filterStyle).put("cardStyle", s.cardStyle).put("toolbarStyle", s.toolbarStyle)
            .put("gridColumns", s.gridColumns).put("radiusDp", s.radiusDp).put("tone", s.tone)
            .put("fontScale", s.fontScale.toDouble()).put("borderWidthDp", s.borderWidthDp.toDouble()).apply { if (s.detail.active) put("detail", s.detail.json()) }.toString()
    }
}

data class HomeThemeOption(val value: String, val label: String)
data class HomeThemePreset(val id: String, val title: String, val description: String, val layout: HomeLayoutSpec)

object HomeThemeOptions {
    val heroes = listOf(HomeThemeOption("none", "无轮播"), HomeThemeOption("cinema", "影院大图"),
        HomeThemeOption("banner", "单张大图"),
        HomeThemeOption("stacked", "三张叠层"), HomeThemeOption("portrait", "竖版叠层"), HomeThemeOption("flat", "平铺横滑"),
        HomeThemeOption("split", "图文并排"), HomeThemeOption("immersive", "沉浸通栏"), HomeThemeOption("deck", "倾斜叠层"))
    val cards = listOf(HomeThemeOption("posterGrid", "海报网格"), HomeThemeOption("landscape", "横向卡片"), HomeThemeOption("list", "信息列表"),
        HomeThemeOption("square", "方形封面"), HomeThemeOption("overlay", "图内片名"), HomeThemeOption("magazine", "杂志编排"))
    val filters = listOf(HomeThemeOption("compact", "紧凑"), HomeThemeOption("expanded", "展开"), HomeThemeOption("chips", "横滑标签"))
    val tones = listOf(HomeThemeOption("inherit", "跟随全局"), HomeThemeOption("white", "纯白"), HomeThemeOption("ice", "冰蓝"))
    // Getter avoids initialization cycles with HomeLayoutSpec.normalized().
    val presets: List<HomeThemePreset> get() = listOf(
        HomeThemePreset("layered-default", "蓝白叠层", "海报叠层 · 三列片目 · 紧凑分类", HomeLayoutSpec()),
        HomeThemePreset("cinema-banner", "横幅影院", "大图横幅 · 双列横卡 · 行内筛选", HomeLayoutSpec(
            id = "cinema-banner", heroStyle = "banner", cardStyle = "landscape", gridColumns = 2, filterStyle = "chips")),
        HomeThemePreset("clean-library", "清爽片库", "无轮播 · 三列海报 · 行内筛选", HomeLayoutSpec(
            id = "clean-library", heroStyle = "none", filterStyle = "expanded", radiusDp = 8, borderWidthDp = 0f)),
    )
}
