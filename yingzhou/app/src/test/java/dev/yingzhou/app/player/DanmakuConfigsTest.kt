package dev.yingzhou.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 优化07：弹幕链接输入校验/历史封顶/展示脱敏（面板与设置共用纯逻辑）。 */
class DanmakuConfigsTest {

    @Test fun validateAcceptsServiceAndLocalAndDirect() {
        val pub = DanmakuConfigs.validateInput("https://dm.example.xyz/6996")
        assertTrue(pub.ok)
        assertEquals("https://dm.example.xyz/6996", pub.base)
        assertTrue(pub.protocolLabel.contains("自动匹配"))
        val local = DanmakuConfigs.validateInput("127.0.0.1:9321")
        assertTrue(local.ok)
        assertEquals("http://127.0.0.1:9321", local.base)
        val direct = DanmakuConfigs.validateInput("https://comment.bilibili.com/123.xml")
        assertTrue(direct.ok)
        assertTrue(direct.protocolLabel.contains("直链"))
    }

    @Test fun validateExtractsFromShareText() {
        val check = DanmakuConfigs.validateInput("弹幕地址 https://dm.example.xyz/6996 复制到播放器")
        assertTrue(check.ok)
        assertEquals("https://dm.example.xyz/6996", check.base)
    }

    @Test fun validateRejectsWithSpecificErrors() {
        assertFalse(DanmakuConfigs.validateInput("").ok)
        assertTrue(DanmakuConfigs.validateInput("").error.contains("为空"))
        val ftp = DanmakuConfigs.validateInput("ftp://example.com/x")
        assertFalse(ftp.ok)
        assertTrue(ftp.error.contains("http/https"))
        val junk = DanmakuConfigs.validateInput("随便写点什么")
        assertFalse(junk.ok)
        assertTrue(junk.error.isNotBlank())
        val noHost = DanmakuConfigs.validateInput("https://")
        assertFalse(noHost.ok)
    }

    @Test fun historyNormalizeDedupesAndCaps() {
        val items = (1..20).map { DanmakuConfig("", "https://h$it.example.com/tok") } +
            DanmakuConfig("", "https://h1.example.com/tok")
        val normalized = DanmakuConfigs.normalize(items)
        assertEquals(DanmakuConfigs.MAX_HISTORY, normalized.size)
        assertEquals("https://h1.example.com/tok", normalized.first().base)
        assertEquals(normalized.map { it.base }.distinct().size, normalized.size)
    }

    @Test fun displayLabelMasksTokenPath() {
        assertEquals("dm.example.xyz/…",
            DanmakuConfigs.displayLabel("https://dm.example.xyz/6996"))
        assertEquals("127.0.0.1:9321",
            DanmakuConfigs.displayLabel("http://127.0.0.1:9321"))
    }
}
