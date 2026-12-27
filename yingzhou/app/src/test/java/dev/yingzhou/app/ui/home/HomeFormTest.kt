package dev.yingzhou.app.ui.home

import dev.yingzhou.app.data.LibraryStore
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.data.VodClass
import dev.yingzhou.app.themes.ThemeDraft
import dev.yingzhou.app.themes.ThemeManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 首页形态（重置施工路C）：主题 homeForm 等字段白名单校验、旧主题
 * 兼容默认 classic、沉浸/轮播形态规则与三列保证。
 * 本机无 JDK，未运行，随攒版打包跑全量。
 */
class HomeFormTest {

    private fun themeJson(home: String): ByteArray =
        """{"format":"yingzhou.theme","schemaVersion":1,"id":"yingzhou.form-test",
            "name":"形态测试","version":"1.0.0","minAppVersion":"0.16.39",
            "home":$home}""".trimIndent().toByteArray(Charsets.UTF_8)

    @Test fun `旧主题无homeForm兼容默认classic`() {
        // 蓝天白云包同构：heroStyle=immersive+三列+heroWidth 露边，
        // 无 homeForm 时形态 classic，渲染与扩展前一致不被改骨架。
        val manifest = ThemeManifest.parse(themeJson(
            """{"schemaVersion":2,"id":"custom","heroStyle":"immersive",
                "heroHeightDp":330,"cardStyle":"posterGrid","gridColumns":3,
                "detail":{"heroWidth":0.82,"indicator":"bar"}}"""))
        assertEquals(HomeFormRules.CLASSIC, manifest.home.homeForm)
        assertTrue(manifest.home.homeShowHistory)
        assertTrue(manifest.home.homeShowCategories)
        assertEquals("immersive", manifest.home.heroStyle)
        assertEquals(3, manifest.home.gridColumns)
    }

    @Test fun `沉浸与轮播形态及开关进清单`() {
        val immersive = ThemeManifest.parse(themeJson(
            """{"schemaVersion":2,"id":"custom","homeForm":"immersive",
                "homeShowHistory":false}"""))
        assertEquals(HomeFormRules.IMMERSIVE, immersive.home.homeForm)
        assertFalse(immersive.home.homeShowHistory)
        assertTrue(immersive.home.homeShowCategories)

        val carousel = ThemeManifest.parse(themeJson(
            """{"schemaVersion":2,"id":"carousel-trio","homeForm":"carousel",
                "homeShowCategories":false}"""))
        assertEquals(HomeFormRules.CAROUSEL, carousel.home.homeForm)
        assertFalse(carousel.home.homeShowCategories)
    }

    @Test fun `未知形态与非布尔开关被白名单拒绝`() {
        assertRejected(themeJson("""{"schemaVersion":2,"homeForm":"waterfall"}"""), "首页形态")
        assertRejected(themeJson("""{"schemaVersion":2,"homeForm":3}"""), "homeForm")
        assertRejected(themeJson(
            """{"schemaVersion":2,"homeForm":"immersive","homeShowHistory":"yes"}"""),
            "homeShowHistory")
        assertRejected(themeJson("""{"schemaVersion":2,"homeSections":[]}"""), "未支持的字段")
    }

