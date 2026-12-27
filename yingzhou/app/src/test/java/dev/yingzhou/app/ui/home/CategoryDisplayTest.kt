package dev.yingzhou.app.ui.home

import dev.yingzhou.app.themes.ThemeManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 分类显示批：设置偏好（几卡一行/动效档位/小显示/沉浸背景）与
 * 主题 detail（二级位置/布局/列数/配色/字号/小显示/沉浸背景）
 * 的纯规则裁决。渲染接线在 RefinedHomeScreen/VideoFilterPanel。
 * 本机无 JDK，未运行，随攒版打包跑全量。
 */
class CategoryDisplayTest {

    @Test fun `偏好往返与非法值归一`() {
        val prefs = CategoryDisplayPrefs(
            columnsPerRow = 4, motionTier = CategoryMotionTier.SUBTLE,
            showMiniCategories = false, immersiveBackdrop = false,
            filterDefaultExpanded = true)
        assertEquals(prefs, CategoryDisplayPrefs.parse(prefs.toJson()))
        // 非法列数回跟随主题、未知档位回灵动、坏 JSON 回默认。
        assertEquals(0, CategoryDisplayPrefs(columnsPerRow = 7).normalized().columnsPerRow)
        assertEquals(0, CategoryDisplayPrefs(columnsPerRow = 1).normalized().columnsPerRow)
        assertEquals(CategoryMotionTier.EXPRESSIVE, CategoryMotionTier.of("nope"))
        assertEquals(CategoryDisplayPrefs(), CategoryDisplayPrefs.parse("{bad"))
        assertEquals(CategoryDisplayPrefs(), CategoryDisplayPrefs.parse(null))
        assertTrue(CategoryDisplayPrefs(columnsPerRow = 2).statusLabel()
            .contains("分类 2 卡一行"))
        assertTrue(CategoryDisplayPrefs().statusLabel().contains("跟随主题列数"))
    }

    @Test fun `进分类列数设置真生效且卡形与宽屏优先`() {
        val spec = HomeLayoutSpec(gridColumns = 3)
        // 手机竖屏：用户指定压过主题。
        assertEquals(2, CategoryDisplayRules.columnsInCategory(
            spec, CategoryDisplayPrefs(columnsPerRow = 2), 360f))
        assertEquals(4, CategoryDisplayRules.columnsInCategory(
            spec, CategoryDisplayPrefs(columnsPerRow = 4), 412f))
        // 跟随主题走主题列数。
        assertEquals(3, CategoryDisplayRules.columnsInCategory(
            spec, CategoryDisplayPrefs(), 360f))
        // 宽屏不被手机档位砍小：主题宽屏列数更大时取大者。
        assertTrue(CategoryDisplayRules.columnsInCategory(
            spec, CategoryDisplayPrefs(columnsPerRow = 2), 800f) >= 4)
        // 列表恒一列、横卡手机最多两列（卡形定义优先于设置）。
        assertEquals(1, CategoryDisplayRules.columnsInCategory(
            HomeLayoutSpec(cardStyle = "list"),
            CategoryDisplayPrefs(columnsPerRow = 4), 360f))
        assertEquals(2, CategoryDisplayRules.columnsInCategory(
            HomeLayoutSpec(cardStyle = "landscape", gridColumns = 2),
            CategoryDisplayPrefs(columnsPerRow = 4), 360f))
    }

    @Test fun `动效档位与系统减少动画裁决`() {
        val expressive = CategoryDisplayRules.motionPlan(
            CategoryMotionTier.EXPRESSIVE, reducedMotion = false)
        assertTrue(expressive.enabled)
        assertEquals(0, expressive.delayMs(0))
        assertEquals(32, expressive.delayMs(1))
        // 错峰封顶：长列表尾部不越等越久。
        assertEquals(expressive.delayMs(10), expressive.delayMs(99))
        val subtle = CategoryDisplayRules.motionPlan(
            CategoryMotionTier.SUBTLE, reducedMotion = false)
        assertTrue(subtle.enabled)
        assertTrue(subtle.enterMs < expressive.enterMs)
        assertTrue(subtle.slideDp < expressive.slideDp)
        // 关档与系统减少动画恒无动效。
        assertFalse(CategoryDisplayRules.motionPlan(
            CategoryMotionTier.OFF, reducedMotion = false).enabled)
        assertFalse(CategoryDisplayRules.motionPlan(
            CategoryMotionTier.EXPRESSIVE, reducedMotion = true).enabled)
        assertEquals(0, CategoryMotionPlan.NONE.delayMs(5))
    }

