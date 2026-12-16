package dev.yingzhou.app.cloudpan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 蒸馏第三轮：网盘搜索聚合去重/合并/排序。 */
class CloudPanSearchAggregateTest {

    @Test fun aggregateDedupesAndMerges() {
        val entries = CloudPanSearchAggregate.aggregate(
            listOf(
                "站A" to "某剧全集 https://pan.quark.cn/s/abc123",
                "站B" to "某剧全集 4K\nhttps://pan.quark.cn/s/abc123 提取码: xy99",
                "站A" to "另一部 https://pan.baidu.com/s/1xyz 提取码: abcd",
                "站C" to "没有链接的一段话",
            ),
        )
        assertEquals(2, entries.size)
        val quark = entries.first { it.share.provider == CloudPanProvider.QUARK }
        // 同一分享合并：来源两个、提取码从站B补齐。
        assertEquals(listOf("站A", "站B"), quark.sources)
        assertEquals("xy99", quark.share.extractCode)
    }

    @Test fun rankPrefersTitleMatchAndCode() {
        val entries = CloudPanSearchAggregate.aggregate(
            listOf(
                "站A" to "无关资源 https://pan.quark.cn/s/aaa111",
                "站B" to "目标剧 全集 https://pan.baidu.com/s/1bbb 提取码: abcd",
            ),
        )
        val ranked = CloudPanSearchAggregate.rank(entries, "目标剧 全集")
        assertTrue(ranked.first().title.contains("目标剧"))
        val grouped = CloudPanSearchAggregate.groupByProvider(entries)
        assertEquals(2, grouped.size)
    }
}
