package dev.yingzhou.app.subscription

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 接口导入兼容审计（2026-12-20）施工单测：ZIP 本地包、验证码挑战页、
 * 多仓 data 包裹形态、落地页 github raw/zip 候选。
 * 仓库交付环境无 JDK，这些用例未实际执行（同既有单测说明）。
 */
class InterfaceCompat20261220Test {
    private val json = """{"sites":[{"key":"a","name":"站A","type":1,"api":"https://example.com/api"}]}"""

    private fun zipOf(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, data) in entries) {
                zip.putNextEntry(ZipEntry(name)); zip.write(data); zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test fun zipPackageExtractsConfig() {
        val bytes = zipOf(
            "lib/ext.json" to """{"token":"x"}""".toByteArray(),
            "config.json" to json.toByteArray(),
            "readme.txt" to "说明".toByteArray(),
        )
        assertEquals(json, SubscriptionCodec.decode(bytes))
    }

    @Test fun zipPackageSkipsMacosAndHidden() {
        val bytes = zipOf(
            "__MACOSX/._config.json" to byteArrayOf(0, 1, 2),
            "tvbox.json" to json.toByteArray(),
        )
        assertEquals(json, SubscriptionCodec.decode(bytes))
    }

    @Test fun zipJarGivesHumanDiagnostic() {
        val bytes = zipOf("classes.dex" to byteArrayOf(1, 2, 3))
        try {
            SubscriptionCodec.decode(bytes); fail("应抛 JAR 诊断")
        } catch (e: SubscriptionFailure) {
            assertEquals("ZIP_IS_JAR", e.code)
        }
    }

    @Test fun zipWithoutConfigGivesHumanDiagnostic() {
        val bytes = zipOf("a.json" to "hello world, not a config".toByteArray())
        try {
            SubscriptionCodec.decode(bytes); fail("应抛无配置诊断")
        } catch (e: SubscriptionFailure) {
            assertEquals("ZIP_NO_CONFIG", e.code)
        }
    }

    @Test fun challengePageDiagnosedNotLanding() {
        val html = """<!DOCTYPE html><html><head><title>Just a moment...</title></head>
            <body><script src="/cdn-cgi/challenge-platform/scripts/jsd/main.js"></script>
            <a href="https://example.com/tv.json">x</a></body></html>"""
        try {
            SubscriptionParser.parse("https://example.com/tv.json", html); fail("应抛挑战页诊断")
        } catch (e: SubscriptionFailure) {
            assertEquals("HTML_CHALLENGE", e.code)
        }
    }

    @Test fun normalLandingNotChallenge() {
        assertFalse(SubscriptionFormats.isChallengePage(
            "<html><body>官网 登录 验证码输入框 接口 http://1.2.3.4/tv</body></html>"))
        assertTrue(SubscriptionFormats.isChallengePage(
            "<html><body>请完成安全验证后继续</body></html>"))
    }

    @Test fun dataWrappedWarehouseOffersLines() {
        val text = """{"code":0,"data":[{"name":"仓一","url":"https://a.example.com/tv.json"},
            {"name":"仓二","url":"https://b.example.com/tv.json"}]}"""
        try {
            SubscriptionParser.parse("https://example.com/", text); fail("应抛线路选择")
        } catch (e: SubscriptionLineSelection) {
            assertEquals(listOf("仓一", "仓二"), e.lines.map { it.name })
        }
    }

    @Test fun dataWrappedSitesStillParse() {
        val text = """{"data":[{"key":"a","name":"站A","type":1,"api":"https://example.com/api"}]}"""
        val config = SubscriptionParser.parse("https://example.com/tv.json", text)
        assertEquals(1, config.sites.size)
    }

    @Test fun landingGithubRawAndZipCandidates() {
        val html = """<!DOCTYPE html><html><body>
            <a href="https://github.com/someone/repo">仓库</a>
            <p>接口 https://github.com/someone/repo/raw/main/tv.json</p>
            <p>本地包 https://example.com/pack/tvbox.zip</p>
            </body></html>"""
        try {
            SubscriptionParser.parse("https://example.com/", html); fail("应抛线路选择")
        } catch (e: SubscriptionLineSelection) {
            val urls = e.lines.map { it.url }
            assertTrue(urls.any { it.contains("/raw/main/tv.json") })
            assertTrue(urls.any { it.endsWith("tvbox.zip") })
            assertFalse(urls.any { it == "https://github.com/someone/repo" })
        }
    }
}
