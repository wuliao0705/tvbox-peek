package dev.yingzhou.app.ui.home

import dev.yingzhou.app.data.MediaBadges
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.ui.NavTabs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
        assertEquals(listOf("6.7分", "4K", "HDR"), HomeRules.posterBadges(vod))
        assertEquals("更新至第8集", HomeRules.episodeLabel(vod))
        assertEquals(listOf("Web"), MediaBadges.of("Movie.2024.WEB-DL"))
        assertEquals(listOf("Dolby"), MediaBadges.of("Movie Dolby"))
        assertTrue(HomeRules.posterBadges(Vod(vodName = "普通片")).isEmpty())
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
        assertEquals(listOf("home", "drama", "live", "reading", "music", "html", "settings"),
            NavTabs.visible(setOf("recommend")))
        assertEquals(NavTabs.ALL, NavTabs.visible(setOf("home", "settings", "unknown")))
        assertEquals("home", NavTabs.resolveSelected("drama", setOf("drama")))
        assertEquals("reading", NavTabs.resolveSelected("reading", setOf("drama")))
        assertEquals(setOf("recommend", "reading"), NavTabs.parseHidden("reading,home,recommend"))
        assertEquals("recommend,reading", NavTabs.encodeHidden(setOf("reading", "recommend")))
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
}
