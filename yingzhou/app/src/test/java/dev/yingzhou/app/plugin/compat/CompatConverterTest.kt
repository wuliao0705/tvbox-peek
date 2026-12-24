package dev.yingzhou.app.plugin.compat

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class CompatConverterTest {
    private fun input(text: String, name: String = "") =
        CompatInput(text.toByteArray(Charsets.UTF_8), name)

    private fun zip(vararg files: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            files.forEach { (name, body) ->
                z.putNextEntry(ZipEntry(name))
                z.write(body.toByteArray(Charsets.UTF_8)); z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private val v1Manifest = """{"schema":1,"id":"com.example.tool","name":"小工具",
        "version":"1.0.0","author":"作者","type":"tool","entry":"main.js",
        "capabilities":["open"],"permissions":["storage"],
        "slots":[{"slot":"settings","title":"小工具"}]}"""

    // ---- yz-plugin v1 ----
    @Test fun v1SingleJsonDirect() {
        val r = CompatConverter.convert(input(
            """{"manifest":$v1Manifest,"script":"function open(){}"}"""))
        assertEquals(CompatTier.DIRECT, r.tier)
        assertEquals(CompatFormat.YZ_V1_SINGLE_JSON, r.format)
        assertEquals("com.example.tool", r.standard!!.id)
        assertNotNull(r.confirmInfo)
        assertTrue(r.confirmInfo!!.newEntries.any { "设置项" in it })
    }

    @Test fun v1LegacyNoPermissionsConvertedWithDiff() {
        val legacy = v1Manifest.replace("\"permissions\":[\"storage\"],", "")
        val r = CompatConverter.convert(input(
            """{"manifest":$legacy,"script":"function open(){}"}"""))
        assertEquals(CompatTier.CONVERTED, r.tier)
        assertTrue(r.differences.any { "遗留兼容" in it })
        assertEquals(setOf("network", "storage"), r.standard!!.effectivePermissions)
    }

    @Test fun v1MissingScriptRejected() {
        val r = CompatConverter.convert(input("""{"manifest":$v1Manifest}"""))
        assertEquals(CompatTier.REJECTED, r.tier)
        assertTrue(r.errors[0].message.contains("script"))
        assertNull(r.standard)
    }

    @Test fun v1InvalidManifestRejectedWithReason() {
        val bad = v1Manifest.replace("com.example.tool", "BadId")
        val r = CompatConverter.convert(input(
            """{"manifest":$bad,"script":"x"}"""))
        assertEquals(CompatTier.REJECTED, r.tier)
        assertTrue(r.errors[0].message.contains("反向域名"))
    }

    @Test fun v1YzpDirect() {
        val bytes = zip("manifest.json" to v1Manifest, "main.js" to "function open(){}")
        val r = CompatConverter.convert(CompatInput(bytes, "tool.yzp"))
        assertEquals(CompatTier.DIRECT, r.tier)
        assertEquals(CompatFormat.YZ_V1_YZP, r.format)
    }

    @Test fun v1YzpMissingEntryRejected() {
        val bytes = zip("manifest.json" to v1Manifest)
        val r = CompatConverter.convert(CompatInput(bytes, "tool.yzp"))
        assertEquals(CompatTier.REJECTED, r.tier)
        assertTrue(r.errors[0].message.contains("main.js"))
    }

    @Test fun v1YzpSubdirRejected() {
        val bytes = zip("manifest.json" to v1Manifest, "code/main.js" to "x")
        val r = CompatConverter.convert(CompatInput(bytes, "tool.yzp"))
        assertEquals(CompatTier.REJECTED, r.tier)
        assertTrue(r.errors[0].message.contains("根目录"))
    }

    @Test fun v1IntegrityMismatchRejected() {
        val m = v1Manifest.dropLast(1) +
            ""","integrity":{"main.js":"0000000000000000000000000000000000000000000000000000000000000000"}}"""
        val r = CompatConverter.convert(input(
            """{"manifest":$m,"script":"function open(){}"}"""))
        assertEquals(CompatTier.REJECTED, r.tier)
        assertTrue(r.errors[0].message.contains("完整性"))
    }

    // ---- yz-plugin v2 ----
    private val v2 = """{"manifest":{"schema":2,"id":"com.example.reader",
        "name":"阅读","version":"1.0.0","versionCode":1,"author":"映舟",
        "type":"feature","mediaKinds":["novel"],"entry":"main.js",
        "capabilities":["open","search","detail","chapters","content"],
        "permissions":["network","storage","reading"],
        "networkDomains":["*.example.com"],
        "zone":{"id":"yz-reader","title":"阅读","icon":"book","order":50}},
        "script":"function open(){}"}"""

    @Test fun v2FeatureDirect() {
        val r = CompatConverter.convert(input(v2))
        assertEquals(CompatTier.DIRECT, r.tier)
        assertEquals(2, r.standard!!.schemaVersion)
        assertEquals(listOf("novel"), r.standard!!.mediaKinds)
        assertEquals("yz-reader", r.standard!!.manifest.zone!!.id)
        assertTrue(r.confirmInfo!!.newEntries.any { "底栏新区块" in it })
    }

    @Test fun v2RejectedOnOldHost() {
        val r = CompatConverter.convert(input(v2), CompatPolicy(maxSchema = 1))
        assertEquals(CompatTier.REJECTED, r.tier)
        assertTrue(r.errors[0].message.contains("不能半安装"))
    }

    @Test fun v2MissingRequiredCapabilityRejected() {
        val json = v2.replace("\"capabilities\":[\"open\",\"search\",\"detail\",\"chapters\",\"content\"]",
            "\"capabilities\":[\"open\",{\"id\":\"cast.discover\",\"required\":true}]")
        val r = CompatConverter.convert(input(json))
        assertEquals(CompatTier.REJECTED, r.tier)
        assertEquals(CompatIssue.CAPABILITY_MISSING, r.errors[0].code)
    }

    @Test fun v2MissingOptionalCapabilityConverted() {
        val json = v2.replace("\"capabilities\":[\"open\",\"search\",\"detail\",\"chapters\",\"content\"]",
            "\"capabilities\":[\"open\",{\"id\":\"files.pick\",\"required\":false},{\"id\":\"cast.discover\",\"required\":false}]")
        val r = CompatConverter.convert(input(json),
            CompatPolicy(hostCapabilities = setOf("open")))
        assertEquals(CompatTier.CONVERTED, r.tier)
        assertTrue(r.differences.any { "可选能力" in it })
    }

    @Test fun v2UnknownPermissionRejected() {
        val json = v2.replace("\"reading\"", "\"camera\"")
        val r = CompatConverter.convert(input(json))
        assertEquals(CompatTier.REJECTED, r.tier)
        assertTrue(r.errors[0].message.contains("未知权限"))
    }

    @Test fun v2EntryPathNormalizedWithDiff() {
        val json = v2.replace("\"entry\":\"main.js\"", "\"entry\":\"code/main.js\"")
        val r = CompatConverter.convert(input(json))
        assertEquals(CompatTier.CONVERTED, r.tier)
        assertEquals("main.js", r.standard!!.manifest.entry)
        assertTrue(r.differences.any { "归一" in it })
    }

    @Test fun v2ReservedZoneRejected() {
        val json = v2.replace("yz-reader", "reading")
        val r = CompatConverter.convert(input(json))
        assertEquals(CompatTier.REJECTED, r.tier)
        assertTrue(r.errors[0].message.contains("内置区块"))
    }

    // ---- py 源 ----
    private val py = """
        # name: 示例源
        from base.spider import Spider
        class Spider(Spider):
            def homeContent(self, filter):
                return self.fetch("https://api.example.com/home")
            def searchContent(self, key, quick, pg):
                return {}
            def detailContent(self, ids):
                return {}
            def playerContent(self, flag, id, vipFlags):
                return {}
    """.trimIndent()

    @Test fun pySourceConverted() {
        val r = CompatConverter.convert(input(py, "demo.py"))
        assertEquals(CompatTier.CONVERTED, r.tier)
        assertEquals(CompatFormat.PY_SOURCE, r.format)
        assertEquals("示例源", r.standard!!.name)
        assertEquals("main.py", r.standard!!.manifest.entry)
        assertTrue("play" in r.standard!!.manifest.capabilities)
        assertEquals(listOf("api.example.com"), r.standard!!.manifest.networkDomains)
        assertTrue(r.differences.isNotEmpty())
    }

    @Test fun pyMissingPlayerRejected() {
        val noPlay = py.replace("playerContent", "otherContent")
        val r = CompatConverter.convert(input(noPlay, "demo.py"))
        assertEquals(CompatTier.REJECTED, r.tier)
        assertTrue(r.errors[0].message.contains("play"))
    }

    @Test fun pyDangerousCallRejected() {
        val r = CompatConverter.convert(input(py + "\nimport subprocess\n", "demo.py"))
        assertEquals(CompatTier.REJECTED, r.tier)
        assertEquals(CompatIssue.LEGACY_API, r.errors[0].code)
    }

    @Test fun pyIdDeterministic() {
        val a = CompatConverter.convert(input(py, "demo.py"))
        val b = CompatConverter.convert(input(py, "demo.py"))
        assertEquals(a.standard!!.id, b.standard!!.id)
    }

    // ---- 书源 ----
    private val book = """{"bookSourceName":"示例书源","bookSourceUrl":"https://book.example.com",
        "bookSourceGroup":"小说","searchUrl":"/search?q={{key}}",
        "ruleSearch":{"bookList":".item"},"ruleBookInfo":{"name":"h1"},
        "ruleToc":{"chapterList":"a"},"ruleContent":{"content":"#content"}}"""

    @Test fun bookSourceConverted() {
        val r = CompatConverter.convert(input(book, "book.json"))
        assertEquals(CompatTier.CONVERTED, r.tier)
        assertEquals(CompatFormat.BOOK_SOURCE, r.format)
        assertTrue("search" in r.standard!!.manifest.capabilities)
        assertEquals(listOf("book.example.com"), r.standard!!.manifest.networkDomains)
    }

    @Test fun bookSourceArrayMultiple() {
        val second = book.replace("示例书源", "第二书源")
        val r = CompatConverter.convert(input("[$book,$second]"))
        assertEquals(CompatTier.CONVERTED, r.tier)
        assertEquals(1, r.standard!!.additionalManifests.size)
        assertTrue(r.differences.any { "2 条书源" in it })
    }

    @Test fun bookSourceMissingContentRuleRejected() {
        val bad = book.replace("\"ruleContent\":{\"content\":\"#content\"}", "\"x\":1")
        val r = CompatConverter.convert(input(bad))
        assertEquals(CompatTier.REJECTED, r.tier)
        assertTrue(r.errors[0].message.contains("ruleContent"))
    }

    @Test fun bookSourceJsRuleNotedInDiff() {
        val js = book.replace("#content", "<js>result</js>")
        val r = CompatConverter.convert(input(js))
        assertEquals(CompatTier.CONVERTED, r.tier)
        assertTrue(r.differences.any { "JS 片段" in it })
    }

    // ---- 海阔 ----
    private val haikuo = """{"title":"示例小程序","author":"作者","version":"1.2.3",
        "url":"https://hk.example.com","一级":".list&&a","二级":"*",
        "搜索":"/search?q=**","search_url":"https://hk.example.com/s?q=**"}"""

    @Test fun haikuoConvertedWithZone() {
        val r = CompatConverter.convert(input(haikuo, "rule.json"))
        assertEquals(CompatTier.CONVERTED, r.tier)
        assertEquals(CompatFormat.HAIKUO_RULE, r.format)
        assertNotNull(r.standard!!.manifest.zone)
        assertTrue("search" in r.standard!!.manifest.capabilities)
        assertTrue(r.differences.any { "海阔引擎" in it })
    }

    @Test fun haikuoJavaBridgeRejected() {
        val bad = haikuo.replace(".list&&a", "java:com.example.Foo.bar()")
        val r = CompatConverter.convert(input(bad))
        assertEquals(CompatTier.REJECTED, r.tier)
        assertEquals(CompatIssue.LEGACY_API, r.errors[0].code)
    }

    @Test fun haikuoMissingFirstLevelRejected() {
        val bad = """{"title":"空规则","url":"https://hk.example.com","二级":"*"}"""
        // 无一级字段时识别不到海阔，走未知格式明确报错，同样不静默
        val r = CompatConverter.convert(input(bad))
        assertEquals(CompatTier.REJECTED, r.tier)
        assertTrue(r.errors.isNotEmpty())
    }

    @Test fun haikuoJsRuleConverted() {
        val js = "var rule = {title:'JS小程序', 一级:'.list&&a', 二级:'*'};"
        val r = CompatConverter.convert(input(js, "rule.js"))
        assertEquals(CompatTier.CONVERTED, r.tier)
        assertEquals("JS小程序", r.standard!!.name)
        assertTrue(r.differences.any { "JS 规则" in it })
    }

    // ---- 主题 ----
    private val theme = """{"format":"yingzhou.theme","schemaVersion":1,
        "id":"yingzhou.midnight","name":"午夜","version":"1.0.0","author":"映舟",
        "colors":{"light":{"primary":"#112233"},"dark":{"primary":"#445566"}}}"""

    @Test fun themeJsonConverted() {
        val r = CompatConverter.convert(input(theme, "midnight.json"))
        assertEquals(CompatTier.CONVERTED, r.tier)
        assertEquals("theme", r.standard!!.kind)
        assertTrue("theme" in r.standard!!.manifest.permissions)
        assertTrue(r.confirmInfo!!.newEntries.any { "主题" in it })
    }

    @Test fun themeWallpaperMissingInSingleJsonNoted() {
        val withWall = theme.dropLast(1) +
            ""","wallpaper":{"asset":"assets/wall.png"}}"""
        val r = CompatConverter.convert(input(withWall))
        assertEquals(CompatTier.CONVERTED, r.tier)
        assertTrue(r.differences.any { "壁纸不显示" in it })
    }

    @Test fun themeYzpackWithAsset() {
        val withWall = theme.dropLast(1) +
            ""","wallpaper":{"asset":"assets/wall.png"}}"""
        val bytes = zip("theme.json" to withWall, "assets/wall.png" to "PNG")
        val r = CompatConverter.convert(CompatInput(bytes, "midnight.yzpack"))
        assertEquals(CompatTier.CONVERTED, r.tier)
        assertEquals(CompatFormat.THEME_YZPACK, r.format)
        assertEquals(listOf("assets/wall.png"), r.standard!!.assets)
        assertTrue(r.differences.any { "壁纸不随同步生效" in it })
    }

    @Test fun themeWrongSchemaRejected() {
        val r = CompatConverter.convert(input(
            theme.replace("\"schemaVersion\":1", "\"schemaVersion\":9")))
        assertEquals(CompatTier.REJECTED, r.tier)
        assertTrue(r.errors[0].message.contains("v1 主题"))
    }

    // ---- TVBox ----
    private val tvbox = """{"spider":"https://example.com/spider.jar",
        "sites":[{"key":"a","name":"站点A","type":3,"api":"csp_Demo"},
        {"key":"b","name":"站点B","type":3,"api":"https://example.com/b.py"}],
        "lives":[{"name":"直播","url":"https://example.com/live.m3u"}]}"""

    @Test fun tvboxInterfaceConverted() {
        val r = CompatConverter.convert(input(tvbox, "接口.json"))
        assertEquals(CompatTier.CONVERTED, r.tier)
        assertEquals(CompatFormat.TVBOX_INTERFACE, r.format)
        assertEquals("interface", r.standard!!.manifest.content!!.kind)
        assertEquals(listOf("a", "b"), r.mappedFeatures)
        assertTrue(r.differences.any { "JAR" in it })
        assertTrue(r.differences.any { "直播源" in it })
    }

    @Test fun tvboxEmptySitesRejected() {
        val r = CompatConverter.convert(input("""{"sites":[]}"""))
        assertEquals(CompatTier.REJECTED, r.tier)
        assertTrue(r.errors[0].message.contains("sites"))
    }

    @Test fun tvboxSingleSiteConverted() {
        val r = CompatConverter.convert(input(
            """{"key":"only","name":"单站","type":3,"api":"csp_Only"}"""))
        assertEquals(CompatTier.CONVERTED, r.tier)
        assertEquals(CompatFormat.TVBOX_SINGLE_SITE, r.format)
        assertEquals(listOf("only"), r.standard!!.manifest.content!!.siteKeys)
    }

    @Test fun tvboxSiteArrayWrapped() {
        val r = CompatConverter.convert(input(
            """[{"key":"a","name":"A","api":"csp_A"}]"""))
        assertEquals(CompatTier.CONVERTED, r.tier)
        assertTrue(r.differences.any { "包装" in it })
    }

    // ---- 未知 / 歧义 / 安全 ----
    @Test fun unknownRejectedNotSilent() {
        val r = CompatConverter.convert(input("hello world, not a plugin"))
        assertEquals(CompatTier.REJECTED, r.tier)
        assertEquals(CompatIssue.UNKNOWN, r.errors[0].code)
        assertTrue(r.errors[0].message.contains("未被执行"))
    }

    @Test fun emptyRejected() {
        val r = CompatConverter.convert(CompatInput(ByteArray(0)))
        assertEquals(CompatTier.REJECTED, r.tier)
    }

    @Test fun nativeBinaryRejected() {
        val dex = byteArrayOf('d'.code.toByte(), 'e'.code.toByte(),
            'x'.code.toByte(), '\n'.code.toByte(), 0, 0)
        val r = CompatConverter.convert(CompatInput(dex, "x.dex"))
        assertEquals(CompatTier.REJECTED, r.tier)
        assertEquals(CompatIssue.UNSAFE, r.errors[0].code)
    }

    @Test fun ambiguousRejectedAndForcedResolves() {
        val both = """{"bookSourceName":"混合","bookSourceUrl":"https://b.example.com",
            "ruleSearch":{},"ruleContent":{},
            "sites":[{"key":"a","name":"A","api":"csp_A"}]}"""
        val r = CompatConverter.convert(input(both))
        assertEquals(CompatTier.REJECTED, r.tier)
        assertEquals(CompatIssue.AMBIGUOUS, r.errors[0].code)
        val forced = CompatConverter.convert(
            CompatInput(both.toByteArray(), "", CompatFormat.BOOK_SOURCE))
        assertEquals(CompatTier.CONVERTED, forced.tier)
    }

    @Test fun unknownZipRejected() {
        val bytes = zip("readme.txt" to "hi")
        val r = CompatConverter.convert(CompatInput(bytes, "x.zip"))
        assertEquals(CompatTier.REJECTED, r.tier)
        assertEquals(CompatIssue.UNKNOWN, r.errors[0].code)
    }

    @Test fun oversizeRejected() {
        val big = ByteArray(1024) { 'a'.code.toByte() }
        val r = CompatConverter.convert(CompatInput(big),
            CompatPolicy(maxPackageBytes = 512))
        assertEquals(CompatTier.REJECTED, r.tier)
        assertEquals(CompatIssue.TOO_LARGE, r.errors[0].code)
    }

    @Test fun detectorDoesNotGuessByExtension() {
        // 文件名 .yzp 但内容是书源 JSON，应按结构识别为书源
        val c = CompatDetector.detect(input(book, "fake.yzp"))
        assertEquals(CompatFormat.BOOK_SOURCE, c[0].format)
    }
}
