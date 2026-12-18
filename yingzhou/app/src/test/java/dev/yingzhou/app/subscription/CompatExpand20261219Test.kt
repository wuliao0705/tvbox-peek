package dev.yingzhou.app.subscription

import dev.yingzhou.app.net.DohDns
import dev.yingzhou.app.net.HostsRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetAddress
import java.util.Base64

/**
 * 21 条接口兼容大扩容单测：样本形态取自 20 抽样真实接口
 * （儿童线路 PNG+**base64、星河/嗷呜落地页、easy 白名单文本、
 * 牛二全 Guard、南风 2423 已有 tvBox2423AesCbcDecodes 覆盖）。
 * 仓库交付环境无 JDK，这些用例未实际执行。
 */
class CompatExpand20261219Test {
    private val json = """{"sites":[{"key":"a","name":"站A","type":1,"api":"https://example.com/api"}]}"""

    @Test fun starStarBase64Decodes() {
        val wrapped = "dOSgoCvw**" + Base64.getEncoder().encodeToString(json.toByteArray())
        assertEquals(json, SubscriptionCodec.decode(wrapped.toByteArray()))
    }

    @Test fun pngTailStarStarBase64Extracts() {
        // 儿童线路实测形态：PNG IEND 后跟随 前缀**base64
        val iend = byteArrayOf(0x49, 0x45, 0x4E, 0x44, 0xAE.toByte(), 0x42, 0x60, 0x82.toByte())
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) +
            ByteArray(64) { it.toByte() } + iend +
            ("dOSgoCvw**" + Base64.getEncoder().encodeToString(json.toByteArray())).toByteArray()
        assertEquals(json, SubscriptionCodec.decode(png))
    }

    @Test fun landingPageOffersCandidates() {
        val html = """<!DOCTYPE html><html><head><title>星河</title></head><body>
            <a href="https://pan.quark.cn/s/abc">网盘</a>
            <p>接口地址 http://116.196.116.76/tv 与 http://116.196.116.76/stv</p>
            </body></html>"""
        try {
            SubscriptionParser.parse("https://woyou.pro/stv", html); fail("应抛线路选择")
        } catch (e: SubscriptionLineSelection) {
            assertEquals(listOf("http://116.196.116.76/tv", "http://116.196.116.76/stv"),
                e.lines.map { it.url })
        }
    }

    @Test fun landingRelativeJmCandidate() {
        val html = """<!doctype html><html><body><a href="./jm/">接口解密</a></body></html>"""
        try {
            SubscriptionParser.parse("http://www.xn--nsr30b.cc/tv", html); fail("应抛线路选择")
        } catch (e: SubscriptionLineSelection) {
            assertEquals(listOf("http://www.xn--nsr30b.cc/jm/"), e.lines.map { it.url })
        }
    }

    @Test fun landingWithoutCandidateHumanError() {
        val html = """<!DOCTYPE html><html><body><a href="https://pan.baidu.com/s/x">下载</a></body></html>"""
        try {
            SubscriptionParser.parse("https://tv.example.top", html); fail("应抛落地页诊断")
        } catch (e: SubscriptionFailure) {
            assertEquals("HTML_LANDING", e.code)
        }
    }

    @Test fun whitelistTextOffersCandidates() {
        val text = """防失联公众号：熵侦
            EasyTV接口（非白名单空壳闪退）：
            接口1：https://15318.kstore.space/easytv.jpg
            接口2：https://gh-proxy.com/https://raw.githubusercontent.com/EasyXC/EasyTVbox/main/easytv.jpg"""
        try {
            SubscriptionParser.parse("https://easyzz.dpdns.org/easytv.jpg", text); fail("应抛线路选择")
        } catch (e: SubscriptionLineSelection) {
            assertEquals(2, e.lines.size)
            assertTrue(e.lines[0].url.endsWith("easytv.jpg"))
        }
    }

    @Test fun storeHouseOffersLines() {
        val text = """{"storeHouse":[{"sourceName":"仓一","sourceUrl":"https://a.example.com/tv.json"},
            {"sourceName":"仓二","sourceUrl":"https://b.example.com/tv.json"}]}"""
        try {
            SubscriptionParser.parse("https://example.com/", text); fail("应抛线路选择")
        } catch (e: SubscriptionLineSelection) {
            assertEquals(listOf("仓一", "仓二"), e.lines.map { it.name })
        }
    }

    @Test fun plainLineArrayOffersLines() {
        val text = """[{"name":"线路1","url":"https://a.example.com/tv.json"}]"""
        try {
            SubscriptionParser.parse("https://example.com/", text); fail("应抛线路选择")
        } catch (e: SubscriptionLineSelection) {
            assertEquals(1, e.lines.size)
        }
    }

    @Test fun guardPrecheckInSummary() {
        val text = """{"spider":"https://example.com/x.jpg;md5;${"a".repeat(32)}","sites":[
            {"key":"a","name":"甲","type":3,"api":"csp_AiQwMkvGuard"},
            {"key":"b","name":"乙","type":3,"api":"csp_NewDouBanGuard"},
            {"key":"c","name":"丙","type":1,"api":"https://example.com/api"}]}"""
        val config = SubscriptionParser.parse("https://example.com/tv.json", text)
        assertEquals(2, config.guardCount)
        assertTrue(config.importSummary.contains("Guard 站 2/3"))
    }

    @Test fun chineseDomainNormalizes() {
        assertEquals("http://www.xn--nsr30b.cc/tv",
            SubscriptionUrls.normalize("http://www.嗷呜.cc/tv"))
        assertEquals("https://play.iptv365.org/%E5%A4%A9%E5%BE%AE/api.json",
            SubscriptionUrls.normalize("https://play.iptv365.org/天微/api.json"))
    }

    @Test fun hostsEntryParses() {
        assertEquals("example.com", HostsRegistry.parseEntry("example.com=1.2.3.4")?.first)
        assertEquals("example.com", HostsRegistry.parseEntry("1.2.3.4 example.com")?.first)
        assertEquals(null, HostsRegistry.parseEntry("example.com=evil.example.net"))
    }

    @Test fun dnsJsonParses() {
        val body = """{"Status":0,"Answer":[
            {"name":"example.com","type":5,"data":"alias.example.net."},
            {"name":"example.com","type":1,"data":"93.184.216.34"}]}"""
        val addresses = DohDns.parseDnsJson(body)
        assertEquals(1, addresses.size)
        assertEquals("93.184.216.34", addresses[0].hostAddress)
    }

    @Test fun pollutionHeuristic() {
        val privateIp = listOf(InetAddress.getByName("192.168.1.1"))
        val publicIp = listOf(InetAddress.getByName("93.184.216.34"))
        // 私网可能是 VPN/内网源站合法分流，不判污染；回环全量才判。
        assertFalse(DohDns.looksPolluted("tv.example.com", privateIp))
        assertTrue(DohDns.looksPolluted("tv.example.com",
            listOf(InetAddress.getByName("127.0.0.1"))))
        assertFalse(DohDns.looksPolluted("tv.example.com", publicIp))
        assertFalse(DohDns.looksPolluted("nas.local", privateIp))
    }
}
