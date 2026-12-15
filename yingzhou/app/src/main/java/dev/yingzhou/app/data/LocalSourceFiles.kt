package dev.yingzhou.app.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID

internal class LocalSourceFiles(
    private val context: Context, private val validatePython: suspend (String) -> Unit,
) {
    val sourcesDir = File(context.filesDir, "sources").apply { mkdirs() }
    // Shared-delivery staging is below a private directory so an interrupted copy
    // cannot be discovered by the legacy top-level migration scan.
    private val sharedStageDir = File(sourcesDir, ".shared-stage").apply { mkdirs() }

    fun displayName(uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (column >= 0 && cursor.moveToFirst()) cursor.getString(column) else null
        }
    }.getOrNull().orEmpty()

    suspend fun fromUri(uri: Uri, kind: LocalSourceKind): Pair<File, String> {
        require(kind != LocalSourceKind.HTTP) { "HTTP 源请填写 API 地址" }
        val name = displayName(uri).ifBlank { uri.lastPathSegment.orEmpty() }
        val extension = if (kind == LocalSourceKind.PYTHON) "py" else "js"
        require(name.substringAfterLast('.', "").equals(extension, true)) { "请选择 .$extension 文件" }
        val input = context.contentResolver.openInputStream(uri) ?: error("无法读取所选文件")
        return input.use { stage(it, kind) }
    }
    suspend fun stage(input: InputStream, kind: LocalSourceKind): Pair<File, String> = stageIn(input, kind, sourcesDir)
    suspend fun stageSharedPython(input: InputStream): Pair<File, String> = stageIn(input, LocalSourceKind.PYTHON, sharedStageDir)
    private suspend fun stageIn(input: InputStream, kind: LocalSourceKind, directory: File): Pair<File, String> {
        val extension = if (kind == LocalSourceKind.PYTHON) "py" else "js"
        val pending = File(directory, ".local-${UUID.randomUUID()}.pending")
        val target = File(directory, "custom_${UUID.randomUUID()}.$extension")
        try {
            var total = 0L
            FileOutputStream(pending).use { output ->
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= 2 * 1024 * 1024) { "脚本文件超过2MiB" }
                    output.write(buffer, 0, count)
                }
                require(total > 0) { "脚本文件为空" }
                output.fd.sync()
            }
            val meta = if (kind == LocalSourceKind.PYTHON) {
                validatePython(pending.absolutePath); "全文语法检查通过，未执行脚本"
            } else {
                val text = pending.readBytes().toString(Charsets.UTF_8)
                val hint = Regex("(?:title|name|author|version)\\s*[:=]\\s*['\"]([^'\"\\r\\n]{1,120})['\"]")
                    .findAll(text).take(6).joinToString(" · ") { it.groupValues[1] }
                "仅识别脚本信息，JS 运行未启用" + if (hint.isBlank()) "" else "：$hint"
            }
            check(pending.renameTo(target)) { "无法原子保存脚本" }
            return target to meta
        } catch (e: Throwable) {
            pending.delete(); target.delete(); throw e
        }
    }
}
