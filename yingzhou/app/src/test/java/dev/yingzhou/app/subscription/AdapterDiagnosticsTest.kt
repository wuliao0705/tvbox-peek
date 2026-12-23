package dev.yingzhou.app.subscription

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** 诊断分类：猫源/drpy/CMS XML/未知站文案与站点隔离原因。无 JDK 环境未实际执行。 */
class AdapterDiagnosticsTest {
    @Test fun catSourceImportCreatesCatNodeSite() {
        val config = SubscriptionParser.parse(
            "https://example.com/cat/index.js.md5", "d41d8cd98f00b204e9800998ecf8427e")
        val site = config.sites.single()
        assertEquals(AdapterKind.CAT_NODE, site.kind)
        assertTrue(site.runtimeSupported)
        assertEquals("", site.unsupportedReason)
    }

    @Test fun recognizeAndSupportNotes() {
        assertEquals(AdapterKind.CMS_XML, SubscriptionParser.recognize(0, "https://example.com/api.php"))
        assertEquals(AdapterKind.JAVASCRIPT, SubscriptionParser.recognize(3, "https://example.com/drpy2.min.js"))
        assertEquals(AdapterKind.CAT_NODE, SubscriptionParser.recognize(3, "https://example.com/index.js.md5"))
        assertEquals(AdapterKind.UNKNOWN, SubscriptionParser.recognize(9, "https://example.com/whatever"))
        assertTrue(AdapterKind.JAVASCRIPT.supportNote.contains("drpy"))
        assertTrue(AdapterKind.CMS_XML.supportNote.contains("可直接使用"))
    }

    @Test fun unsupportedReasonsPerSite() {
        val config = SubscriptionParser.parse("https://example.com/cfg.json", """
            {"sites":[
              {"key":"ok","name":"CMS","type":1,"api":"https://example.com/api.php"},
              {"key":"xml","name":"XML","type":0,"api":"https://example.com/xml.php"},
              {"key":"cat","name":"猫","type":3,"api":"https://example.com/index.js.md5"},
              {"key":"drpy","name":"drpy","type":3,"api":"https://example.com/drpy.js"}
            ]}
        """.trimIndent())
        val byKey = config.sites.associateBy { it.key }
        assertTrue(byKey.getValue("ok").runtimeSupported)
        assertTrue(byKey.getValue("xml").runtimeSupported)
        assertEquals("", byKey.getValue("xml").unsupportedReason)
        assertTrue(byKey.getValue("cat").runtimeSupported)
        assertEquals("", byKey.getValue("cat").unsupportedReason)
        assertTrue(byKey.getValue("drpy").runtimeSupported)
        assertEquals("", byKey.getValue("drpy").unsupportedReason)
    }

    @Test fun pyUnderscoreSiteUsesExtScript() {
        // ok线路形态：api=py_cctv（类名），ext=./libs/cctv.py（脚本）
        val config = SubscriptionParser.parse("https://example.com/box/m.json", """
            {"sites":[{"key":"cctv","name":"央视py","type":3,
              "api":"py_cctv","ext":"./libs/cctv.py"}]}
        """.trimIndent())
        val site = config.sites.single()
        assertEquals(AdapterKind.REMOTE_PYTHON, site.kind)
        assertEquals("https://example.com/box/libs/cctv.py", site.api)
        assertEquals("", site.extend)
        assertTrue(site.runtimeSupported)
    }

    @Test fun isolationReasonsCollectedIntoSummary() {
        val config = SubscriptionParser.parse("https://example.com/cfg.json", """
            {"sites":[
              {"key":"ok","name":"CMS","type":1,"api":"https://example.com/api.php"},
              {"key":"bad1","name":"缺api","type":1},
              {"key":"bad2","name":"协议错","type":1,"api":"ftp://example.com/api"}
            ]}
        """.trimIndent())
        assertEquals(1, config.sites.size)
        assertEquals(2, config.invalidCount)
        assertTrue(config.invalidReasons.isNotEmpty())
        assertTrue(config.importSummary.contains("无效已隔离 2"))
        assertTrue(config.importSummary.contains("隔离原因"))
        assertTrue(config.invalidReasons.none { it.contains("ftp://") })
    }

    @Test fun defaultRankPrefersCmsOverPanGuard() {
        val config = SubscriptionParser.parse("https://example.com/cfg.json", """
            {"spider":"https://example.com/s.jar;md5;d41d8cd98f00b204e9800998ecf8427e","sites":[
              {"key":"cfg","name":"配置中心","type":3,"api":"csp_Config"},
              {"key":"pan","name":"我的云盘","type":3,"api":"csp_MyDriveGuard"},
              {"key":"cms","name":"直连","type":1,"api":"https://example.com/api.php"},
              {"key":"jar","name":"普通JAR","type":3,"api":"csp_NanGua","searchable":1}
            ]}
        """.trimIndent())
        val best = config.sites.filter { it.runtimeSupported }.minByOrNull { it.defaultRank }
        assertEquals("cms", best?.key)
        assertTrue(config.sites.first { it.key == "pan" }.needsPanConfig)
        assertTrue(config.sites.first { it.key == "pan" }.usabilityNote.contains("网盘"))
    }

    @Test fun cspWithoutSpiderIsNotDefaultAndHeaderStringParses() {
        // meijia 实测形态：无 spider 字段，csp 站与 py 站并存。
        val config = SubscriptionParser.parse("https://example.com/cfg.json", """
            {"sites":[
              {"key":"csp","name":"柠檬","type":3,"api":"csp_Nmvod"},
              {"key":"py","name":"热热","type":3,"api":"https://example.com/a.py"}
            ]}
        """.trimIndent())
        val csp = config.sites.first { it.key == "csp" }
        assertTrue(csp.missingSpider)
        assertTrue(csp.usabilityNote.contains("未带 spider"))
        assertEquals("py", config.sites.minByOrNull { it.defaultRank }?.key)
        // 咕噜 py：header 是 JSON 字符串，不是对象。
        val headers = SubscriptionParser.headers(
            "{\"User-Agent\":\"UA-X\",\"Referer\":\"https://host/\"}")
        assertEquals("UA-X", headers["User-Agent"])
        assertEquals("https://host/", headers["Referer"])
    }
}
