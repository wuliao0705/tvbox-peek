package dev.yingzhou.app.convenience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 优化27-C：分享口令往返、坏口令明示、深链解析。本地无 Java 未运行。 */
class YzShareCodeTest {

    @Test fun titleRoundTripThroughShareText() {
        val text = YzShareCode.titleShareText("云初令", "更新至第2集", "国产剧")
        val decoded = YzShareCode.decodeFromText(text)
        val payload = (decoded as YzShareCode.Decoded.Ok).payload
            as YzShareCode.Payload.Title
        assertEquals("云初令", payload.name)
        assertEquals("更新至第2集", payload.remarks)
        // 快捷导入识别为剧目找片，不误判接口。
        val hit = SmartImport.recognize(text).single()
        assertEquals(SmartKind.SHARE_TITLE, hit.kind)
        assertEquals("云初令", hit.payload)
    }

    @Test fun interfaceRoundTripAndSmartImport() {
        val text = YzShareCode.interfaceShareText(
            "https://example.com/tvbox.json?token=abc", "我的接口")!!
        val hit = SmartImport.recognize(text).single()
        assertEquals(SmartKind.INTERFACE, hit.kind)
        assertEquals("https://example.com/tvbox.json?token=abc", hit.payload)
        assertTrue(hit.note.contains("分享口令"))
        assertNull(YzShareCode.interfaceShareText("ftp://example.com/x", "坏"))
        assertNull(YzShareCode.encodeTitle("  "))
    }

    @Test fun brokenCodeIsExplicitNotFallback() {
        val good = YzShareCode.encodeTitle("云初令")!!
        val broken = good.dropLast(1) + if (good.last() == '0') '1' else '0'
        val decoded = YzShareCode.decodeFromText("分享给你 $broken")
        assertTrue(decoded is YzShareCode.Decoded.Invalid)
        assertTrue((decoded as YzShareCode.Decoded.Invalid).reason.contains("校验"))
        val hit = SmartImport.recognize("分享给你 $broken").single()
        assertEquals(SmartKind.SHARE_INVALID, hit.kind)
        // 截断口令同样明示；普通文本无口令走原识别。
        assertTrue(YzShareCode.decodeFromText("YZ1.title.abc")
            is YzShareCode.Decoded.Invalid)
        assertEquals(YzShareCode.Decoded.None,
            YzShareCode.decodeFromText("https://example.com/a.json"))
        // 未来版本明示升级。
        val future = "YZ9." + good.substringAfter('.')
        val futureDecoded = YzShareCode.decodeFromText(future)
        assertTrue((futureDecoded as YzShareCode.Decoded.Invalid)
            .reason.contains("升级"))
    }

    @Test fun deepLinkParse() {
        assertEquals(AppEntry.Request.Continue,
            AppEntry.parseDeepLink("yingzhou", "open", "/continue", null))
        assertEquals(AppEntry.Request.Search("云初令"),
            AppEntry.parseDeepLink("yingzhou", "open", "/search",
                "q=%E4%BA%91%E5%88%9D%E4%BB%A4"))
        assertEquals(AppEntry.Request.Reading,
            AppEntry.parseDeepLink("yingzhou", "open", "/reading", null))
        assertEquals(AppEntry.Request.Live,
            AppEntry.parseDeepLink("yingzhou", "open", "/live", null))
        assertNull(AppEntry.parseDeepLink("yingzhou", "open", "/nope", null))
        assertNull(AppEntry.parseDeepLink("https", "open", "/live", null))
        assertTrue(AppEntry.isDeepLink("yingzhou", "open"))
    }
}
