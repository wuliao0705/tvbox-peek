package dev.yingzhou.app.convenience

import dev.yingzhou.app.player.DanmakuConfigs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConvenienceTest {

    @Test fun sectionLayoutMoveHideNormalize() {
        val catalog = SectionCatalogs.HOME
        var layout = SectionLayout.EMPTY.normalized(catalog)
        assertEquals(catalog.map { it.key }, layout.order)
        layout = layout.move(catalog, "rails", -2)
        assertEquals(listOf("hero", "rails", "categories", "toolbar", "featured"), layout.order)
        layout = layout.toggle(catalog, "hero")
        assertEquals(listOf("rails", "categories", "toolbar", "featured"),
            layout.visibleKeys(catalog))
        // 未知 key 丢弃、缺失补末尾
        val messy = SectionLayout(listOf("rails", "nope"), setOf("nope")).normalized(catalog)
        assertEquals("rails", messy.order.first())
        assertEquals(catalog.size, messy.order.size)
        assertTrue(messy.hidden.isEmpty())
    }

    @Test fun sectionLayoutDynamicAndCodec() {
        val layout = SectionLayout(listOf("电影", "电视剧"), setOf("电视剧"))
        assertEquals(listOf("电影", "动漫"), layout.applyDynamic(listOf("动漫", "电视剧", "电影")))
        val moved = layout.moveDynamic(listOf("电影", "电视剧", "动漫"), "动漫", -2)
        assertEquals(listOf("动漫", "电影", "电视剧"), moved.dynamicOrder(listOf("电影", "电视剧", "动漫")))
        val roundTrip = SectionLayout.decode(layout.encode())
        assertEquals(layout.order, roundTrip.order)
        assertEquals(layout.hidden, roundTrip.hidden)
    }

    @Test fun smartImportRecognizesKinds() {
        assertEquals(SmartKind.MAGNET,
            SmartImport.recognize("magnet:?xt=urn:btih:ABC123").first().kind)
        assertEquals(SmartKind.DANMAKU_API,
            SmartImport.recognize("https://danmu.example.com/api/v2/fongmi/danmaku?name=x").first().kind)
        assertEquals(SmartKind.MUSIC_LINK,
            SmartImport.recognize("https://example.com/lx-source.js").first().kind)
        assertEquals(SmartKind.WECHAT_ARTICLE,
            SmartImport.recognize("看这个 https://mp.weixin.qq.com/s/abc 好").first().kind)
        assertEquals(SmartKind.TG_CHANNEL,
            SmartImport.recognize("https://t.me/somechannel").first().kind)
        assertEquals(SmartKind.BACKUP,
            SmartImport.recognize("""{"app":"yingzhou","backupVersion":1}""").first().kind)
        assertEquals(SmartKind.BOOK_SOURCE,
            SmartImport.recognize("""[{"bookSourceUrl":"https://a.com","bookSourceName":"源"}]""").first().kind)
        assertEquals(SmartKind.MUSIC_SCRIPT,
            SmartImport.recognize("/**\n * @name 测试音源\n */\nlx.on('request', () => {})").first().kind)
        assertEquals(SmartKind.UNKNOWN, SmartImport.recognize("随便一句话").first().kind)
    }

    @Test fun danmakuConfigsNormalizeAndExtract() {
        val items = DanmakuConfigs.normalize(listOf(
            dev.yingzhou.app.player.DanmakuConfig("", "danmu.example.com/api/v2"),
            dev.yingzhou.app.player.DanmakuConfig("重复", "https://danmu.example.com"),
            dev.yingzhou.app.player.DanmakuConfig("坏", "not a url"),
        ))
        assertEquals(1, items.size)
        assertEquals("https://danmu.example.com", items.first().base)
        assertEquals("danmu.example.com", items.first().name)
        assertEquals(listOf("https://a.example.com", "https://b.example.com"),
            DanmakuConfigs.extractBases("分享 https://a.example.com/api/v2 和 https://b.example.com 好"))
    }

    @Test fun fileHubKindAndSize() {
        assertEquals(FileKind.SCRIPT, FileHub.kindOf("source.js"))
        assertEquals(FileKind.BACKUP, FileHub.kindOf("yingzhou-backup-1.json"))
        assertEquals(FileKind.CACHE, FileHub.kindOf("anything.bin", inCache = true))
        assertEquals("512 B", FileHub.formatSize(512))
        assertEquals("1.5 KB", FileHub.formatSize(1536))
        assertEquals("2.0 MB", FileHub.formatSize(2 * 1024 * 1024))
    }
}
