package dev.yingzhou.app.plugin

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import dev.yingzhou.app.data.getStringSafe

// 作者：无聊
// 插件存储：filesDir/plugins/<id>/{manifest.json,main.js}，索引存 SharedPreferences。
// secret 设置值走 KeyStore 加密（CloudPan 同款 AES-GCM），不回显、不进备份。

data class InstalledPlugin(
    val manifest: YzPluginManifest,
    val enabled: Boolean,
    val installedAt: Long,
    val scriptSha256: String,
)

class PluginStore(context: Context) {
    private val app = context.applicationContext
    /** 宿主服务构造用（AndroidPluginHostServices），不暴露存储内部。 */
    val appContext: Context get() = app
    private val root = File(app.filesDir, "plugins").apply { mkdirs() }
    private val prefs = app.getSharedPreferences("yingzhou_plugins", Context.MODE_PRIVATE)

    fun list(): List<InstalledPlugin> {
        val raw = prefs.getStringSafe(KEY_INDEX, "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val manifest = runCatching {
                PluginPackage.parseManifest(JSONObject(o.optString("manifest")))
            }.getOrNull() ?: return@mapNotNull null
            if (!scriptFile(manifest.id).isFile) return@mapNotNull null
            InstalledPlugin(manifest, o.optBoolean("enabled", true),
                o.optLong("installedAt"), o.optString("sha256"))
        }.sortedBy { it.manifest.name }
    }

    fun get(id: String): InstalledPlugin? = list().firstOrNull { it.manifest.id == id }

    /**
     * 安装或升级：同 id 必须更高版本（或 force 重装），脚本哈希变化要用户
     * 在 UI 确认后才调用。签名无效在此层硬拒装（总案第 11 节）：不靠 UI
     * 自觉，任何调用方（更新/种子/导入）都装不进签名无效的包。
     */
    fun install(pkg: PluginPackage, force: Boolean = false): InstalledPlugin {
        val trust = InstallPipeline.evaluateTrust(pkg)
        require(trust.canProceed) { trust.message }
        val existing = get(pkg.manifest.id)
        if (existing != null && !force) {
            require(YzPluginManifestRules.isUpgrade(existing.manifest, pkg.manifest)) {
                "已安装 ${existing.manifest.version}，新包 ${pkg.manifest.version} 不是升级"
            }
        }
        // 优化25 版本回退：覆盖前把旧版整目录备份（只留一份），更新翻车可一键回退。
        if (existing != null) {
            val backup = File(root, ".backup-" + pkg.manifest.id)
            backup.deleteRecursively()
            File(root, pkg.manifest.id).copyRecursively(backup, overwrite = true)
            prefs.edit().putString("backup:" + pkg.manifest.id,
                JSONObject().put("manifest",
                    PluginPackage.manifestJson(existing.manifest).toString())
                    .put("enabled", existing.enabled)
                    .put("installedAt", existing.installedAt)
                    .put("sha256", existing.scriptSha256).toString()).apply()
        }
        val dir = File(root, pkg.manifest.id).apply { mkdirs() }
        check(dir.canonicalFile.parentFile == root.canonicalFile) { "插件目录无效" }
        File(dir, "manifest.json").writeText(
            PluginPackage.manifestJson(pkg.manifest).toString(), Charsets.UTF_8)
        File(dir, pkg.manifest.entry).writeText(pkg.script, Charsets.UTF_8)
        val item = InstalledPlugin(pkg.manifest, existing?.enabled ?: true,
            existing?.installedAt ?: System.currentTimeMillis(), pkg.scriptSha256)
        save(list().filterNot { it.manifest.id == pkg.manifest.id } + item)
        return item
    }

    fun hasBackup(id: String): Boolean =
        prefs.contains("backup:$id") && File(root, ".backup-$id").isDirectory

    /** 回退到上一版本（与当前版互换，再回退即还原）。无备份返回 null。 */
    fun rollback(id: String): InstalledPlugin? {
        val raw = prefs.getStringSafe("backup:$id", null) ?: return null
        val o = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val backupDir = File(root, ".backup-$id")
        if (!backupDir.isDirectory) return null
        val current = get(id)
        val swap = File(root, ".swap-$id"); swap.deleteRecursively()
        File(root, id).copyRecursively(swap, overwrite = true)
        File(root, id).deleteRecursively()
        backupDir.copyRecursively(File(root, id), overwrite = true)
        backupDir.deleteRecursively()
        swap.copyRecursively(backupDir, overwrite = true); swap.deleteRecursively()
        val restored = InstalledPlugin(
            PluginPackage.parseManifest(JSONObject(o.optString("manifest"))),
            o.optBoolean("enabled", true), o.optLong("installedAt"), o.optString("sha256"))
        if (current != null) prefs.edit().putString("backup:$id",
            JSONObject().put("manifest", PluginPackage.manifestJson(current.manifest).toString())
                .put("enabled", current.enabled).put("installedAt", current.installedAt)
                .put("sha256", current.scriptSha256).toString()).apply()
        save(list().filterNot { it.manifest.id == id } + restored)
        return restored
    }

    fun setEnabled(id: String, enabled: Boolean) =
        save(list().map { if (it.manifest.id == id) it.copy(enabled = enabled) else it })

    fun remove(id: String) {
        File(root, id).deleteRecursively()
        save(list().filterNot { it.manifest.id == id })
        File(root, ".backup-$id").deleteRecursively()
        prefs.edit().remove("kv:$id").remove("backup:$id").apply()
        // 卸载清掉该插件属主的共享键，订阅方不再读到孤儿数据。
        sharedAll().filterValues { it.ownerId == id }.keys
            .forEach { removeShared(it) }
    }

    // ---- 插件间共享数据（sharedKeys 白名单+属主写，见 PluginExtension）----
    fun sharedEntry(key: String): PluginSharedEntry? = sharedAll()[key]

    fun sharedAll(): Map<String, PluginSharedEntry> {
        val obj = runCatching {
            JSONObject(prefs.getStringSafe(KEY_SHARED, "{}") ?: "{}")
        }.getOrNull() ?: JSONObject()
        return obj.keys().asSequence().mapNotNull { key ->
            val entry = obj.optJSONObject(key) ?: return@mapNotNull null
            key to PluginSharedEntry(entry.optString("owner"),
                entry.optString("value"), entry.optLong("updatedAt"))
        }.toMap()
    }

    fun saveShared(key: String, entry: PluginSharedEntry) {
        val all = sharedAll().toMutableMap()
        all[key] = entry
        writeShared(all)
    }

    fun removeShared(key: String) {
        val all = sharedAll().toMutableMap()
        if (all.remove(key) != null) writeShared(all)
    }

    private fun writeShared(all: Map<String, PluginSharedEntry>) {
        val obj = JSONObject()
        all.entries.take(256).forEach { (key, entry) ->
            obj.put(key.take(64), JSONObject().put("owner", entry.ownerId)
                .put("value", entry.value.take(PluginExtensionRules.MAX_SHARED_VALUE))
                .put("updatedAt", entry.updatedAt))
        }
        prefs.edit().putString(KEY_SHARED, obj.toString()).apply()
    }

    fun scriptText(id: String): String {
        val item = get(id) ?: error("插件未安装")
        val text = File(File(root, id), item.manifest.entry).readText(Charsets.UTF_8)
        check(PluginPackage.sha256(text.toByteArray(Charsets.UTF_8)) == item.scriptSha256) {
            "插件脚本已被篡改，请重新安装"
        }
        return text
    }

    /** 插件私有 KV（非 secret）；secret 由宿主加密层单独管。 */
    fun kv(id: String): MutableMap<String, String> {
        val obj = runCatching { JSONObject(prefs.getStringSafe("kv:$id", "{}") ?: "{}") }
            .getOrNull() ?: JSONObject()
        return obj.keys().asSequence().associateWith { obj.optString(it) }.toMutableMap()
    }

    fun saveKv(id: String, values: Map<String, String>) {
        val obj = JSONObject()
        values.entries.take(64).forEach { (k, v) -> obj.put(k.take(64), v.take(4096)) }
        prefs.edit().putString("kv:$id", obj.toString()).apply()
    }

    private fun scriptFile(id: String): File {
        val item = runCatching {
            val raw = JSONArray(prefs.getStringSafe(KEY_INDEX, "[]") ?: "[]")
            (0 until raw.length()).firstNotNullOfOrNull { i ->
                val o = raw.optJSONObject(i) ?: return@firstNotNullOfOrNull null
                val m = PluginPackage.parseManifest(JSONObject(o.optString("manifest")))
                if (m.id == id) m else null
            }
        }.getOrNull()
        return File(File(root, id), item?.entry ?: "main.js")
    }

    private fun save(items: List<InstalledPlugin>) {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(JSONObject()
                .put("manifest", PluginPackage.manifestJson(item.manifest).toString())
                .put("enabled", item.enabled)
                .put("installedAt", item.installedAt)
                .put("sha256", item.scriptSha256))
        }
        prefs.edit().putString(KEY_INDEX, arr.toString()).apply()
        // 扩展点即时增删：安装/启停/卸载/回退都经 save，bump 后各
        // 宿主位（货架/详情/播放/搜索/底栏/设置）立刻重算渲染。
        PluginRegistry.bump()
    }

    private companion object {
        const val KEY_INDEX = "index"
        const val KEY_SHARED = "shared:index"
    }
}
