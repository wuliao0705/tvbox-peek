package dev.yingzhou.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/** Platform-free production metadata logic, exercised by the offline JVM fixtures. */
internal class LocalSourceMetadata {
    var state = LocalSourceState()
    val tombstones = linkedSetOf<String>()

    /**
     * 损坏/不认识的单条记录原文（优化23 隔离）：一条坏记录（新版枚举、
     * 字段缺失、身份重复）不再拖垮全部自定义源；坏条跳过但原文随每次
     * 落盘原样保留，不被后续正常写入永久覆盖，升级/恢复后仍可抢救。
     */
    private val quarantined = mutableListOf<Any>()
    val quarantinedCount: Int get() = quarantined.size

    fun read(text: String) {
        val root = JSONObject(text)
        require(root.getInt("version") == 1) { "自定义源元数据版本不支持" }
        val records = root.getJSONArray("entries")
        val entries = mutableListOf<LocalSource>()
        val seenIds = mutableSetOf<String>()
        quarantined.clear()
        for (i in 0 until records.length()) {
            val raw = records.opt(i)
            val decoded = (raw as? JSONObject)?.let {
                runCatching { LocalSourceJson.decode(it) }.getOrNull()
            }
            // 解不出或身份与已保留条目重复：隔离原文，其余源照常可用。
            if (decoded == null || !seenIds.add(decoded.id)) {
                if (raw != null && raw != JSONObject.NULL) quarantined.add(raw)
            } else entries.add(decoded)
        }
        val deleted = root.optJSONArray("tombstones") ?: JSONArray()
        tombstones.clear()
        repeat(deleted.length()) {
            (deleted.opt(it) as? String)?.let { tombstone -> tombstones.add(tombstone) }
        }
        val selected = root.optString("selectedId").takeIf { id -> entries.any { it.id == id } }.orEmpty()
        val warning = if (quarantined.isEmpty()) "" else
            "有 ${quarantined.size} 条自定义源记录损坏或不被当前版本认识，已隔离保留原文，" +
                "其余站源可正常使用；升级或恢复备份后重启可再尝试读取。"
        state = LocalSourceState(entries, root.optString("groupName", "我的自定义源"),
            selected, true, warning = warning)
    }
    // Version 1's existing array order is the sort order. Never sort records here or on read/migrate.
    fun json(next: LocalSourceState = state, deleted: Set<String> = tombstones): String = JSONObject().apply {
        put("version", 1); put("groupName", next.groupName); put("selectedId", next.selectedId)
        put("entries", JSONArray().apply {
            next.entries.forEach { put(LocalSourceJson.encode(it)) }
            quarantined.forEach { put(it) }
        })
        put("tombstones", JSONArray(deleted.toList()))
    }.toString()

    fun migrate(files: List<File>, activePath: String, extend: (String) -> String): LocalSourceState {
        val paths = state.entries.map { File(it.path).absolutePath }.toSet()
        val now = System.currentTimeMillis()
        val added = files.filter { it.isFile && it.extension.equals("py", true) }
            .filter { it.absolutePath !in tombstones && it.absolutePath !in paths }.map { file ->
                LocalSource(id = "custom:${UUID.randomUUID()}", name = file.nameWithoutExtension,
                    kind = LocalSourceKind.PYTHON, path = file.absolutePath, extString = extend(file.absolutePath),
                    createdAt = file.lastModified().takeIf { it > 0 } ?: now, updatedAt = now,
                    sourceKey = hash(file.canonicalPath).take(32))
            }
        val entries = state.entries + added
        val selected = state.selectedId.ifBlank { entries.firstOrNull { it.path == activePath }?.id.orEmpty() }
        return state.copy(entries = entries, selectedId = selected, loaded = true, error = "")
    }
    fun draftRecord(draft: LocalSourceDraft, path: String = "", meta: String = "", old: LocalSource? = null): LocalSource {
        LocalSourceJson.validate(draft)
        require(old == null || old.kind == draft.kind) { "请用新记录导入不同源类型" }
        val id = old?.id ?: "custom:${UUID.randomUUID()}"
        val key = draft.sourceKey.trim().ifBlank { old?.sourceKey ?: "local_${id.substringAfter(':').replace("-", "")}" }
        require(state.entries.none { it.id != old?.id && it.sourceKey == key }) { "key 已被使用，请换一个（重名不会覆盖原源）" }
        val now = System.currentTimeMillis()
        return LocalSource(id, draft.name.trim(), draft.kind, path.ifBlank { old?.path.orEmpty() },
            draft.url.trim(), draft.extString, draft.headerJSON.ifBlank { "{}" }, old?.createdAt ?: now,
            now, key, draft.httpKind, meta.ifBlank { old?.scriptMeta.orEmpty() })
    }
    companion object {
        fun hash(text: String): String = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
            .joinToString("") { "%02x".format(it.toInt() and 255) }
    }
}
