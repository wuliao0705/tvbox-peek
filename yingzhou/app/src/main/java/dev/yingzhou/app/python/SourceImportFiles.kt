package dev.yingzhou.app.python

// 作者：无聊
import java.io.File
import java.io.InputStream

/** Content URI transport and atomic private-file staging; Python parses the full text. */
object SourceImportFiles {
    const val MAX_BYTES: Long = 2L * 1024 * 1024

    fun copyBounded(input: InputStream, target: File): Long {
        var copied = 0L
        target.outputStream().use { output ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                copied += count
                require(copied <= MAX_BYTES) { "Python源文件超过2MiB" }
                output.write(buffer, 0, count)
            }
        }
        require(copied > 0L) { "所选源文件为空" }
        return copied
    }

    fun safeName(name: String): String {
        val base = name.substringAfterLast('/').substringAfterLast('\\')
        // Preserve Chinese names and middot. Only strip path/control characters.
        val cleaned = base.map { if (it.code < 32 || it.code == 127 || it in "<>:\"|?*") '_' else it }
            .joinToString("").trim().trimEnd('.')
        val result = cleaned.takeIf { it.isNotBlank() && it != "." && it != ".." } ?: "imported.py"
        return if (result.endsWith(".py", ignoreCase = true)) result.dropLast(3) + ".py" else "$result.py"
    }

    fun commit(staged: File, destination: File) {
        require(staged.parentFile?.canonicalFile == destination.parentFile?.canonicalFile) { "暂存文件应与目标同目录" }
        check(staged.renameTo(destination)) { "保存源文件失败，原文件已保留" }
    }
}
