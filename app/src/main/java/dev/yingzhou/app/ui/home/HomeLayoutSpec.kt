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
    /**
     * 首页形态（主题可定，重置施工路C）：classic=现有货架骨架（旧主题
     * 缺字段即此值，渲染零变化）；immersive=沉浸大图首页（全屏背景
     * 大图+标题/徽章/简介/指示点，下接历史观看、全部分类、三列卡片）；
     * carousel=两侧露边轮播+三列卡片（蓝天白云/轮播三列一类主题）。
     * 白名单见 [HomeFormRules.FORMS]，未知值在 normalized 回落 classic，
     * 主题文件路径由 ThemeManifest 严格校验直接拒绝未知值。
     */
    val homeForm: String = HomeFormRules.CLASSIC,
    /** 沉浸形态是否显示历史观看区（仅 immersive 生效；classic 恒不显，守删继续观看口径）。 */
    val homeShowHistory: Boolean = true,
    /** 沉浸形态是否显示全部分类区（仅 immersive 生效）。 */
    val homeShowCategories: Boolean = true,
) {
    val isImmersiveHome: Boolean get() = homeForm == HomeFormRules.IMMERSIVE
    val isCarouselHome: Boolean get() = homeForm == HomeFormRules.CAROUSEL

    val effectiveColumns: Int get() = when (cardStyle) {
        "list" -> 1
        "landscape" -> gridColumns.coerceIn(1, 2)
        else -> gridColumns.coerceIn(2, 4)
    }

    /**
     * 普通海报对齐预览 2:2.72。
     * 只有明确设置 coverRatio 时才覆盖各卡片样式的自然比例。
     */
    internal val coverAspectRatio: Float
        get() {
            val naturalRatio = when (cardStyle) {
                "square" -> 1f
                "landscape" -> 16f / 9f
                else -> 0.735f
            }
            return detail.n("coverRatio", naturalRatio)
                .coerceIn(.55f, 2f)
        }

    /**
     * 使用实际布局视口计算，适配分屏、折叠屏及平板窗口。
     * 不读取设备物理屏幕宽度，避免嵌套布局错误套用宽屏列数。
     */
    internal fun columnsForViewport(widthDp: Float): Int {
        // 沉浸/轮播形态的定义含「卡片三列」：手机竖屏恒 3 列，不随
        // 主题 gridColumns 漂移；宽屏仍走下方 wideColumns 增列。
        if (homeForm != HomeFormRules.CLASSIC && widthDp.isFinite() &&
            widthDp in 1f..599f) return 3
        if (cardStyle == "list") return 1
        if (!widthDp.isFinite() || widthDp <= 0f) return effectiveColumns

        val inset = detail.n("pageInsetDp")
        val gap = detail.n("columnGapDp")
        val available = (widthDp - inset * 2f).coerceAtLeast(1f)
        val wide = widthDp >= 600f
        // 优化55：宽屏逐档增列（≥960 在主题 wideColumns 上 +1、
        // ≥1280 +2，上限 8），横卡宽屏也可到 3 列；旧版宽屏恒
        // wideColumns/横卡恒 ≤2 列，平板上卡被拉到近 200dp 宽。
        val requested = when {
            cardStyle == "landscape" ->
                if (widthDp >= 960f) 3 else effectiveColumns
            wide -> (detail.n("wideColumns").toInt().coerceIn(3, 8) + when {
                widthDp >= 1280f -> 2
                widthDp >= 960f -> 1
                else -> 0
            }).coerceAtMost(8)
            else -> effectiveColumns
        }

        val minimumCardWidth = when {
            cardStyle == "landscape" -> if (wide) 200f else 142f
            // 手机竖屏下限 72：此前海报 96/方形 92/杂志 100 时，
            // 360–430dp 手机选 4 列 fitting 恒算出 3，4 列等于假选择；
            // 72 时 360dp 四列卡宽约 75dp 真生效，2/3 列不受影响。
            cardStyle == "square" -> if (wide) 92f else 72f
            cardStyle == "magazine" -> if (wide) 100f else 72f
            // 宽屏海报下限抬到 108：600dp 横屏 4 列而非挤 5 列小卡。
            wide -> 108f
            else -> 72f
        }
        val fitting = ((available + gap) / (minimumCardWidth + gap))
            .toInt()
            .coerceAtLeast(1)

        return minOf(requested, fitting).coerceAtLeast(1)
    }

    fun normalized(): HomeLayoutSpec = copy(
        schemaVersion = 2,
        id = id.takeIf { it in HomeThemeOptions.presets.map { p -> p.id } || it == "custom" } ?: "custom",
        homeForm = HomeFormRules.normalize(homeForm),
        // 轮播形态必须真有露边轮播：无轮播/影院通栏与形态定义冲突，
        // 归一为沉浸通栏（StudioHero 按 heroWidth 露边）；其余轮播样式
        // （竖版/叠层/牌组等）本就露边，保留主题作者选择。
        heroStyle = (when (heroStyle) { "coverflow" -> "portrait"; else -> heroStyle }
            .takeIf { it in HomeThemeOptions.heroes.map { o -> o.value } } ?: "cinema")
            .let { style ->
                if (HomeFormRules.normalize(homeForm) == HomeFormRules.CAROUSEL &&
                    style in setOf("none", "cinema")) "immersive" else style
            },
        filterStyle = when (filterStyle) { "rounded-rows" -> "compact"; else -> filterStyle }
            .takeIf { it in HomeThemeOptions.filters.map { o -> o.value } } ?: "compact",
        // 非 classic 形态定义含三列海报卡：列表/横卡与三列冲突，归一
        // 为海报网格；方形/覆字/杂志仍可三列，保留。
        cardStyle = (when (cardStyle) { "poster" -> "posterGrid"; else -> cardStyle }
            .takeIf { it in HomeThemeOptions.cards.map { o -> o.value } } ?: "posterGrid")
            .let { style ->
                if (HomeFormRules.normalize(homeForm) != HomeFormRules.CLASSIC &&
                    style in setOf("list", "landscape")) "posterGrid" else style
            },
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
            // 缺字段回退新默认（cinema/400）：旧回退 portrait/224 会让存量
            // 布局永远触发不了新首页骨架（审计机制 3）。显式写了值的
            // 存量布局由 HomeThemeStore 一次性迁移判定，不在此处改写——
            // 主题文件经此解析，主题作者的显式 portrait 必须原样保留。
            HomeLayoutSpec(detail = HomeDetail.parse(j), id = j.optString("id", "layered-default"),
                heroStyle = j.optString("heroStyle", "cinema"),
                heroHeightDp = j.optInt("heroHeightDp", 400),
                filterStyle = j.optString("filterStyle", "compact"),
                cardStyle = j.optString("cardStyle", "posterGrid"),
                gridColumns = j.optInt("gridColumns", 3), radiusDp = j.optInt("radiusDp", 8),
                tone = j.optString("tone", "inherit"), fontScale = j.optDouble("fontScale", 1.0).toFloat(),
                borderWidthDp = j.optDouble("borderWidthDp", 0.0).toFloat(),
                // 旧主题/存量布局无 homeForm 等字段：缺省 classic+双区开，
                // 与扩展前渲染完全一致（旧主题兼容默认）。
                homeForm = j.optString("homeForm", HomeFormRules.CLASSIC),
                homeShowHistory = j.optBoolean("homeShowHistory", true),
                homeShowCategories = j.optBoolean("homeShowCategories", true)).normalized()
        }.getOrNull()
        fun parse(text: String): HomeLayoutSpec = parseOrNull(text) ?: HomeLayoutSpec()
        fun load(context: Context): HomeLayoutSpec = HomeThemeStore.get(context).state.value

        /**
         * 存量布局一次性迁移判定（纯函数）：旧出厂默认对 portrait/224
         * 迁到新默认 cinema/400，其余原样返回。
         *
         * 为什么只认这一对：旧版只要存过布局（哪怕从没打开过布局设置，
         * Store 初始化就会落盘），JSON 里 heroStyle/heroHeightDp 都是
         * 显式值，与用户亲手选的 portrait 分不开。portrait 且高度恰为
         * 旧默认 224 是「没动过」的最佳代理信号；改过高度、选过其他
         * 轮播（含无轮播 none）、调过列数圆角等显式设置全部保留，
         * 只换轮播形态与高度。亲手选了 portrait+224 的用户会被迁一次，
         * 迁移后在首页布局设置里重选即永久保留（Store 标记防二次迁移）。
         * 不升 schemaVersion、不加 JSON 字段：布局 JSON 会被主题导出
         * 嵌入清单并按字段白名单+schemaVersion=2 严格校验，加字段或
         * 升版本会让导出的主题自己导入不回来。
         */
        internal fun migrateLegacyDefault(spec: HomeLayoutSpec): HomeLayoutSpec =
            if (spec.heroStyle == "portrait" && spec.heroHeightDp == LEGACY_HERO_HEIGHT_DP) {
                spec.copy(heroStyle = "cinema", heroHeightDp = 400)
            } else spec

        /** 旧出厂轮播高度；与 portrait 组成旧默认对，见 [migrateLegacyDefault]。 */
        internal const val LEGACY_HERO_HEIGHT_DP = 224
    }
    fun toJson(): String {
        val s = normalized()
        return JSONObject().put("schemaVersion", 2).put("id", s.id).put("heroStyle", s.heroStyle)
            .put("heroHeightDp", s.heroHeightDp).put("accentRole", s.accentRole)
            .put("filterStyle", s.filterStyle).put("cardStyle", s.cardStyle).put("toolbarStyle", s.toolbarStyle)
            .put("gridColumns", s.gridColumns).put("radiusDp", s.radiusDp).put("tone", s.tone)
            .put("fontScale", s.fontScale.toDouble()).put("borderWidthDp", s.borderWidthDp.toDouble())
            .apply {
                // 形态字段只在非默认时落盘：classic 导出与扩展前逐字
                // 同构，旧版本 App 仍能导入 classic 主题；非默认形态
                // 由导出方抬 minAppVersion（ThemeDraft/ThemeLibrary）。
                if (s.homeForm != HomeFormRules.CLASSIC) put("homeForm", s.homeForm)
                if (!s.homeShowHistory) put("homeShowHistory", false)
                if (!s.homeShowCategories) put("homeShowCategories", false)
                if (s.detail.active) put("detail", s.detail.json())
            }.toString()
    }
}