    @Test fun `二级位置布局主题裁决与旧filterStyle兼容`() {
        // 未设置：位置轨下、布局行式（旧骨架零变化）。
        assertEquals("belowRail", CategoryDisplayRules.filterPlacement(HomeLayoutSpec()))
        assertEquals("rows", CategoryDisplayRules.filterLayout(HomeLayoutSpec()))
        // 2026-12-25 定稿：二级筛选恒小胶囊横滑，旧 expanded/chips/
        // grid/wrap 全部归一 rows，不再大字网格平铺。
        assertEquals("rows", CategoryDisplayRules.filterLayout(
            HomeLayoutSpec(filterStyle = "expanded")))
        assertEquals("rows", CategoryDisplayRules.filterLayout(
            HomeLayoutSpec(filterStyle = "chips")))
        // detail 显式布局压过旧 filterStyle。
        val explicit = HomeLayoutSpec(
            filterStyle = "chips",
            detail = HomeDetail().edit("filterLayout", "rows")
                .edit("filterPlacement", "button")
                .edit("filterColumns", 5.0))
        assertEquals("rows", CategoryDisplayRules.filterLayout(explicit))
        assertEquals("button", CategoryDisplayRules.filterPlacement(explicit))
        assertEquals(5, CategoryDisplayRules.filterColumns(explicit))
        assertEquals(4, CategoryDisplayRules.filterColumns(HomeLayoutSpec()))
    }

    @Test fun `分类小显示与沉浸背景开关裁决`() {
        assertTrue(CategoryDisplayPrefs().showMiniCategories)
        // 全部大分类网格紧凑不高：手机四列、宽屏六列，格高固定。
        assertEquals(4, HomeAllCategoriesRules.columns(390))
        assertEquals(6, HomeAllCategoriesRules.columns(800))
        assertTrue(HomeAllCategoriesRules.CELL_HEIGHT_DP in 44..52)
        assertTrue(HomeAllCategoriesRules.GRID_MAX_HEIGHT_DP <= 360)
        val spec = HomeLayoutSpec()
        assertTrue(CategoryDisplayRules.miniCategoriesShown(
            spec, CategoryDisplayPrefs(), immersiveHome = false, hasClasses = true))
        // 用户关、沉浸形态已有图块、无分类、主题 none：任一即不渲染。
        assertFalse(CategoryDisplayRules.miniCategoriesShown(
            spec, CategoryDisplayPrefs(showMiniCategories = false),
            immersiveHome = false, hasClasses = true))
        assertFalse(CategoryDisplayRules.miniCategoriesShown(
            spec, CategoryDisplayPrefs(), immersiveHome = true, hasClasses = true))
        assertFalse(CategoryDisplayRules.miniCategoriesShown(
            spec, CategoryDisplayPrefs(), immersiveHome = false, hasClasses = false))
        assertFalse(CategoryDisplayRules.miniCategoriesShown(
            HomeLayoutSpec(detail = HomeDetail().edit("tagMiniStyle", "none")),
            CategoryDisplayPrefs(), immersiveHome = false, hasClasses = true))
        // 沉浸背景：默认氛围图，用户总闸关或主题 none 即无。
        assertEquals("ambient", CategoryDisplayRules.backdropStyle(
            spec, CategoryDisplayPrefs()))
        assertEquals("none", CategoryDisplayRules.backdropStyle(
            spec, CategoryDisplayPrefs(immersiveBackdrop = false)))
        assertEquals("glow", CategoryDisplayRules.backdropStyle(
            HomeLayoutSpec(detail = HomeDetail().edit("backdropStyle", "glow")),
            CategoryDisplayPrefs()))
    }

