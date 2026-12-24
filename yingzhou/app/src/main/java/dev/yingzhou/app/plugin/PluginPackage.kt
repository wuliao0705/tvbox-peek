package dev.yingzhou.app.plugin

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

// 作者：无聊
// 插件包：.yzp（zip：manifest.json + entry 脚本）或单 JSON（{manifest:{...}, script:"..."}）。
// 学 JieBuDiao 壳插件分离：插件只描述取流，宿主原生播放；GPL 只学架构不抄代码。

data class PluginPackage(val manifest: YzPluginManifest, val script: String) {
    val scriptSha256: String get() = sha256(script.toByteArray(Charsets.UTF_8))
    companion object {
        const val MAX_PACKAGE = 4 * 1024 * 1024
        const val MAX_SCRIPT = 2 * 1024 * 1024
        const val MAX_MANIFEST = 64 * 1024

        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        fun parseManifest(json: JSONObject): YzPluginManifest {
            fun strings(key: String): List<String> {
                val arr = json.optJSONArray(key) ?: return emptyList()
                return (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
            }
            val integrity = mutableMapOf<String, String>()
            json.optJSONObject("integrity")?.let { obj ->
                obj.keys().forEach { k -> integrity[k] = obj.optString(k) }
            }
            return YzPluginManifest(
                schema = json.optInt("schema", 1),
                id = json.optString("id").trim(),
                name = json.optString("name").trim(),
                version = json.optString("version").trim(),
                versionCode = json.optInt("versionCode", 0),
                author = json.optString("author").trim(),
                type = runCatching { YzPluginType.valueOf(json.optString("type").trim().uppercase()) }.getOrNull(),
                minAppVersion = json.optString("minAppVersion").trim(),
                entry = json.optString("entry", "main.js").trim().ifBlank { "main.js" },
                capabilities = strings("capabilities").map { it.trim().lowercase() }.toSet(),
                homeGroup = YzPluginManifestRules.normalizeHomeGroup(json.optString("homeGroup")),
                settingKeys = strings("settings"),
                secretKeys = strings("secrets"),
                updateUrl = json.optJSONObject("update")?.optString("url")?.trim()
                    ?: json.optString("updateUrl").trim(),
                integrity = integrity,
                description = json.optString("description").trim(),
                permissions = strings("permissions").map { it.trim().lowercase() }.toSet(),
                networkDomains = strings("networkDomains").map { it.trim().lowercase() },
                slots = json.optJSONArray("slots")?.let { arr ->
                    (0 until arr.length()).mapNotNull { i ->
                        val o = arr.optJSONObject(i) ?: return@mapNotNull null
                        PluginSlotDecl(o.optString("slot").trim().lowercase(),
                            o.optString("title").trim(),
                            o.optString("icon", "plug").trim().ifBlank { "plug" },
                            o.optInt("order", 100))
                    }
                } ?: emptyList(),
                zone = json.optJSONObject("zone")?.let { z ->
                    PluginZoneDecl(z.optString("id").trim().lowercase(),
                        z.optString("title").trim(),
                        z.optString("icon", "plug").trim().ifBlank { "plug" },
                        z.optInt("order", 100))
                },
                signature = json.optString("signature").trim(),
                content = json.optJSONObject("content")?.let { c ->
                    PluginContentDecl(
                        kind = c.optString("kind", "interface").trim().lowercase(),
                        configUrl = c.optString("configUrl").trim(),
                        siteKeys = c.optJSONArray("siteKeys")?.let { arr ->
                            (0 until arr.length()).mapNotNull {
                                arr.optString(it).trim().takeIf { k -> k.isNotBlank() } }
                        } ?: emptyList(),
                        builtin = c.optBoolean("builtin", false),
                    )
                },
                sharedKeys = strings("sharedKeys").map { it.trim().lowercase() },
                publishes = strings("publishes").map { it.trim().lowercase() },
                subscribes = strings("subscribes").map { it.trim().lowercase() },
                hostApiMin = json.optInt("hostApiMin", 1),
                hostApiMax = json.optInt("hostApiMax", 0),
                hostCapabilities = strings("hostCapabilities").map { it.trim() },
                dataKind = json.optString("dataKind").trim().lowercase(),
            )
        }

        fun manifestJson(m: YzPluginManifest): JSONObject = JSONObject()
            .put("schema", m.schema).put("id", m.id).put("name", m.name)
            .put("version", m.version).put("versionCode", m.versionCode).put("author", m.author)
            .put("type", m.type?.name?.lowercase() ?: "")
            .put("minAppVersion", m.minAppVersion).put("entry", m.entry)
            .put("capabilities", JSONArray(m.capabilities.sorted()))
            .put("homeGroup", m.homeGroup)
            .put("settings", JSONArray(m.settingKeys))
            .put("secrets", JSONArray(m.secretKeys))
            .put("update", JSONObject().put("url", m.updateUrl))
            .put("integrity", JSONObject(m.integrity))
            .put("description", m.description)
            .put("permissions", JSONArray(m.permissions.sorted()))
            .put("networkDomains", JSONArray(m.networkDomains))
            .put("slots", JSONArray(m.slots.map { slot -> JSONObject()
                .put("slot", slot.slot).put("title", slot.title)
                .put("icon", slot.icon).put("order", slot.order) }))
            .apply {
                m.zone?.let { zone -> put("zone", JSONObject()
                    .put("id", zone.id).put("title", zone.title)
                    .put("icon", zone.icon).put("order", zone.order)) }
            }
            .apply {
                m.content?.let { c -> put("content", JSONObject()
                    .put("kind", c.kind).put("configUrl", c.configUrl)
                    .put("siteKeys", JSONArray(c.siteKeys)).put("builtin", c.builtin)) }
            }
            .put("sharedKeys", JSONArray(m.sharedKeys))
            .put("publishes", JSONArray(m.publishes))
            .put("subscribes", JSONArray(m.subscribes))
            .put("hostApiMin", m.hostApiMin).put("hostApiMax", m.hostApiMax)
            .put("hostCapabilities", JSONArray(m.hostCapabilities))
            .put("dataKind", m.dataKind)
            .put("signature", m.signature)

        /** 解析并校验；appVersion 用于 minAppVersion 检查。失败抛 IllegalArgumentException 中文说明。 */
        fun read(bytes: ByteArray, appVersion: String): PluginPackage {
            require(bytes.isNotEmpty() && bytes.size <= MAX_PACKAGE) { "插件包为空或超过 4 MiB" }
            val zip = bytes.size > 3 && bytes[0] == 80.toByte() && bytes[1] == 75.toByte()
            val pkg = if (zip) readZip(bytes) else readJson(bytes)
            val errors = YzPluginManifestRules.validate(pkg.manifest, appVersion)
            require(errors.isEmpty()) { "插件清单无效：${errors.joinToString("；")}" }
            require(pkg.script.isNotBlank() && pkg.script.toByteArray(Charsets.UTF_8).size <= MAX_SCRIPT) {
                "插件脚本为空或超过 2 MiB"
            }
            // 接口/站点包内嵌形态：entry 配置在安装前就解析校验，站点为空或
            // siteKeys 一个都对不上直接拒装，不等启用同步时才发现是空包。
            // 链接形态（configUrl）不在此拉网，同步时走订阅仓预检同一链路。
            if (pkg.manifest.type == YzPluginType.INTERFACE &&
                pkg.manifest.content?.configUrl.isNullOrBlank()) {
                InterfacePluginRules.validateEmbedded(pkg.manifest, pkg.script)
            }
            // 完整性：清单声明了脚本哈希就必须对上，防更新劫持与篡改。
            pkg.manifest.integrity[pkg.manifest.entry]?.let { expected ->
                require(expected.equals(pkg.scriptSha256, ignoreCase = true)) { "插件脚本完整性校验失败" }
            }
            return pkg
        }

        private fun readJson(bytes: ByteArray): PluginPackage {
            val root = JSONObject(String(bytes, Charsets.UTF_8))
            val manifestJson = root.optJSONObject("manifest") ?: root
            val script = root.optString("script")
            require(script.isNotBlank()) { "单 JSON 插件缺少 script 字段" }
            return PluginPackage(parseManifest(manifestJson), script)
        }

        private fun readZip(bytes: ByteArray): PluginPackage {
            val files = linkedMapOf<String, ByteArray>()
            var total = 0L
            ZipInputStream(ByteArrayInputStream(bytes)).use { stream ->
                while (true) {
                    val entry = stream.nextEntry ?: break
                    val name = entry.name
                    // 路径穿越与解压炸弹防护：只收根目录两个文件。
                    require(!entry.isDirectory && '/' !in name && '\\' !in name && ".." !in name) {
                        "插件包只允许根目录文件：$name"
                    }
                    require(name !in files && files.size < 4) { "插件包文件过多或重名" }
                    val limit = if (name == "manifest.json") MAX_MANIFEST else MAX_SCRIPT
                    val out = ByteArrayOutputStream(); val block = ByteArray(16384)
                    while (true) {
                        val n = stream.read(block); if (n < 0) break
                        require(out.size() + n <= limit) { "插件包内文件过大：$name" }
                        out.write(block, 0, n)
                    }
                    total += out.size()
                    require(total <= MAX_PACKAGE) { "插件包解压后超过 4 MiB" }
                    files[name] = out.toByteArray(); stream.closeEntry()
                }
            }
            val manifestBytes = files.remove("manifest.json") ?: error("插件包缺少 manifest.json")
            require(manifestBytes.size <= MAX_MANIFEST) { "插件清单超过 64 KiB" }
            val manifest = parseManifest(JSONObject(String(manifestBytes, Charsets.UTF_8)))
            val scriptBytes = files[manifest.entry] ?: error("插件包缺少入口脚本 ${manifest.entry}")
            return PluginPackage(manifest, String(scriptBytes, Charsets.UTF_8))
        }
    }
}