data class HomeThemeOption(val value: String, val label: String)
data class HomeThemePreset(val id: String, val title: String, val description: String, val layout: HomeLayoutSpec)

/**
 * 首页形态规则（纯逻辑，可单测）：白名单、沉浸大图高度、露边轮播
 * 有效规格。形态只决定首页骨架（区块顺序与列数），不碰数据源、
 * 分类 id、分页与播放链路。
 */
object HomeFormRules {
    const val CLASSIC = "classic"
    const val IMMERSIVE = "immersive"
    const val CAROUSEL = "carousel"
    val FORMS: Set<String> = setOf(CLASSIC, IMMERSIVE, CAROUSEL)

    /** 未知/空形态回落 classic（存量布局容错；主题文件走严格校验）。 */
    fun normalize(raw: String?): String = raw?.trim()?.takeIf { it in FORMS } ?: CLASSIC

    /**
     * 沉浸大图高度：预览口径约占屏高 63%（主界面预览-20261224 的
     * .hero{height:63%;min-height:470px}），钳制 360–680dp 且不超
     * 屏高 85%，保证大图下历史/分类标题首屏可达、横屏不整屏只剩图。
     */
    fun immersiveHeroHeightDp(screenHeightDp: Int): Int {
        if (screenHeightDp <= 0) return 520
        val target = screenHeightDp * 63 / 100
        val cap = minOf(680, (screenHeightDp * 85 / 100).coerceAtLeast(360))
        return target.coerceIn(360, cap)
    }

