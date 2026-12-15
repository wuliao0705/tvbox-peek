package dev.yingzhou.app.plugin

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PluginPackageTest {
    private val script = "function search(args){ return JSON.stringify({list:[]}); }" +
        "function detail(args){ return '{}'; } function play(args){ return '{}'; }"
    private fun manifestJson(sha: String = ""): JSONObject = JSONObject()
        .put("schema", 1).put("id", "com.example.video").put("name", "示例影视")
        .put("version", "1.0.0").put("author", "无聊").put("type", "video")
        .put("entry", "main.js")
        .put("capabilities", org.json.JSONArray(listOf("search", "detail", "play")))
        .apply { if (sha.isNotBlank()) put("integrity", JSONObject().put("main.js", sha)) }

    @Test fun singleJsonPackageParses() {
        val root = JSONObject().put("manifest", manifestJson()).put("script", script)
        val pkg = PluginPackage.read(root.toString().toByteArray(), "0.14.2")
        assertEquals("com.example.video", pkg.manifest.id)
        assertEquals(YzPluginType.VIDEO, pkg.manifest.type)
    }

    @Test fun zipPackageParsesAndIntegrityChecked() {
        val sha = PluginPackage.sha256(script.toByteArray())
        val bytes = zipOf("manifest.json" to manifestJson(sha).toString(), "main.js" to script)
        assertEquals(script, PluginPackage.read(bytes, "0.14.2").script)
        val bad = zipOf("manifest.json" to manifestJson("0".repeat(64)).toString(), "main.js" to script)
        assertThrows(IllegalArgumentException::class.java) { PluginPackage.read(bad, "0.14.2") }
    }

    @Test fun zipPathTraversalRejected() {
        val bytes = zipOf("manifest.json" to manifestJson().toString(), "../evil.js" to script)
        assertThrows(IllegalArgumentException::class.java) { PluginPackage.read(bytes, "0.14.2") }
    }

    @Test fun missingCapabilityRejected() {
        val root = JSONObject().put("manifest",
            manifestJson().put("capabilities", org.json.JSONArray(listOf("search"))))
            .put("script", script)
        assertThrows(IllegalArgumentException::class.java) {
            PluginPackage.read(root.toString().toByteArray(), "0.14.2")
        }
    }

    @Test fun privateUrlsRejected() {
        assertFalse(PluginRuntime.isPublicHttpUrl("http://127.0.0.1/admin"))
        assertFalse(PluginRuntime.isPublicHttpUrl("http://192.168.1.1/"))
        assertFalse(PluginRuntime.isPublicHttpUrl("file:///etc/passwd"))
        assertFalse(PluginRuntime.isPublicHttpUrl("https://localhost/x"))
    }

    private fun zipOf(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
