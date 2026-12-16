package dev.yingzhou.app.subscription

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** CMS type=0 XML 基础解析单测。无 JDK 环境未实际执行。 */
class CmsXmlTest {
    private val xml = """
        <?xml version="1.0" encoding="UTF-8"?>
        <rss version="5.0">
          <class>
            <ty id="1">电影</ty>
            <ty id="2">电视剧</ty>
          </class>
          <list page="2" pagecount="9" pagesize="20" recordcount="170">
            <video>
              <id>101</id><tid>1</tid><name>示例电影</name><type>电影</type>
              <pic>https://example.com/p.jpg</pic><lang>国语</lang><area>大陆</area>
              <year>2026</year><remarks>HD</remarks><actor>演员甲</actor>
              <director>导演乙</director><des>简介文字</des>
              <dl>
                <dd flag="线路一"><![CDATA[第1集${'$'}https://example.com/1.m3u8]]></dd>
                <dd flag="线路二"><![CDATA[第1集${'$'}https://example.com/2.m3u8]]></dd>
              </dl>
            </video>
          </list>
        </rss>
    """.trimIndent()

    @Test fun looksLikeXmlDetects() {
        assertTrue(CmsXml.looksLikeXml(xml.toByteArray()))
    }

    @Test fun homeMapsClassesAndList() {
        val home = TvBoxJson.home(CmsXml.toJson(xml.toByteArray()))
        assertEquals(listOf("1" to "电影", "2" to "电视剧"),
            home.classes.map { it.typeId to it.typeName })
        val vod = home.list.single()
        assertEquals("101", vod.vodId)
        assertEquals("示例电影", vod.vodName)
        assertEquals("https://example.com/p.jpg", vod.vodPic)
        assertEquals("HD", vod.vodRemarks)
        assertEquals("2026", vod.vodYear)
        assertEquals("线路一\$\$\$线路二", vod.vodPlayFrom)
        assertTrue(vod.vodPlayUrl.contains("https://example.com/1.m3u8"))
        assertTrue(vod.vodPlayUrl.contains("$$$"))
    }

    @Test fun pageMapsPaging() {
        val page = TvBoxJson.page(CmsXml.toJson(xml.toByteArray()), 2)
        assertEquals(2, page.page)
        assertEquals(9, page.pageCount)
        assertEquals(170, page.total)
        assertEquals(20, page.limit)
    }
}