    /**
     * 轮播形态有效规格：主题没写 heroWidth 时补 0.82（蓝天白云包
     * 同值），两侧各露约 9% 前后片目；主题写了就尊重其值。只补
     * 缺省，不改写用户布局本身（渲染时派生）。
     */
    fun carouselSpec(spec: HomeLayoutSpec): HomeLayoutSpec {
        val base = spec.normalized()
        if (base.detail.has("heroWidth")) return base
        // 只沉浸通栏缺省满宽需要补 0.82 露边；倾斜叠层/竖版/三张
        // 叠层自带宽度（deck 0.64 等），补 0.82 会把形态撑变形
        // （青瓷夜话/森野电台 deck 此前被撑宽）。
        if (base.heroStyle != "immersive") return base
        return base.copy(detail = base.detail.edit("heroWidth", 0.82))
    }
}

object HomeThemeOptions {
    val forms = listOf(HomeThemeOption(HomeFormRules.CLASSIC, "经典货架"),
        HomeThemeOption(HomeFormRules.IMMERSIVE, "沉浸大图"),
        HomeThemeOption(HomeFormRules.CAROUSEL, "轮播三列"))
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
        HomeThemePreset("layered-default", "影院主打", "大图主打 · 三列片目 · 紧凑分类", HomeLayoutSpec()),
        HomeThemePreset("cinema-banner", "横幅影院", "大图横幅 · 双列横卡 · 行内筛选", HomeLayoutSpec(
            id = "cinema-banner", heroStyle = "banner", cardStyle = "landscape", gridColumns = 2, filterStyle = "chips")),
        HomeThemePreset("clean-library", "清爽片库", "无轮播 · 三列海报 · 行内筛选", HomeLayoutSpec(
            id = "clean-library", heroStyle = "none", filterStyle = "expanded", radiusDp = 8, borderWidthDp = 0f)),
        HomeThemePreset("immersive-home", "沉浸大图", "全屏大图 · 历史观看 · 全部分类 · 三列卡片", HomeLayoutSpec(
            id = "immersive-home", heroStyle = "immersive", heroHeightDp = 520,
            filterStyle = "chips", gridColumns = 3, radiusDp = 16,
            homeForm = HomeFormRules.IMMERSIVE,
            // 整页沉浸+二级筛选按键：进分类氛围背景延续、筛选收进按键。
            detail = HomeDetail().edit("backdropStyle", "ambient")
                .edit("backdropOpacity", 0.34)
                .edit("filterPlacement", "button")
                .edit("filterLayout", "rows"))),
        HomeThemePreset("carousel-trio", "轮播三列", "两侧露边轮播 · 三列海报 · 简介两行", HomeLayoutSpec(
            id = "carousel-trio", heroStyle = "immersive", heroHeightDp = 340,
            filterStyle = "chips", gridColumns = 3, radiusDp = 16,
            homeForm = HomeFormRules.CAROUSEL,
            detail = HomeDetail().edit("heroWidth", 0.82).edit("indicator", "dots")
                .edit("tagMiniStyle", "tiles")
                .edit("filterLayout", "rows"))),
    )
}
