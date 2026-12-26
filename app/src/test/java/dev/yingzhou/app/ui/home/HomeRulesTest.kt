package dev.yingzhou.app.ui.home

import dev.yingzhou.app.data.MediaBadges
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.ui.NavTabs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeRulesTest {

    @Test
    fun `评分只用站点真实字段不编造`() {
        assertEquals(6.7, HomeRules.heroScore(Vod(vodScore = "6.7", vodDoubanScore = "7.1"))!!, 0.001)
        assertEquals(7.1, HomeRules.heroScore(Vod(vodDoubanScore = "7.1"))!!, 0.001)
        assertNull(HomeRules.heroScore(Vod()))
        assertNull(HomeRules.heroScore(Vod(vodScore = "0", vodDoubanScore = "暂无")))
        assertNull(HomeRules.heroScore(Vod(vodScore = "11")))
        assertEquals("豆瓣 7.1", HomeRules.doubanBadge(Vod(vodDoubanScore = "7.1")))
        assertNull(HomeRules.doubanBadge(Vod(vodScore = "6.7")))
    }

    @Test
    fun `Hero元信息与简介清理`() {
        val vod = Vod(vodYear = "2026", vodArea = "中国大陆", vodClass = "剧情 / 犯罪",
            typeName = "电影", vodContent = "<p>20世纪90年代的香港，&nbsp;打工仔铤而走险。</p>")
        assertEquals(listOf("2026", "中国大陆", "剧情 / 犯罪"), HomeRules.heroMeta(vod))
        assertEquals("20世纪90年代的香港， 打工仔铤而走险。", HomeRules.overview(vod))
        assertEquals("", HomeRules.overview(Vod()))
    }

    @Test
    fun `海报徽章评分画质集数均为真实文本`() {
        val vod = Vod(vodName = "空枪", vodRemarks = "更新至第8集", vodScore = "6.7",
            vodPlayFrom = "4K HDR")
        assertEquals(listOf("评分 6.7", "4K", "HDR", "更新至第8集"), HomeRules.posterBadges(vod))
        assertEquals("更新至第8集", HomeRules.episodeLabel(vod))
        assertEquals(listOf("Web"), MediaBadges.of("Movie.2024.WEB-DL"))
        assertEquals(listOf("Dolby"), MediaBadges.of("Movie Dolby"))
        assertTrue(HomeRules.posterBadges(Vod(vodName = "普通片")).isEmpty())
    }

    @Test
    fun `主视觉文字徽章全显真实有才显`() {
        val vod = Vod(vodName = "云初令", vodRemarks = "已完结 4K 中字",
            vodYear = "2026", vodArea = "中国大陆", typeName = "电视剧",
            vodDoubanScore = "8.2", vodContent = "<p>真实简介两行。</p>")
        assertEquals("已完结  ·  2026  ·  电视剧", HomeRules.heroStatusLine(vod))
        val badges = HomeRules.heroBadges(vod)
        assertTrue(badges.containsAll(listOf("豆瓣 8.2", "4K", "中字", "中国大陆", "完结")))
        assertEquals("真实简介两行。", HomeRules.heroSynopsis(vod))
        // 无数据不编造：状态/徽章/简介全空，UI 据此隐藏。
        assertEquals("", HomeRules.heroStatusLine(Vod()))
        assertTrue(HomeRules.heroBadges(Vod(vodName = "普通片")).isEmpty())
        assertEquals("", HomeRules.heroSynopsis(Vod(vodContent = "暂无简介")))
        // 参考视频层级：短片名大字 34，长片名逐档收小，竖版卡再收一档。
        assertEquals(38f, HomeRules.heroTitleSp("云初令"), 0.001f)
        assertEquals(30f, HomeRules.heroTitleSp("一二三四五六七八九十"), 0.001f)
        assertEquals(28f, HomeRules.heroTitleSp("云初令", compact = true), 0.001f)
    }

    @Test
    fun `站点胶囊副标优先明确画质`() {
        assertEquals("4K", HomeRules.siteCapsuleMeta("泡沫 4K", "唐门"))
        assertEquals("唐门", HomeRules.siteCapsuleMeta("泡沫", "唐门"))
        assertEquals("", HomeRules.siteCapsuleMeta("泡沫", ""))
    }

    @Test
    fun `派生板块华语热门优先且不足三部不成组`() {
        val list = listOf(
            Vod(vodId = "1", vodName = "甲", vodArea = "中国大陆", typeName = "电影"),
            Vod(vodId = "2", vodName = "乙", vodArea = "香港", typeName = "电影"),
            Vod(vodId = "3", vodName = "丙", vodArea = "台湾", typeName = "电视剧"),
            Vod(vodId = "4", vodName = "丁", vodArea = "美国", typeName = "电影"),
            Vod(vodId = "5", vodName = "戊", vodArea = "美国", typeName = "综艺"),
        )
        val sections = HomeRules.deriveSections(list)
        assertEquals("华语热门", sections.first().title)
        assertEquals(3, sections.first().items.size)
        assertTrue(sections.any { it.title == "电影" })
        assertTrue(sections.none { it.title == "综艺" })
        assertTrue(HomeRules.deriveSections(emptyList()).isEmpty())
    }

    @Test
    fun `Hero取材有图优先去重限量`() {
        val list = (1..10).map { Vod(vodId = "$it", vodName = "片$it") } +
            Vod(vodId = "x", vodName = "有大图", vodBackdrop = "https://img.example/b.jpg")
        val hero = HomeRules.heroItems(list)
        assertEquals(6, hero.size)
        assertEquals("有大图", hero.first().vodName)
    }

    @Test
    fun `底部导航隐藏规则首页设置常驻`() {
        assertEquals(listOf("home", "reading", "live", "music", "drama", "settings"),
            NavTabs.visible(emptySet()))
        assertEquals(listOf("home", "settings"),
            NavTabs.visible(setOf("reading", "live", "music", "drama")))
        assertEquals("home", NavTabs.resolveSelected("drama", setOf("drama")))
        assertEquals(setOf("reading"), NavTabs.parseHidden("reading,home,recommend"))
    }

    @Test
    fun `cinema为默认Hero且规格归一`() {
        val spec = HomeLayoutSpec().normalized()
        assertEquals("cinema", spec.heroStyle)
        assertEquals(400, spec.heroHeightDp)
        assertTrue(HomeThemeOptions.heroes.any { it.value == "cinema" })
        // 已有用户选择保留
        assertEquals("portrait", HomeLayoutSpec(heroStyle = "portrait").normalized().heroStyle)
    }

    private fun vod(id: String, name: String, remarks: String = "") =
        Vod(vodId = id, vodName = name, vodRemarks = remarks)

    @Test
    fun `分类分页空页连续两次收住且有新增清零`() {
        val first = listOf(vod("1", "甲"), vod("2", "乙"))
        var guard = CategoryPaging.firstPageGuard(first)
        // 第一页空页（源恒报有下一页）：留一页余地。
        var out = CategoryPaging.append(first, emptyList(), declaredHasNext = true, guard)
        assertTrue(out.additions.isEmpty()); assertTrue(out.hasMore)
        guard = out.guard
        // 第二页仍空：收住，不再空转。
        out = CategoryPaging.append(first, emptyList(), declaredHasNext = true, guard)
        assertFalse(out.hasMore)
        // 停滞后真有新增：清零并恢复翻页。
        out = CategoryPaging.append(first, listOf(vod("3", "丙")),
            declaredHasNext = true, out.guard)
        assertEquals(listOf("3"), out.additions.map { it.vodId })
        assertTrue(out.hasMore); assertEquals(0, out.guard.stallStreak)
        // 源声明无下一页：无条件停。
        out = CategoryPaging.append(first, listOf(vod("4", "丁")),
            declaredHasNext = false, out.guard)
        assertFalse(out.hasMore)
    }

    @Test
    fun `分类分页重复页收住含id换新`() {
        val first = listOf(vod("1", "甲", "更新至3集"), vod("2", "乙"))
        var guard = CategoryPaging.firstPageGuard(first)
        // id 相同整页重复：无新增。
        var out = CategoryPaging.append(first, first, declaredHasNext = true, guard)
        assertTrue(out.additions.isEmpty()); assertTrue(out.hasMore)
        guard = out.guard
        // id 被站点换新但标题/备注/年份同序：仍判重复页，条目不入列且收住。
        val renamed = listOf(vod("x1", "甲", "更新至3集"), vod("x2", "乙"))
        out = CategoryPaging.append(first, renamed, declaredHasNext = true, guard)
        assertTrue(out.additions.isEmpty()); assertFalse(out.hasMore)
        // 同名但备注不同（不同更新状态）不误判重复。
        val fresh = listOf(vod("9", "甲", "更新至9集"), vod("10", "乙"))
        out = CategoryPaging.append(first, fresh, declaredHasNext = true,
            CategoryPaging.firstPageGuard(first))
        assertEquals(listOf("9", "10"), out.additions.map { it.vodId })
        assertTrue(out.hasMore)
    }

    @Test
    fun `分类首屏空页计一次停滞`() {
        val guard = CategoryPaging.firstPageGuard(emptyList())
        assertEquals(1, guard.stallStreak)
        val out = CategoryPaging.append(emptyList(), emptyList(),
            declaredHasNext = true, guard)
        assertFalse(out.hasMore)
        // 首屏空、第二页有内容：正常恢复。
        val recovered = CategoryPaging.append(emptyList(), listOf(vod("1", "甲")),
            declaredHasNext = true, guard)
        assertTrue(recovered.hasMore); assertEquals(0, recovered.guard.stallStreak)
    }
}
