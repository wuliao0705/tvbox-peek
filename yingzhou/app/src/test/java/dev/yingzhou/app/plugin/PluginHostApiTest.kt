package dev.yingzhou.app.plugin

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

// 宿主能力 API v2 单测（写好随打包跑）：版本协商与降级、权限门控、
// 推荐池合并、页面组件解析、清单往返与签名载荷兼容。
class PluginHostApiTest {
    private fun manifest(
        permissions: Set<String> = setOf("storage"),
        hostApiMin: Int = 1,
        hostApiMax: Int = 0,
        hostCapabilities: List<String> = emptyList(),
    ) = YzPluginManifest(
        id = "com.demo.fun", name = "玩功能", version = "1.0.0", versionCode = 1,
        author = "映舟", type = YzPluginType.TOOL,
        capabilities = setOf("open", "action"), permissions = permissions,
        hostApiMin = hostApiMin, hostApiMax = hostApiMax,
        hostCapabilities = hostCapabilities)

    @Test fun negotiationGrantsByPermission() {
        val n = PluginHostApi.negotiate(
            manifest(setOf("storage", "library", "playback")))
        assertEquals(2, n.effectiveVersion)
        assertTrue(n.supports("library.pool"))
        assertTrue(n.supports("playback.openDetail"))
        assertTrue(n.supports("host.supports"))
        assertFalse(n.supports("download.enqueue"))
        assertEquals("permission", n.denied["download.enqueue"])
        assertFalse(n.supports("notify.send"))
    }

    @Test fun legacyPluginGetsNoNewPermissions() {
        // 旧包未声明 permissions：遗留 network+storage，不偷给 library。
        val n = PluginHostApi.negotiate(manifest(emptySet()))
        assertTrue(n.supports("network.httpGet"))
        assertTrue(n.supports("storage.kv"))
        assertFalse(n.supports("library.pool"))
        assertFalse(n.supports("playback.playUrl"))
    }

    @Test fun oldMaxDegradesToV1() {
        // 插件声明只认 v1：宿主按 v1 暴露，v2 能力版本拒绝可降级。
        val n = PluginHostApi.negotiate(
            manifest(setOf("library", "playback"), hostApiMax = 1))
        assertEquals(1, n.effectiveVersion)
        assertFalse(n.supports("library.pool"))
        assertEquals("version", n.denied["library.pool"])
        assertTrue(n.supports("host.info"))
        val e = assertThrows(IllegalStateException::class.java) {
            PluginHostApi.requireGranted(
                manifest(setOf("library"), hostApiMax = 1), "library.pool")
        }
        assertTrue(e.message!!.contains("降级"))
    }

    @Test fun unknownDeclaredCapabilityIsForwardCompatible() {
        val m = manifest(hostCapabilities = listOf("library.pool", "future.magic"))
        // 未知可选能力不拒装；supports=false，插件走降级路。
        assertTrue(YzPluginManifestRules.validate(m, "0.16.38").isEmpty())
        val n = PluginHostApi.negotiate(m)
        assertEquals("unknown", n.denied["future.magic"])
        val info = PluginHostApi.infoJson(m, "0.16.38")
        assertEquals(2, info.optInt("apiVersion"))
        assertTrue(info.optJSONArray("capabilities")!!.length() >
            PluginHostApi.CAPABILITIES.size)
    }

    @Test fun hostApiMinAboveHostRefusesInstall() {
        val errors = YzPluginManifestRules.validate(
            manifest(hostApiMin = PluginHostApi.VERSION + 1), "0.16.38")
        assertTrue(errors.any { it.contains("宿主能力 API") })
        assertTrue(YzPluginManifestRules.validate(
            manifest(hostApiMin = 2, hostApiMax = 1), "0.16.38")
            .any { it.contains("hostApiMax") })
        assertTrue(YzPluginManifestRules.validate(
            manifest(hostCapabilities = listOf("Bad Name")), "0.16.38")
            .any { it.contains("hostCapabilities") })
        // 新权限是已知权限，危险权限含 library/download 供安装确认。
        assertTrue(YzPluginManifestRules.validate(
            manifest(setOf("library", "download", "theme")), "0.16.38").isEmpty())
        assertTrue("library" in YzPluginManifestRules.DANGEROUS_PERMISSIONS)
        assertTrue("download" in YzPluginManifestRules.DANGEROUS_PERMISSIONS)
    }

    @Test fun requireGrantedExplainsMissingPermission() {
        val e = assertThrows(IllegalStateException::class.java) {
            PluginHostApi.requireGranted(manifest(), "library.pool")
        }
        assertTrue(e.message!!.contains("library"))
    }

