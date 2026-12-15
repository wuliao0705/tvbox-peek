package dev.yingzhou.app.reader.legado

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.security.DigestInputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import kotlinx.coroutines.ensureActive

internal class ImportArchiveException(cause: Exception) : IOException("本地 JSON 书源库异常，已阻止覆盖。请保留原文件并检查存储空间。", cause)

/** A single commit point for a whole selection. Length-prefixed UTF-8 objects + SHA-256. */
internal class ImportArchive(private val dir: File) {
    private val file = File(dir, "sources.dat")
    private val maxBytes = 24 * 1024 * 1024L

    fun load(): Map<String, ImportRecord> {
        if (!file.exists()) return emptyMap()
        try {
            check(file.length() in 36..maxBytes)
            val result = linkedMapOf<String, ImportRecord>()
            val hash = MessageDigest.getInstance("SHA-256")
            DataInputStream(DigestInputStream(file.inputStream().buffered(), hash)).use { input ->
                repeat(input.readInt().also { check(it in 0..IMPORT_COUNT) }) {
                    val size = input.readInt()
                    check(size in 2..IMPORT_BYTES)
                    val text = ByteArray(size).also { input.readFully(it) }.decodeToString(throwOnInvalidSequence = true)
                    val row = parseReadingJson(text).rows.single()
                    check(result.put(row.source.id, row) == null)
                }
                val digest = hash.digest()
                check(digest.contentEquals(ByteArray(32).also { input.readFully(it) }) && input.read() == -1)
            }
            return result
        } catch (e: Exception) {
            throw ImportArchiveException(e)
        }
    }

    suspend fun replace(old: Map<String, ImportRecord>, rows: Map<String, ImportRecord>) {
        require(rows.size <= IMPORT_COUNT) { "最多保存 $IMPORT_COUNT 个 JSON 书源" }
        check(dir.isDirectory || dir.mkdirs()) { "无法建立私有书源目录" }
        check(load() == old) { "书源库已变动，请重启后再试" }
        val tmp = File.createTempFile("import", ".tmp", dir)
        try {
            val hash = MessageDigest.getInstance("SHA-256")
            tmp.outputStream().use { out ->
                val sink = DataOutputStream(DigestOutputStream(out, hash))
                sink.writeInt(rows.size)
                for (row in rows.values) {
                    val data = row.json.encodeToByteArray(throwOnInvalidSequence = true)
                    require(data.size <= IMPORT_BYTES) { IMPORT_LIMIT }
                    require(sink.size() + data.size + 36 <= maxBytes) { "JSON 书源库超过 24 MiB，请先清理不用的书源" }
                    sink.writeInt(data.size)
                    sink.write(data)
                }
                sink.flush()
                out.write(hash.digest())
                out.fd.sync()
            }
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            check(tmp.renameTo(file)) { "无法替换书源库，旧数据未更改" }
        } catch (e: IOException) {
            throw IOException("书源保存失败，请检查可用空间。旧数据未更改。", e)
        } finally {
            tmp.delete()
        }
    }
}
