package dev.yingzhou.app.data

import dev.yingzhou.app.player.M3u8AdFilter
import dev.yingzhou.app.push.PushMode
import dev.yingzhou.app.push.PushRecognizer
import dev.yingzhou.app.ui.settings.SettingsOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureUpgradesTest {

    @Test
    fun `媒体徽章只识别明确规格`() {
        assertEquals(listOf("4K", "HDR", "H.265", "更新中"),
            MediaBadges.of("电影.2024.2160p.HDR.H265", "更新至第8集"))
        assertEquals(listOf("1080P", "完结"), MediaBadges.of("剧集", "蓝光 完结"))
        assertTrue(MediaBadges.of("普通片名", "").isEmpty())
    }

    @Test
    fun `推送识别自动判断模式`() {
        assertEquals(PushMode.MAGNET,
            PushRecognizer.recognize("magnet:?xt=urn:btih:ABC123")!!.mode)
        assertEquals(PushMode.CLOUD,
            PushRecognizer.recognize("链接 https://pan.quark.cn/s/q123 提取码 xy12")!!.mode)
        assertEquals(PushMode.DIRECT,
            PushRecognizer.recognize("https://cdn.example.com/movie.m3u8?token=1")!!.mode)
        assertEquals(PushMode.INTERFACE,
            PushRecognizer.recognize("{\"sites\":[]}")!!.mode)
        assertEquals(PushMode.PARSE,
            PushRecognizer.recognize("https://example.com/watch/123")!!.mode)
        assertEquals(PushMode.CLOUD,
            PushRecognizer.recognize("/夸克/电影.mkv")!!.mode)
        assertNull(PushRecognizer.recognize("随便聊聊"))
    }

    @Test
    fun `m3u8广告段保守剔除`() {
        val main = (1..8).joinToString("\n") {
            "#EXTINF:10.0,\nhttps://cdn.example.com/v/seg$it.ts"
        }
        val playlist = "#EXTM3U\n#EXT-X-VERSION:3\n" +
            "#EXTINF:3.0,\nhttps://ads.other.com/ad/pre.ts\n" + main + "\n#EXT-X-ENDLIST\n"
        val filtered = M3u8AdFilter.filter(playlist)
        assertFalse("ads.other.com" in filtered)
        assertTrue("seg8.ts" in filtered)
        // 同源正常分片不误删
        val clean = "#EXTM3U\n" + main + "\n#EXT-X-ENDLIST\n"
        assertEquals(clean, M3u8AdFilter.filter(clean))
        // 分片太少不处理
        val small = "#EXTM3U\n#EXTINF:3.0,\nhttps://ads.other.com/ad/a.ts\n#EXT-X-ENDLIST\n"
        assertEquals(small, M3u8AdFilter.filter(small))
    }

    @Test
    fun `数据备份导出恢复往返`() {
        val history = listOf(LibraryStore.HistoryEntry(
            sourceId = "s1", vodId = "v1", vodName = "片一", episodeIndex = 2,
            positionMs = 12345, updatedAt = 999))
        val favorites = listOf(LibraryStore.FavoriteEntry(
            sourceId = "s1", vodId = "v2", vodName = "片二", createdAt = 888))
        val text = DataBackup.export(history, favorites, 1000)
        val bundle = DataBackup.parse(text)!!
        assertEquals(1, bundle.history.size)
        assertEquals("片一", bundle.history[0].vodName)
        assertEquals(12345L, bundle.history[0].positionMs)
        assertEquals(1, bundle.favorites.size)
        assertNull(DataBackup.parse("{\"app\":\"other\"}"))
        assertNull(DataBackup.parse("不是JSON"))
    }

    @Test
    fun `设置排序归一与移动`() {
        // 旧版区块 key 迁移到新分类：backup/cache->data，logs/update->about，去重保序。
        assertEquals(listOf("data", "content", "about", "playback", "appearance", "tools"),
            SettingsOrder.normalize(listOf("backup", "content", "unknown", "backup", "logs", "cache")))
        assertEquals(listOf("playback", "content", "appearance", "tools", "data", "about"),
            SettingsOrder.move(SettingsOrder.DEFAULT, "content", 1))
        assertEquals(SettingsOrder.DEFAULT,
            SettingsOrder.move(SettingsOrder.DEFAULT, "content", -1))
    }
}