    @Test fun poolMergesFavoritesAndHistoryDedup() {
        val fav = listOf(
            PluginHostApi.PoolEntry("s1", "v1", "甲", inFavorite = true, updatedAt = 10),
            PluginHostApi.PoolEntry("s1", "v2", "乙", inFavorite = true, updatedAt = 9))
        val hist = listOf(
            PluginHostApi.PoolEntry("s1", "v1", "甲", episodeName = "第3集",
                positionMs = 5000, durationMs = 60000, updatedAt = 20),
            PluginHostApi.PoolEntry("s2", "v9", "丙", updatedAt = 30))
        val pool = PluginHostApi.mergePool(fav, hist, 100)
        assertEquals(3, pool.size)
        assertEquals("甲", pool[0].title)
        assertTrue(pool[0].inFavorite)
        assertEquals("第3集", pool[0].episodeName)
        assertEquals(5000L, pool[0].positionMs)
        assertEquals("丙", pool[2].title)
        assertEquals(2, PluginHostApi.mergePool(fav, hist, 2).size)
    }

    @Test fun urlShapeAndFileNameGuards() {
        assertNull(PluginHostApi.urlShapeError("https://cdn.example.com/a.m3u8"))
        assertNotNull(PluginHostApi.urlShapeError("file:///etc/passwd"))
        assertNotNull(PluginHostApi.urlShapeError("https://user:pw@cdn.example.com/a"))
        assertNotNull(PluginHostApi.urlShapeError("magnet:?xt=urn:btih:abc"))
        assertEquals("a.mp4", PluginHostApi.safeFileName("../../a.mp4"))
        assertEquals("yingzhou-download", PluginHostApi.safeFileName("///"))
    }

    @Test fun pageComponentsParseClampAndDropUnknown() {
        val page = PluginPageRules.parse(
            """{"title":"今晚看什么","items":[{"title":"旧条目"}],
               "components":[
                 {"type":"hero","title":"抽一部","body":"从收藏池里抽",
                  "image":"https://img.example.com/bg.jpg"},
                 {"type":"stats","items":[{"title":"12","subtitle":"收藏"},
                   {"title":"3","subtitle":"在追"}]},
                 {"type":"grid","title":"候选","items":[
                   {"id":"s1/v1","title":"甲","cover":"https://img.example.com/a.jpg",
                    "action":"pick"},
                   {"title":"乙","image":"file:///etc/passwd","action":"bad id!"}]},
                 {"type":"future_widget","title":"未知组件丢弃"},
                 {"type":"notice","tone":"bogus","body":"提示"},
                 {"type":"divider"}],
               "actions":[{"id":"spin","label":"转一次","primary":true}]}""",
            "兜底")
        assertEquals(5, page.components.size)
        assertEquals("hero", page.components[0].type)
        assertEquals(2, page.components[1].items.size)
        val grid = page.components[2]
        assertEquals("pick", grid.items[0].actionId)
        assertEquals("s1/v1", grid.items[0].id)
        assertEquals("", grid.items[1].image)
        assertEquals("", grid.items[1].actionId)
        assertEquals("info", page.components[3].tone)
        // 顶层 items 保留作旧宿主降级数据。
        assertEquals(1, page.items.size)
        val args = JSONObject(PluginPageRules.itemActionArgs("home_card", "pick", "s1/v1"))
        assertEquals("pick", args.optString("action"))
        assertEquals("s1/v1", args.optString("item"))
    }

    @Test fun manifestRoundTripAndSignaturePayloadCompat() {
        val m = manifest(setOf("library", "playback"), hostApiMin = 2,
            hostCapabilities = listOf("library.pool", "playback.openDetail"))
        val parsed = PluginPackage.parseManifest(PluginPackage.manifestJson(m))
        assertEquals(2, parsed.hostApiMin)
        assertEquals(m.hostCapabilities, parsed.hostCapabilities)
        // 默认协商声明不进签名载荷（旧签名不误判失效），非默认进载荷防篡改。
        val sha = PluginPackage.sha256("script".toByteArray())
        assertFalse(PluginSignature.canonicalPayload(manifest(), sha)
            .contains("hostapi"))
        assertTrue(PluginSignature.canonicalPayload(m, sha)
            .contains("hostapi:2:0:library.pool,playback.openDetail"))
        assertTrue(PluginSignature.canonicalPayload(
            manifest(hostApiMin = 2), sha).contains("hostapi:2:0:-"))
    }
}
