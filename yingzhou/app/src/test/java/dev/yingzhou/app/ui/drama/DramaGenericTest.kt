package dev.yingzhou.app.ui.drama

import dev.yingzhou.app.data.FilterOption
import dev.yingzhou.app.data.VodFilter
import dev.yingzhou.app.subscription.TvBoxJson
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DramaGenericTest {
    private val homeFilters = listOf(
        VodFilter("area", "地区", listOf(FilterOption("全部", ""), FilterOption("大陆", "cn")), init = "cn"))

    @Test fun filtersBackfillFromHomeWhenResultOmits() {
        assertEquals(homeFilters, DramaRules.filtersFor(null, emptyList(), homeFilters))
        val base = listOf(VodFilter("sort", "排序"))
        assertEquals(base, DramaRules.filtersFor(null, base, homeFilters))
        // 结果显式空列表 = 源已清空，不回填。
        assertEquals(emptyList<VodFilter>(), DramaRules.filtersFor(emptyList(), base, homeFilters))
    }

    @Test fun initialPicksOnlyMatchingInit() {
        assertEquals(mapOf("area" to "cn"), DramaRules.initialPicks(homeFilters))
        val stale = listOf(VodFilter("area", "地区", listOf(FilterOption("全部", "")), init = "gone"))
        assertEquals(emptyMap<String, String>(), DramaRules.initialPicks(stale))
    }

    @Test fun posterLayoutLandRectDefault() {
        val (landRatio, landCell) = DramaRules.posterLayout("land", 0f)
        assertEquals(16f / 9f, landRatio, 0.001f); assertEquals(160, landCell)
        assertEquals(1.33f to 150, DramaRules.posterLayout("rect", 1.33f))
        assertEquals(0.75f to 100, DramaRules.posterLayout("rect", 0.75f))
        assertEquals(0.71f to 100, DramaRules.posterLayout("", 0f))
        assertEquals(0.71f to 100, DramaRules.posterLayout("rect", 9f))
    }

    @Test fun tvBoxHomeParsesStyleAliasesStringClassAndInit() {
        val home = TvBoxJson.home(JSONObject("""
            {"class":[{"id":1,"name":"电影","style":{"type":"land","ratio":"16:9"}},
                      "短剧",
                      {"type_id":"2","type_name":"剧集","style":"rect","ratio":0.75}],
             "filters":{"1":[{"key":"area","name":"地区","init":"cn",
               "value":["全部",{"name":"大陆","value":"cn"}]}]},
             "list":[]}
        """.trimIndent()))
        assertEquals(listOf("1", "短剧", "2"), home.classes.map { it.typeId })
        assertEquals("land", home.classes[0].styleType)
        assertEquals(16f / 9f, home.classes[0].ratio, 0.001f)
        assertEquals("rect", home.classes[2].styleType)
        assertEquals(0.75f, home.classes[2].ratio, 0.001f)
        val filter = home.filters.getValue("1").single()
        assertEquals("cn", filter.init)
        assertEquals(listOf("全部", "cn"), filter.values.map { it.value })
        assertTrue(home.filters.getValue("1").isNotEmpty())
    }

    @Test fun tvBoxListFormFiltersReplicateToClasses() {
        val home = TvBoxJson.home(JSONObject("""
            {"class":[{"type_id":"a","type_name":"A"},{"type_id":"b","type_name":"B"}],
             "filters":[{"id":"sort","label":"排序","options":"最新|最热"}],
             "list":[]}
        """.trimIndent()))
        assertEquals(setOf("a", "b"), home.filters.keys)
        assertEquals(listOf("最新", "最热"), home.filters.getValue("a").single().values.map { it.value })
    }
}
