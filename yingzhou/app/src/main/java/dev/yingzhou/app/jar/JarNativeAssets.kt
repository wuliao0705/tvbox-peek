package dev.yingzhou.app.jar

import android.content.Context
import java.io.File
import java.util.zip.ZipFile

/**
 * Guard 打包 JAR（如 aiwex）把 native 库放在 assets 目录的 .so 文件，DexClassLoader
 * 的 librarySearchPath 为 null 时 System.loadLibrary 找不到，Guard 初始化
 * 即失败。提取到 codeCacheDir 私有目录（按 jar 内容名隔离）并作为搜索
 * 路径；同时提供 lib<名>.so 副本，覆盖 loadLibrary 的命名约定。
 */
object JarNativeAssets {
    fun extract(context: Context, jar: File): String? = runCatching {
        val dir = File(context.codeCacheDir, "catvod-native/${jar.nameWithoutExtension}")
        var found = false
        ZipFile(jar).use { zip ->
            val entries = zip.entries().asSequence()
                .filter { !it.isDirectory && it.name.startsWith("assets/") &&
                    it.name.endsWith(".so", true) && ".." !in it.name }
                .take(16).toList()
            for (entry in entries) {
                if (entry.size > 32L * 1024 * 1024) continue
                val base = entry.name.substringAfterLast('/')
                if (base.isBlank()) continue
                dir.mkdirs()
                val bytes = zip.getInputStream(entry).use { it.readBytes() }
                if (bytes.size < 4 || bytes[0] != 0x7F.toByte() ||
                    bytes[1] != 'E'.code.toByte()) continue
                for (name in listOf(base, if (base.startsWith("lib")) base else "lib$base").distinct()) {
                    val out = File(dir, name)
                    if (!out.isFile || out.length() != bytes.size.toLong()) {
                        val stage = File.createTempFile(".so-", ".tmp", dir)
                        stage.writeBytes(bytes); stage.setReadOnly()
                        if (!stage.renameTo(out)) { stage.delete(); out.writeBytes(bytes); out.setReadOnly() }
                    }
                }
                found = true
            }
        }
        if (found) dir.absolutePath else null
    }.getOrNull()
}