    private fun assertRejected(bytes: ByteArray, messagePart: String) {
        try {
            ThemeManifest.parse(bytes)
            fail("应拒绝：$messagePart")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains(messagePart))
        }
    }

    @Test fun `存量布局缺字段与未知形态回落classic`() {
        val missing = HomeLayoutSpec.parseOrNull("""{"schemaVersion":2,"id":"custom"}""")!!
        assertEquals(HomeFormRules.CLASSIC, missing.homeForm)
        val unknown = HomeLayoutSpec.parseOrNull(
            """{"schemaVersion":2,"homeForm":"nope","homeShowHistory":false}""")!!
        assertEquals(HomeFormRules.CLASSIC, unknown.homeForm)
        assertFalse(unknown.homeShowHistory)
    }

    @Test fun `形态归一保证轮播与三列卡`() {
        val carousel = HomeLayoutSpec(
            homeForm = "carousel", heroStyle = "none", cardStyle = "list",
        ).normalized()
        assertEquals("immersive", carousel.heroStyle)
        assertEquals("posterGrid", carousel.cardStyle)

        val immersive = HomeLayoutSpec(
            homeForm = "immersive", cardStyle = "landscape",
        ).normalized()
        assertEquals("posterGrid", immersive.cardStyle)
        // 方形卡仍可三列，保留主题作者选择。
        assertEquals("square", HomeLayoutSpec(
            homeForm = "immersive", cardStyle = "square").normalized().cardStyle)
        // classic 不受形态归一影响。
        val classic = HomeLayoutSpec(heroStyle = "none", cardStyle = "list").normalized()
        assertEquals("none", classic.heroStyle)
        assertEquals("list", classic.cardStyle)
    }

    @Test fun `非classic手机恒三列宽屏增列`() {
        assertEquals(3, HomeLayoutSpec(
            homeForm = "immersive", gridColumns = 2).columnsForViewport(360f))
        assertEquals(3, HomeLayoutSpec(
            homeForm = "carousel", gridColumns = 4).columnsForViewport(412f))
        assertEquals(2, HomeLayoutSpec(gridColumns = 2).columnsForViewport(360f))
        assertEquals(5, HomeLayoutSpec(
            homeForm = "immersive").columnsForViewport(800f))
    }

    @Test fun `形态字段只在非默认时落盘且往返不丢`() {
        val classicJson = HomeLayoutSpec().toJson()
        assertFalse(classicJson.contains("homeForm"))
        assertFalse(classicJson.contains("homeShowHistory"))

        val spec = HomeLayoutSpec(
            homeForm = "immersive", homeShowCategories = false)
        val restored = HomeLayoutSpec.parseOrNull(spec.toJson())!!
        assertEquals("immersive", restored.homeForm)
        assertTrue(restored.homeShowHistory)
        assertFalse(restored.homeShowCategories)
    }

    @Test fun `沉浸大图高度按屏高63钳制`() {
        assertEquals(531, HomeFormRules.immersiveHeroHeightDp(844))
        assertEquals(441, HomeFormRules.immersiveHeroHeightDp(700))
        assertEquals(680, HomeFormRules.immersiveHeroHeightDp(1280))
        assertEquals(360, HomeFormRules.immersiveHeroHeightDp(400))
        assertEquals(520, HomeFormRules.immersiveHeroHeightDp(0))
    }

    @Test fun `轮播形态缺省补露边宽度且尊重显式值`() {
        val filled = HomeFormRules.carouselSpec(HomeLayoutSpec(homeForm = "carousel"))
        assertEquals(0.82f, filled.detail.n("heroWidth"), 0.001f)
        val explicit = HomeFormRules.carouselSpec(HomeLayoutSpec(
            homeForm = "carousel",
            detail = HomeDetail().edit("heroWidth", 0.9)))
        assertEquals(0.9f, explicit.detail.n("heroWidth"), 0.001f)
        // 倾斜叠层自带 0.64 宽度，不补 0.82 撑变形（青瓷/森野 deck）。
        val deck = HomeFormRules.carouselSpec(HomeLayoutSpec(
            homeForm = "carousel", heroStyle = "deck"))
        assertFalse(deck.detail.has("heroWidth"))
    }

    @Test fun `形态预设齐全且id不被归一吞掉`() {
        val byId = HomeThemeOptions.presets.associateBy { it.id }
        assertEquals("immersive", byId.getValue("immersive-home").layout.homeForm)
        assertEquals("carousel", byId.getValue("carousel-trio").layout.homeForm)
        assertEquals("immersive-home", byId.getValue("immersive-home").layout.normalized().id)
        assertEquals("carousel-trio", byId.getValue("carousel-trio").layout.normalized().id)
        assertEquals(
            listOf("classic", "immersive", "carousel"),
            HomeThemeOptions.forms.map { it.value })
    }

    @Test fun `主题草稿形态往返且抬最低版本`() {
        val draft = ThemeDraft(homeForm = "immersive", homeShowHistory = false)
        val manifest = ThemeManifest.parse(draft.toJson().toByteArray(Charsets.UTF_8))
        assertEquals("immersive", manifest.home.homeForm)
        assertFalse(manifest.home.homeShowHistory)
        assertTrue(draft.toJson().contains(dev.yingzhou.app.BuildConfig.VERSION_NAME))

        val back = ThemeDraft.fromManifest(manifest)
        assertEquals("immersive", back.homeForm)
        assertFalse(back.homeShowHistory)

        val classic = ThemeDraft()
        assertFalse(classic.toJson().contains("homeForm"))
        assertTrue(classic.toJson().contains("0.11.0"))
    }

    @Test fun `沉浸徽章只用真实字段`() {
        val vod = Vod(
            vodName = "庆余年 4K", vodScore = "8.7", vodDoubanScore = "8.1",
            vodRemarks = "更新至第3集")
        // 徽章全显新口径：豆瓣分与站内分都有都显（站内分写「评分 x」），
        // 规格与集数真实识别全出，按分组序排；无数据仍为空、不编造。
        assertEquals(listOf("豆瓣 8.1", "评分 8.7", "4K", "更新至第3集"),
            ImmersiveHomeRules.badges(vod))
        assertTrue(ImmersiveHomeRules.badges(Vod(vodName = "无分片")).isEmpty())
    }

    @Test fun `历史文案与进度不编造`() {
        val watching = LibraryStore.HistoryEntry(
            vodName = "甲", episodeName = "第3集",
            positionMs = 600_000, durationMs = 2_400_000)
        assertEquals(25, ImmersiveHomeRules.historyPercent(watching))
        assertEquals("还剩 30 分钟", ImmersiveHomeRules.historyMeta(watching))

        val unknown = LibraryStore.HistoryEntry(
            vodName = "乙", episodeName = "第1集", positionMs = 60_000)
        assertNull(ImmersiveHomeRules.historyPercent(unknown))
        assertEquals("第1集", ImmersiveHomeRules.historyMeta(unknown))
    }

    @Test fun `分类图块取图优先同分类货架`() {
        val classes = listOf(VodClass("1", "电影"), VodClass("2", "剧集"))
        val sections = listOf(HomeSection("1", "电影",
            listOf(Vod(vodName = "甲", vodPic = "a.jpg", vodBackdrop = "a-wide.jpg"))))
        val content = listOf(
            Vod(vodName = "乙", typeName = "剧集", vodPic = "b.jpg"),
            Vod(vodName = "丙", typeName = "电影", vodPic = "c.jpg"))
        val art = ImmersiveHomeRules.categoryArt(classes, sections, content)
        assertEquals("a-wide.jpg", art["1"])
        assertEquals("b.jpg", art["2"])
    }

    @Test fun `分类拼贴最多四张不同海报不拿无关图充数`() {
        val classes = listOf(VodClass("1", "电影"), VodClass("2", "剧集"), VodClass("3", "综艺"))
        val sections = listOf(HomeSection("1", "电影", listOf(
            Vod(vodName = "甲", vodPic = "a.jpg"),
            Vod(vodName = "乙", vodPic = "b.jpg"),
            Vod(vodName = "丙", vodPic = "a.jpg"),
            Vod(vodName = "丁", vodPic = "d.jpg"),
            Vod(vodName = "戊", vodPic = "e.jpg"),
            Vod(vodName = "己", vodPic = "f.jpg"),
        )))
        val content = listOf(Vod(vodName = "庚", typeName = "剧集", vodPic = "g.jpg"))
        val arts = ImmersiveHomeRules.categoryArts(classes, sections, content)
        assertEquals(listOf("a.jpg", "b.jpg", "d.jpg", "e.jpg"), arts["1"])
        assertEquals(listOf("g.jpg"), arts["2"])
        assertEquals(emptyList<String>(), arts["3"])
    }

    @Test fun `海报卡集数小字认正片与全集数`() {
        assertEquals("正片", HomeRules.episodeLabel(Vod(vodName = "甲", vodRemarks = "正片")))
        assertEquals("全40集", HomeRules.episodeLabel(Vod(vodName = "乙", vodRemarks = "全40集")))
        assertEquals("", HomeRules.episodeLabel(Vod(vodName = "丙", vodRemarks = "HD")))
    }
}