    @Test fun `功能区右靠横滑按频率排加书阁独立键`() {
        // 2026-12-26 哥哥重排：筛选（有二级分类才显）/搜索/
        // 接口/书阁/历史/收藏/刷新/推送，书阁独立不进历史。
        assertEquals(8, HomeFunctionSheetRules.ROW_KEYS)
        assertEquals(
            listOf("筛选", "搜索", "接口", "书阁", "历史", "收藏", "刷新", "推送"),
            HomeFunctionSheetRules.rowActions(hasFilters = true).map { it.label })
        // 无二级分类：筛选键不显示，其余七键顺序不变。
        assertEquals(
            listOf("搜索", "接口", "书阁", "历史", "收藏", "刷新", "推送"),
            HomeFunctionSheetRules.rowActions(hasFilters = false).map { it.label })
        // 大部分往右边靠：条占宽上限八成（收小一档）；八键槽宽超条宽须横滑。
        assertTrue(HomeFunctionSheetRules.STRIP_WIDTH_FRACTION in 0.75f..0.85f)
        // 左侧当前源槽固定留位：功能条给源胶囊+间距让宽，
        // 键槽恒 48 不被源名挤小，窄屏少露一键靠横滑。
        assertEquals(104, HomeFunctionSheetRules.SOURCE_SLOT_DP)
        assertEquals(216, HomeFunctionSheetRules.stripWidthDp(328))
        assertEquals(246, HomeFunctionSheetRules.stripWidthDp(358))
        assertTrue(HomeFunctionSheetRules.stripWidthDp(358) +
            HomeFunctionSheetRules.SOURCE_SLOT_DP +
            HomeFunctionSheetRules.SOURCE_GAP_DP <= 358)
        assertEquals(0, HomeFunctionSheetRules.stripWidthDp(0))
        assertTrue(HomeFunctionSheetRules.KEY_SLOT_DP *
            HomeFunctionSheetRules.ROW_KEYS > 320)
        // 边缘渐隐：能滑才显，滑到头消失。
        assertFalse(HomeFunctionSheetRules.showStartFade(false))
        assertTrue(HomeFunctionSheetRules.showStartFade(true))
        assertTrue(HomeFunctionSheetRules.showEndFade(true))
        assertFalse(HomeFunctionSheetRules.showEndFade(false))
        // 书阁与历史是两个键，不合并；有维度时筛选在首位。
        val actions = HomeFunctionSheetRules.rowActions(hasFilters = true)
        assertTrue(HomeFunctionSheetRules.Action.PY_SHELF in actions)
        assertTrue(HomeFunctionSheetRules.Action.HISTORY in actions)
        assertTrue(HomeFunctionSheetRules.Action.FILTER in actions)
        // 筛选选中=有维度且二级展开；无维度键不摆、不可用。
        assertTrue(HomeFunctionSheetRules.filterSelected(true, true))
        assertFalse(HomeFunctionSheetRules.filterSelected(true, false))
        assertFalse(HomeFunctionSheetRules.filterSelected(false, true))
        assertTrue(HomeFunctionSheetRules.filterEnabled(true))
        assertFalse(HomeFunctionSheetRules.filterEnabled(false))
        // 图标语义对位统一线性集，不借滑杆/节点/书签凑数。
        assertEquals(
            listOf("funnel", "search", "grid", "bookshelf",
                "timer", "heart", "refresh", "push"),
            actions.map { it.icon })
        // 图标适配：全行同图标尺寸与键框，图标小于键框不挤压。
        assertTrue(HomeFunctionSheetRules.ICON_SIZE_DP in 16..18)
        assertTrue(HomeFunctionSheetRules.KEY_SLOT_DP >= 48)
        assertTrue(HomeFunctionSheetRules.KEY_TILE_DP in 36..40)
        assertTrue(HomeFunctionSheetRules.KEY_TILE_DP >
            HomeFunctionSheetRules.ICON_SIZE_DP)
        // 三点只开全部大分类网格（紧凑不高），分类显示默认固定：几卡跟随主题、
        // 动态灵动、分类小显示开（现有默认不改）。
        assertEquals(0, CategoryDisplayPrefs().columnsPerRow)
        assertEquals(CategoryMotionTier.EXPRESSIVE,
            CategoryDisplayPrefs().motionTier)
        assertTrue(CategoryDisplayPrefs().showMiniCategories)
    }

    @Test fun `进入批次只在切换窗口内播`() {
        val key = "CATEGORY|test-window|"
        assertTrue(CategoryDisplayRules.shouldAnimateEnter(key, 10_000L))
        assertTrue(CategoryDisplayRules.shouldAnimateEnter(key, 11_000L))
        // 窗口外同批次不重播（详情返回）；切新分类重新播。
        assertFalse(CategoryDisplayRules.shouldAnimateEnter(key, 20_000L))
        assertTrue(CategoryDisplayRules.shouldAnimateEnter(key + "2", 20_100L))
    }

    @Test fun `已选筛选计数空值不算`() {
        assertEquals(0, CategoryDisplayRules.activeFilterCount(emptyMap()))
        assertEquals(1, CategoryDisplayRules.activeFilterCount(
            mapOf("area" to "大陆", "year" to "")))
        assertEquals(2, CategoryDisplayRules.activeFilterCount(
            mapOf("area" to "大陆", "year" to "2024")))
    }

