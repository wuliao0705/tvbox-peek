package dev.yingzhou.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LineFailureDiagnosisTest {

    @Test fun emptyUrlIsSourceBadEvidence() {
        val d = LineFailureDiagnosis.classify("源返回的播放地址为空 线路「蚂蚁」playerContent 的 url 为空")
        assertEquals(LineFailureDiagnosis.Kind.EMPTY_URL, d.kind)
        assertTrue(d.sourceBad)
        assertTrue("源站坏证据" in d.evidence)
    }

    @Test fun httpCodesClassifyWithEvidence() {
        assertEquals(LineFailureDiagnosis.Kind.FORBIDDEN,
            LineFailureDiagnosis.classify("媒体请求 HTTP 403").kind)
        assertEquals(LineFailureDiagnosis.Kind.NOT_FOUND,
            LineFailureDiagnosis.classify("", 404).kind)
        assertTrue(LineFailureDiagnosis.classify("", 502).sourceBad)
        assertFalse(LineFailureDiagnosis.classify("", 429).sourceBad)
    }

    @Test fun timeoutAndDnsAreNotBlamedOnSource() {
        val timeout = LineFailureDiagnosis.classify("解析播放地址超时（60 秒）")
        assertEquals(LineFailureDiagnosis.Kind.TIMEOUT, timeout.kind)
        assertFalse(timeout.sourceBad)
        assertTrue("未定性" in timeout.evidence)
        assertFalse(LineFailureDiagnosis.classify("域名解析失败").sourceBad)
    }

    @Test fun panLoginAndParseFailure() {
        assertEquals(LineFailureDiagnosis.Kind.PAN_LOGIN,
            LineFailureDiagnosis.classify("网盘站未返回地址：先在网盘配置登录对应网盘").kind)
        val parse = LineFailureDiagnosis.classify("解析线还原失败：已试 2 个 JSON 解析")
        assertEquals(LineFailureDiagnosis.Kind.PARSE_FAILED, parse.kind)
        assertTrue(parse.sourceBad)
    }

    @Test fun loginAndTimeoutAreNotMisreadAsEmptyLine() {
        // 登录/超时文本常顺带「没给地址」字样，不得误记空线坏证据。
        val login = LineFailureDiagnosis.classify("未登录，源站未返回地址，播放地址为空")
        assertEquals(LineFailureDiagnosis.Kind.LOGIN_REQUIRED, login.kind)
        assertFalse(login.sourceBad)
        assertEquals(LineFailureDiagnosis.Kind.LOGIN_REQUIRED,
            LineFailureDiagnosis.classify("请登录后观看").kind)
        assertEquals(LineFailureDiagnosis.Kind.LOGIN_REQUIRED,
            LineFailureDiagnosis.classify("HTTP 401 播放地址为空").kind)
        val timeout = LineFailureDiagnosis.classify("请求超时，未返回地址")
        assertEquals(LineFailureDiagnosis.Kind.TIMEOUT, timeout.kind)
        assertFalse(timeout.sourceBad)
        assertEquals(LineFailureDiagnosis.Kind.TIMEOUT,
            LineFailureDiagnosis.classify("解析超时失败").kind)
        // 排除登录/超时后，纯空地址仍是空线坏证据。
        assertTrue(LineFailureDiagnosis.classify("playerContent 的 url 为空").sourceBad)
    }

    @Test fun autoSwitchOrderPrefersDirectCapsAndSkipsPan() {
        val groups = listOf(
            "夸克网盘" to listOf("https://pan.example.com/share/1"),
            "解析线" to listOf("https://example.com/play/1.html"),
            "直链线" to listOf("https://cdn.example.com/a.m3u8"),
            "普通线" to listOf("https://example.com/video/1"),
            "空线" to listOf(""),
            "直链2" to listOf("https://cdn.example.com/b.mp4"),
        )
        // 当前在解析线：直链优先，网盘线不进名单（有其他备选时），最多 3 条
        assertEquals(listOf(2, 5, 3),
            LineFailureDiagnosis.autoSwitchOrder(groups, 1, 0))
        // 已试过的不重复
        assertEquals(listOf(5, 3),
            LineFailureDiagnosis.autoSwitchOrder(groups, 1, 0, tried = setOf(1, 2)))
        // 只剩网盘线时才试网盘
        assertEquals(listOf(0),
            LineFailureDiagnosis.autoSwitchOrder(groups, 1, 0, tried = setOf(1, 2, 3, 5)))
        // 同集没地址的线不试
        assertTrue(LineFailureDiagnosis.autoSwitchOrder(
            listOf("a" to listOf("x"), "b" to listOf("")), 0, 0).isEmpty())
    }

    @Test fun summaryListsEachLineWithEvidence() {
        val text = LineFailureDiagnosis.summary(listOf(
            "蚂蚁" to LineFailureDiagnosis.classify("源返回的播放地址为空"),
            "暴风" to LineFailureDiagnosis.classify("", 404),
        ))
        assertTrue("逐线诊断（已试 2 条，其中 2 条有源站坏证据）" in text)
        assertTrue("「蚂蚁」" in text && "「暴风」" in text)
        assertTrue("换站源" in text)
        assertEquals("", LineFailureDiagnosis.summary(emptyList()))
    }
}
