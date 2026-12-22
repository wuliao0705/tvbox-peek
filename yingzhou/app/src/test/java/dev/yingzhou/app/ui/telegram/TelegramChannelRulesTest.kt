package dev.yingzhou.app.ui.telegram

import org.junit.Assert.assertEquals
import org.junit.Test

class TelegramChannelRulesTest {
    @Test fun `频道本地搜索标题与用户名`() {
        val channels = listOf("影视分享" to "movies", "新闻" to "news")
        assertEquals(listOf(channels[0]), filterTgChannels(channels, "@mov", { it.first }, { it.second }))
        assertEquals(channels, filterTgChannels(channels, " ", { it.first }, { it.second }))
        assertEquals(emptyList<Pair<String, String>>(),
            filterTgChannels(channels, "不存在", { it.first }, { it.second }))
    }
}
