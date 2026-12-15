package dev.yingzhou.app.importing

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Properties
import java.util.UUID

/** Platform-free private staging and durable per-delivery journal. No URI or Python execution. */
internal class PythonImportSession private constructor(val dir: File, val items: MutableList<Item>, var acknowledged: Boolean = false) {
    data class Item(val name: String, val token: String, var status: String = "READING", var detail: String = "等待读取")
    data class Attachment(val name: () -> String, val open: () -> InputStream)
    val id: String get() = dir.name
    fun file(index: Int): File = File(dir, "$index.py")

    @Synchronized fun persist() {
        val properties = Properties().apply {
            setProperty("schema", "2")
            setProperty("acknowledged", acknowledged.toString())
            setProperty("count", items.size.toString())
            items.forEachIndexed { i, item ->
                setProperty("$i.name", item.name); setProperty("$i.token", item.token)
                setProperty("$i.status", item.status); setProperty("$i.detail", item.detail)
            }
        }
        val pending = File(dir, "journal.pending")
        FileOutputStream(pending).use { properties.store(it, null); it.fd.sync() }
        check(pending.renameTo(File(dir, "journal"))) { "无法保存导入进度" }
    }

    fun capture(attachments: List<Attachment>, cancelled: () -> Boolean = { false }, changed: () -> Unit = {}) {
        var total = 0L
        attachments.take(MAX_FILES).forEachIndexed { index, attachment ->
            val item = items[index]
            try {
                check(!cancelled()) { "已取消" }
                val reportedName = attachment.name()
                items[index] = item.copy(name = reportedName.take(180).map { if (it.isISOControl()) '�' else it }.joinToString(""))
                requirePythonName(reportedName)
                // Names are only labels; disk filenames are generated numeric/UUID identities.
                val current = items[index]
                var bytes = 0L
                attachment.open().use { input ->
                    FileOutputStream(file(index)).use { output ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            check(!cancelled()) { "已取消" }
                            val read = input.read(buffer)
                            if (read < 0) break
                            bytes += read; total += read
                            require(bytes <= MAX_BYTES) { "脚本文件超过2MiB" }
                            require(total <= MAX_TOTAL_BYTES) { "本次分享读取总量超过16MiB" }
                            output.write(buffer, 0, read)
                        }
                        require(bytes > 0) { "脚本文件为空" }
                        output.fd.sync()
                    }
                }
                current.status = "STAGED"; current.detail = "已读取，等待确认（$bytes 字节）"
            } catch (e: Exception) {
                file(index).delete()
                items[index].status = if (cancelled()) "CANCELLED" else "FAILED"
                items[index].detail = if (cancelled()) "已取消" else failure(e)
            }
            persist(); changed()
        }
    }

    /** Retrying a crash after metadata commit is safe: token is also a unique store sourceKey. */
    suspend fun commit(import: suspend (File, String, String) -> Unit, cancelled: () -> Boolean = { false }, changed: () -> Unit = {}) {
        items.forEachIndexed { index, item ->
            if (item.status != "STAGED") return@forEachIndexed
            if (cancelled()) { item.status = "CANCELLED"; item.detail = "已取消" }
            else try {
                item.detail = "正在校验并保存…"; changed()
                import(file(index), item.name.dropLast(3).take(120), item.token)
                item.status = "SUCCESS"; item.detail = "导入成功，已加入自定义本地源"
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Preserve STAGED and the delivery key: commit may already have crossed the durable boundary.
                persist(); throw e
            } catch (e: Exception) { item.status = "FAILED"; item.detail = failure(e) }
            persist(); file(index).delete(); changed()
        }
    }

    fun cancel() {
        items.forEachIndexed { index, item ->
            if (item.status in setOf("READING", "STAGED")) {
                item.status = "CANCELLED"; item.detail = "已取消"; file(index).delete()
            }
        }
        persist()
    }

    fun acknowledge() {
        cancel()
        acknowledged = true
        persist()
    }

    companion object {
        const val MAX_FILES = 16
        const val MAX_BYTES = 2L * 1024 * 1024
        const val MAX_TOTAL_BYTES = 16L * 1024 * 1024
        fun requirePythonName(name: String): String {
            require(name.length in 4..163 && name.none { it.isISOControl() || it in "/\\:" }) { "文件名无效，拒绝路径或控制字符" }
            require(name.endsWith(".py", true) && name.dropLast(3).isNotBlank() && name.dropLast(3) !in setOf(".", "..")) { "仅支持 .py 文件" }
            return name
        }
        fun create(root: File, count: Int): PythonImportSession {
            val id = UUID.randomUUID().toString()
            val dir = File(root, id).apply { check(mkdirs()) { "无法创建私有暂存目录" } }
            val items = (0 until minOf(count, MAX_FILES)).map { Item("文件 ${it + 1}", "shared_${id}_$it") }.toMutableList()
            if (count > MAX_FILES) items += Item("超出数量限制", "", "FAILED", "每次最多16项，超出部分未读取（共$count 项）")
            if (count == 0) items += Item("未收到附件", "", "FAILED", "请分享或打开 .py 文件；不导入普通文本")
            return PythonImportSession(dir, items).also { it.persist() }
        }
        /** Discover private unfinished deliveries even when Android has no saved Bundle. */
        fun pendingIds(root: File): List<String> = root.listFiles().orEmpty().filter { dir ->
            dir.isDirectory && runCatching {
                UUID.fromString(dir.name).toString() == dir.name &&
                    Properties().apply { File(dir, "journal").inputStream().use { load(it) } }.let { p ->
                        if (p.getProperty("schema") == "2") p.getProperty("acknowledged") != "true"
                        else (0 until p.getProperty("count").toInt()).any { p.getProperty("$it.status") in setOf("READING", "STAGED") }
                    }
            }.getOrDefault(false)
        }.sortedBy { it.lastModified() }.map { it.name }

        fun restore(root: File, id: String): PythonImportSession {
            require(runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)) { "导入会话无效" }
            val dir = File(root, id)
            val properties = Properties().apply { File(dir, "journal").inputStream().use { load(it) } }
            val count = properties.getProperty("count").toInt().also { require(it in 1..MAX_FILES + 1) }
            val items = (0 until count).map { i ->
                Item(properties.getProperty("$i.name"), properties.getProperty("$i.token"),
                    properties.getProperty("$i.status"), properties.getProperty("$i.detail")).apply {
                    if (status == "READING") { status = "FAILED"; detail = "读取被中断，请重新分享文件"; File(dir, "$i.py").delete() }
                }
            }.toMutableList()
            return PythonImportSession(dir, items, properties.getProperty("acknowledged") == "true").also { it.persist() }
        }
        private fun failure(e: Exception): String = when (e) {
            is SecurityException -> "临时读取授权不可用，请重新分享文件"
            is java.io.FileNotFoundException -> "无法读取文件，请重新分享"
            else -> e.message?.take(180) ?: "读取或导入失败"
        }
    }
}
