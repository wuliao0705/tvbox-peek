package dev.yingzhou.app.music

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import dev.yingzhou.app.data.getStringSafe

// 作者：无聊

/** 已导入音源脚本记录（脚本文件存私有目录，元信息存偏好）。 */
data class ImportedPlugin(
    val id: String,
    val meta: MusicPluginMeta,
    val fileName: String,
    val enabled: Boolean = true,
    val addedAt: Long = 0L,
)

class MusicStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("music_plugins_v1", Context.MODE_PRIVATE)
    private val dir = File(appContext.filesDir, "music-plugins").apply { mkdirs() }

    @Synchronized
    fun list(): List<ImportedPlugin> {
        val arr = runCatching { JSONArray(prefs.getStringSafe(KEY, "[]")) }
            .getOrDefault(JSONArray())
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val kind = runCatching {
                MusicPluginKind.valueOf(o.optString("kind"))
            }.getOrNull() ?: return@mapNotNull null
            ImportedPlugin(
                id = o.optString("id"),
                meta = MusicPluginMeta(
                    kind = kind, name = o.optString("name"),
                    author = o.optString("author"), version = o.optString("version"),
                    qualities = o.optJSONArray("qualities").toStringList(),
                    searchTypes = o.optJSONArray("searchTypes").toStringList(),
                    userVariableKeys = o.optJSONArray("userVariableKeys").toStringList(),
                    capabilities = o.optJSONArray("capabilities").toStringList().toSet(),
                ),
                fileName = o.optString("fileName"),
                enabled = o.optBoolean("enabled", true),
                addedAt = o.optLong("addedAt"),
            )
        }.filter { it.id.isNotBlank() && File(dir, it.fileName).exists() }
    }

    /** 导入脚本：先人话诊断明显误导入，再静态解析元信息，不可用拒绝并给原因。 */
    @Synchronized
    fun import(rawScript: String, fileName: String): Result<ImportedPlugin> {
        val script = MusicImportCheck.normalize(rawScript)
        if (script.length > MAX_SCRIPT) {
            return Result.failure(IllegalArgumentException(
                "脚本超过 2MB 上限（当前约 ${script.length / 1024}KB），" +
                    "请确认选的是音源 .js 而不是其他大文件"))
        }
        MusicImportCheck.diagnose(script)?.let {
            return Result.failure(IllegalArgumentException(it))
        }
        // 解析/落盘任何异常都转 Result，导入入口永不崩。
        val meta = runCatching { MusicPluginParser.parse(script) }
            .getOrDefault(MusicPluginMeta(MusicPluginKind.UNKNOWN))
        if (!meta.usable) {
            return Result.failure(
                IllegalArgumentException(when {
                    meta.kind == MusicPluginKind.UNKNOWN ->
                        "无法识别的音源脚本（需 MusicFree 插件或洛雪音源格式；" +
                            "链接导入请确认是脚本直链而非网页）"
                    meta.name.isBlank() -> "音源脚本缺少名称（@name/platform），无法导入"
                    else -> "音源脚本缺少搜索/取链入口，无法导入"
                }),
            )
        }
        val id = "${meta.kind.name}:${meta.name}".lowercase()
        // 文件名带 id 哈希前缀：多条预置/链接导入都叫 latest.js 时，
        // 同名会互相覆盖脚本、删一条连带删掉另一条的脚本文件。
        val baseName = fileName.replace(Regex("""[^\w.\-]"""), "_")
            .ifBlank { "plugin.js" }
        val safeName = "%08x-%s".format(id.hashCode(), baseName)
        runCatching { File(dir, safeName).writeText(script) }.getOrElse {
            return Result.failure(IllegalArgumentException("音源脚本保存失败：${it.message ?: "存储不可用"}"))
        }
        val plugin = ImportedPlugin(
            id, meta, safeName, enabled = true,
            addedAt = System.currentTimeMillis(),
        )
        val previous = list()
        // 同 id 重导入换了文件名时清掉旧脚本文件，不留孤儿。
        previous.filter { it.id == id && it.fileName != safeName }
            .forEach { runCatching { File(dir, it.fileName).delete() } }
        save(listOf(plugin) + previous.filterNot { it.id == id })
        return Result.success(plugin)
    }

    @Synchronized
    fun setEnabled(id: String, enabled: Boolean) =
        save(list().map { if (it.id == id) it.copy(enabled = enabled) else it })

    /** 上下移动排序，顺序即搜索/播放时的优先序。 */
    @Synchronized
    fun move(id: String, delta: Int) {
        val items = list().toMutableList()
        val index = items.indexOfFirst { it.id == id }
        if (index < 0) return
        val target = (index + delta).coerceIn(0, items.lastIndex)
        if (target == index) return
        val item = items.removeAt(index); items.add(target, item)
        save(items)
    }

    @Synchronized
    fun remove(id: String) {
        list().firstOrNull { it.id == id }?.let { File(dir, it.fileName).delete() }
        save(list().filterNot { it.id == id })
    }

    fun scriptText(plugin: ImportedPlugin): String =
        runCatching { File(dir, plugin.fileName).readText() }.getOrDefault("")

    private fun save(items: List<ImportedPlugin>) {
        val arr = JSONArray()
        items.forEach { p ->
            arr.put(
                JSONObject().put("id", p.id).put("kind", p.meta.kind.name)
                    .put("name", p.meta.name).put("author", p.meta.author)
                    .put("version", p.meta.version)
                    .put("qualities", JSONArray(p.meta.qualities))
                    .put("searchTypes", JSONArray(p.meta.searchTypes))
                    .put("userVariableKeys", JSONArray(p.meta.userVariableKeys))
                    .put("capabilities", JSONArray(p.meta.capabilities.toList()))
                    .put("fileName", p.fileName).put("enabled", p.enabled)
                    .put("addedAt", p.addedAt),
            )
        }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    private fun JSONArray?.toStringList(): List<String> =
        if (this == null) emptyList()
        else (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotBlank() } }

    private companion object {
        const val KEY = "plugins"
        const val MAX_SCRIPT = 2 * 1024 * 1024
    }
}