    @Test fun `主题文件可改二级位置布局颜色字号并严格校验`() {
        val manifest = ThemeManifest.parse(
            """{"format":"yingzhou.theme","schemaVersion":1,
                "id":"yingzhou.category-test","name":"分类测试",
                "version":"1.0.0","minAppVersion":"0.16.39",
                "home":{"schemaVersion":2,"id":"custom",
                "detail":{"filterPlacement":"button","filterLayout":"grid",
                "filterColumns":3,"filterGapDp":10,"filterSp":15,
                "filterLabelSp":12,"filterRadiusDp":20,
                "filterFill":"#152335","filterInk":"#FFFFFF",
                "filterActiveFill":"#FF965C","filterActiveInk":"#152335",
                "filterStroke":"#4563C2","tagMiniStyle":"chips",
                "tagMiniHeightDp":56,"tagMiniSp":13,
                "backdropStyle":"glow","backdropOpacity":0.4}}}"""
                .toByteArray(Charsets.UTF_8))
        val home = manifest.home
        assertEquals("button", CategoryDisplayRules.filterPlacement(home))
        assertEquals("rows", CategoryDisplayRules.filterLayout(home))
        assertEquals(3, CategoryDisplayRules.filterColumns(home))
        assertEquals(15f, home.detail.n("filterSp"), 0.001f)
        assertEquals("#FF965C", home.detail.s("filterActiveFill"))
        assertEquals("chips", home.detail.s("tagMiniStyle"))
        assertEquals("glow", CategoryDisplayRules.backdropStyle(
            home, CategoryDisplayPrefs()))
        // 非法位置/布局/颜色被主题校验拒绝，不静默降级。
        assertThemeRejected("filterPlacement", "\"sideways\"")
        assertThemeRejected("filterLayout", "\"waterfall\"")
        assertThemeRejected("filterActiveFill", "\"red\"")
        assertThemeRejected("backdropStyle", "\"video\"")
        assertThemeRejected("filterColumns", "9")
    }

    private fun assertThemeRejected(key: String, valueJson: String) {
        try {
            ThemeManifest.parse(
                """{"format":"yingzhou.theme","schemaVersion":1,
                    "id":"yingzhou.category-bad","name":"坏主题",
                    "version":"1.0.0","minAppVersion":"0.16.39",
                    "home":{"schemaVersion":2,"id":"custom",
                    "detail":{"$key":$valueJson}}}"""
                    .toByteArray(Charsets.UTF_8))
            fail("应拒绝 $key=$valueJson")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().isNotBlank())
        }
    }

    @Test fun `布局往返不丢分类字段且预设带示范`() {
        val spec = HomeLayoutSpec(detail = HomeDetail()
            .edit("filterPlacement", "aboveRail")
            .edit("tagMiniStyle", "tiles")
            .edit("backdropOpacity", 0.2))
        val restored = HomeLayoutSpec.parseOrNull(spec.toJson())!!
        assertEquals("aboveRail", CategoryDisplayRules.filterPlacement(restored))
        assertEquals("tiles", restored.detail.s("tagMiniStyle"))
        assertEquals(0.2f, restored.detail.n("backdropOpacity"), 0.001f)
        val byId = HomeThemeOptions.presets.associateBy { it.id }
        assertEquals("button", CategoryDisplayRules.filterPlacement(
            byId.getValue("immersive-home").layout))
        assertEquals("rows", CategoryDisplayRules.filterLayout(
            byId.getValue("carousel-trio").layout))
    }
}

class CategoryFilterWiringTest {
    @org.junit.Test fun `有二级分类进分类默认展开不用二次点击`() {
        // 2026-12-26 哥哥定：默认展开；无二级不显示由 hasFilters 门控。
        org.junit.Assert.assertTrue(CategoryDisplayRules
            .filtersVisibleOnEnterCategory(CategoryDisplayPrefs()))
        org.junit.Assert.assertTrue(CategoryDisplayRules
            .filtersVisibleOnEnterCategory(
                CategoryDisplayPrefs(filterDefaultExpanded = true)))
    }

    @org.junit.Test fun `筛选展开区最多露三个二级分类行更多内滑`() {
        // 2026-12-26 哥哥定：展开显示最多三个二级分类，多的区内下滑。
        org.junit.Assert.assertEquals(3, FILTER_VISIBLE_ROWS)
        org.junit.Assert.assertEquals(0f, filterViewportHeight(0, 48f), 0.001f)
        org.junit.Assert.assertEquals(96f, filterViewportHeight(2, 48f), 0.001f)
        org.junit.Assert.assertEquals(144f, filterViewportHeight(3, 48f), 0.001f)
        // 四个以上维度视口不再长高，靠展开区内下滑看其余维度。
        org.junit.Assert.assertEquals(144f, filterViewportHeight(6, 48f), 0.001f)
        // 行高随字号放大时仍是整三行，不露半行。
        org.junit.Assert.assertEquals(162f, filterViewportHeight(5, 54f), 0.001f)
    }

    @org.junit.Test fun `筛选按键摘要报维度与已选数`() {
        org.junit.Assert.assertEquals("地区 · 年代",
            CategoryDisplayRules.filterButtonSummary(
                listOf("地区", "年代", "地区"), emptyMap()))
        org.junit.Assert.assertEquals("已选 1 项筛选",
            CategoryDisplayRules.filterButtonSummary(
                listOf("地区"), mapOf("area" to "内地", "year" to "")))
        org.junit.Assert.assertTrue(CategoryDisplayRules
            .filterButtonSummary(emptyList(), emptyMap()).isNotBlank())
    }
}
