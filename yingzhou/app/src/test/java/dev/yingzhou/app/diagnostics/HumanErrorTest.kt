package dev.yingzhou.app.diagnostics

import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HumanErrorTest {
    @Test fun timeoutIsHuman() {
        val text = HumanError.describe(SocketTimeoutException("connect timed out"), "导入失败")
        assertTrue(text.contains("超时"))
        assertFalse(text.contains("SocketTimeout"))
    }
    @Test fun dnsIsHuman() {
        assertTrue(HumanError.describe(UnknownHostException("Unable to resolve host x"), "加载失败")
            .contains("找不到"))
    }
    @Test fun businessChineseMessageKept() {
        assertEquals("主题名称为空",
            HumanError.describe(IllegalArgumentException("主题名称为空"), "保存失败"))
    }
    @Test fun urlAndClassNameNeverShown() {
        val text = HumanError.describe(
            RuntimeException("java.lang.IllegalStateException at https://example.com/a?token=secret"), "操作失败")
        assertFalse(text.contains("example.com"))
        assertFalse(text.contains("secret"))
        assertFalse(text.contains("Exception"))
    }
    @Test fun httpCodesMapped() {
        assertTrue(HumanError.describe(RuntimeException("HTTP 404"), "下载失败").contains("没有这个资源"))
        assertTrue(HumanError.describe(RuntimeException("HTTP 503"), "下载失败").contains("对方站点出错"))
        assertTrue(HumanError.describe(RuntimeException("HTTP 429"), "下载失败").contains("太频繁"))
    }
    @Test fun sanitizeKeepsChineseTruncates() {
        val long = "这是一个很长的中文说明".repeat(40)
        assertTrue(HumanError.sanitize(long, "出了点问题").length <= 220)
        assertEquals("出了点问题", HumanError.sanitize("NullPointerException at dev.yingzhou", "出了点问题"))
        assertEquals("出了点问题", HumanError.sanitize(null, "出了点问题"))
    }
    @Test fun cancellationIsQuiet() {
        assertEquals("已取消",
            HumanError.describe(kotlinx.coroutines.CancellationException(), "导入失败"))
    }
}
