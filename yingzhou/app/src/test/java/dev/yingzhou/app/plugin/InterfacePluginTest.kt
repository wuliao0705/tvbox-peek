package dev.yingzhou.app.plugin

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class InterfacePluginTest {
    private val config = JSONObject()
        .put("spider", "https://example.com/spider.jar")
        .put("sites", JSONArray(listOf(
            JSONObject().put("key", "site_a").put("name", "甲站")
                .put("type", 1).put("api", "https://a.example.com/api.php"),
            JSONObject().put("key", "site_b").put("name", "乙站")
                .put("type", 1).put("api", "https://b.example.com/api.php"),
        ))).toString()

    private fun manifest(content: JSONObject?, entry: String = "config.json"): JSONObject =
        JSONObject()
            .put("schema", 1).put("id", "com.example.iface").put("name", "示例接口包")
            .put("version", "1.0.0").put("author", "无聊").put("type", "interface")
            .put("entry", entry).put("capabilities", JSONArray())
            .put("permissions", JSONArray(listOf("network")))
            .apply { if (content != null) put("content", content) }

    private fun pkg(manifest: JSONObject, script: String = config): PluginPackage =
        PluginPackage.read(
            JSONObject().put("manifest", manifest).put("script", script)
                .toString().toByteArray(), "0.16.38")

    @Test fun embeddedInterfacePackParses() {
        val p = pkg(manifest(JSONObject().put("kind", "interface")))
        assertEquals(YzPluginType.INTERFACE, p.manifest.type)
        assertTrue(InterfacePluginRules.isInterfacePlugin(p.manifest))
    }

    @Test fun linkedInterfacePackParsesWithoutEmbeddedConfig() {
        val p = pkg(manifest(JSONObject().put("kind", "interface")
            .put("configUrl", "https://example.com/config.json")), script = "{}")
        assertEquals("https://example.com/config.json", p.manifest.content?.configUrl)
    }

    @Test fun missingContentRejected() {
        assertThrows(IllegalArgumentException::class.java) { pkg(manifest(null)) }
    }

    @Test fun sitePackRequiresSiteKeys() {
        assertThrows(IllegalArgumentException::class.java) {
            pkg(manifest(JSONObject().put("kind", "site")))
        }
    }

    @Test fun siteKeysNotInConfigRejectedAtInstall() {
        assertThrows(IllegalArgumentException::class.java) {
            pkg(manifest(JSONObject().put("kind", "site")
                .put("siteKeys", JSONArray(listOf("no_such_site")))))
        }
    }

    @Test fun emptyEmbeddedConfigRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            pkg(manifest(JSONObject().put("kind", "interface")),
                script = """{"sites":[]}""")
        }
    }

    @Test fun httpConfigUrlRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            pkg(manifest(JSONObject().put("kind", "interface")
                .put("configUrl", "http://example.com/config.json")), script = "{}")
        }
    }

    @Test fun contentOnNonInterfaceRejected() {
        val m = manifest(JSONObject().put("kind", "interface"), entry = "main.js")
            .put("type", "tool").put("capabilities", JSONArray(listOf("open")))
        assertThrows(IllegalArgumentException::class.java) {
            PluginPackage.read(JSONObject().put("manifest", m)
                .put("script", "function open(){}").toString().toByteArray(), "0.16.38")
        }
    }

    @Test fun filterKeepsOnlyDeclaredSites() {
        val filtered = JSONObject(InterfacePluginRules.filterConfig(config, listOf("site_b")))
        val sites = filtered.getJSONArray("sites")
        assertEquals(1, sites.length())
        assertEquals("site_b", sites.getJSONObject(0).optString("key"))
        assertEquals("https://example.com/spider.jar", filtered.optString("spider"))
    }

    @Test fun filterEmptyKeysReturnsOriginal() {
        assertEquals(config, InterfacePluginRules.filterConfig(config, emptyList()))
    }

    @Test fun manifestRoundTripsContent() {
        val p = pkg(manifest(JSONObject().put("kind", "site")
            .put("siteKeys", JSONArray(listOf("site_a"))).put("builtin", true)))
        val again = PluginPackage.parseManifest(PluginPackage.manifestJson(p.manifest))
        assertEquals("site", again.content?.kind)
        assertEquals(listOf("site_a"), again.content?.siteKeys)
        assertTrue(again.content?.builtin == true)
    }

    @Test fun syncPlanSyncsEnabledAndRemovesDisabled() {
        fun installed(id: String, enabled: Boolean) = InstalledPlugin(
            YzPluginManifest(id = id, name = id, version = "1.0.0", author = "无聊",
                type = YzPluginType.INTERFACE, entry = "config.json",
                content = PluginContentDecl()), enabled, 0L, "")
        val on = installed("com.example.on", true)
        val off = installed("com.example.off", false)
        val existing = listOf(
            InterfacePluginRules.configId("com.example.on"),
            InterfacePluginRules.configId("com.example.off"),
            InterfacePluginRules.configId("com.example.gone"),
            "manual-config-id",
        )
        val plan = InterfacePluginRules.syncPlan(listOf(on, off), existing)
        assertEquals(setOf(InterfacePluginRules.configId("com.example.on")), plan.toSync.keys)
        assertEquals(
            setOf(InterfacePluginRules.configId("com.example.off"),
                InterfacePluginRules.configId("com.example.gone")),
            plan.toRemove.toSet())
    }

    @Test fun configIdStableAndPrefixed() {
        val id = InterfacePluginRules.configId("com.example.iface")
        assertEquals(id, InterfacePluginRules.configId("com.example.iface"))
        assertTrue(InterfacePluginRules.isPluginConfigId(id))
        assertFalse(InterfacePluginRules.isPluginConfigId("abc123"))
    }

    @Test fun centerSummaryCountsInterfacePacks() {
        val p = pkg(manifest(JSONObject().put("kind", "interface")))
        val summary = PluginCenterRules.summarize(
            listOf(InstalledPlugin(p.manifest, true, 0L, p.scriptSha256)))
        assertEquals(1, summary.interfacePlugins)
    }
}
