package dev.yingzhou.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PlayUrlParser 的纯 JVM 单元测试（不依赖 Android，可用 ./gradlew test 运行）。
 *
 * 本机已具备 JDK17 / SDK36；实际执行结果见 yingzhou-build/TOOLCHAIN.md。
 */
class PlayUrlParserTest {

    @Test
    fun `双线路多集按 $$$ 与 # 拆分`() {
        val from = "线路A\$\$\$线路B"
        val url = "第1集\$http://a/1.mp4#第2集\$http://a/2.mp4" +
            "\$\$\$第1集\$http://b/1.m3u8"
        val groups = PlayUrlParser.parse(from, url)
        assertEquals(2, groups.size)
        assertEquals("线路A", groups[0].name)
        assertEquals(2, groups[0].episodes.size)
        assertEquals("第1集", groups[0].episodes[0].name)
        assertEquals("http://a/1.mp4", groups[0].episodes[0].url)
        assertEquals("线路B", groups[1].name)
        assertEquals("http://b/1.m3u8", groups[1].episodes[0].url)
    }

    @Test
    fun `线路名缺失时补线路N`() {
        val groups = PlayUrlParser.parse("", "正片\$http://a/1.mp4")
        assertEquals(1, groups.size)
        assertEquals("线路1", groups[0].name)
    }

    @Test
    fun `裸地址无集名时补第N集`() {
        val groups = PlayUrlParser.parse("线路", "http://a/1.mp4#http://a/2.mp4")
        assertEquals(2, groups[0].episodes.size)
        assertEquals("第1集", groups[0].episodes[0].name)
        assertEquals("http://a/2.mp4", groups[0].episodes[1].url)
    }

    @Test
    fun `地址里含美元符只按第一个分隔`() {
        val groups = PlayUrlParser.parse("线路", "第1集\$http://a/x\$y.mp4")
        assertEquals("http://a/x\$y.mp4", groups[0].episodes[0].url)
    }

    @Test
    fun `空输入返回空列表`() {
        assertTrue(PlayUrlParser.parse("", "").isEmpty())
        assertTrue(PlayUrlParser.parse("线路", "   ").isEmpty())
    }

    @Test
    fun `空剧集段被丢弃且索引连续`() {
        val groups = PlayUrlParser.parse("线路", "第1集\$http://a/1.mp4##第2集\$http://a/2.mp4")
        assertEquals(2, groups[0].episodes.size)
        assertEquals("第2集", groups[0].episodes[1].name)
    }

    @Test
    fun `协议相对与磁力裸地址`() {
        val g = PlayUrlParser.parse("线路", "//cdn.example.com/a b.m3u8#magnet:?xt=urn:btih:abc")
        assertEquals("https://cdn.example.com/a%20b.m3u8", g[0].episodes[0].url)
        assertEquals("magnet:?xt=urn:btih:abc", g[0].episodes[1].url)
    }
}
