package dev.yingzhou.app.reader

import java.io.File

/** Explicit source identity wins over incidental protocol strings; mixed sources stay on Home. */
object ReadingSourceClassifier {
    enum class Group { NOVEL, MIXED, OTHER }
    private val identity = Regex("(?:阅读|小说|聚合|影视|漫画|图集)·(?:正经|涩涩)·[^\\\"'\\r\\n]{1,90}")
    fun classify(name: String, fileName: String = "", source: String = ""): Group {
        val declared = buildList {
            add(name.trim().removeSuffix(".py")); add(fileName.substringAfterLast('/').removeSuffix(".py"))
            // getName literals and file-header canonical names survive user-assigned aliases.
            val header = source.take(8192)
            identity.findAll(header).take(8).forEach { add(it.value.trim()) }
            val method = Regex("(?s)def\\s+getName\\s*\\([^)]*\\).*?(?=\\n\\s*def |\\z)").find(source)?.value.orEmpty().take(4096)
            identity.findAll(method).take(4).forEach { add(it.value.trim()) }
        }.filter { it.isNotBlank() }
        if (declared.any { it.startsWith("聚合·") }) return Group.MIXED
        val hasText = "novel://" in source
        val hasImages = Regex("(?:pics?|manga|mange)://", RegexOption.IGNORE_CASE).containsMatchIn(source)
        val hasVideo = Regex("[\\\"'][^\\\"'\\r\\n]*\\.(?:m3u8|mp4|mpd)(?:[?\\\"'])", RegexOption.IGNORE_CASE).containsMatchIn(source)
        if (hasText && (hasImages || hasVideo)) return Group.MIXED
        if (declared.any { it.startsWith("阅读·") || it.startsWith("小说·") }) return Group.NOVEL
        // Imported files have stable UUID paths and may have user-assigned names.
        // A plain getName such as 夜读小说 is sufficient only with a text-only protocol.
        val method = Regex("(?ms)^\\s*def\\s+getName\\s*\\([^)]*\\)\\s*:\\s*\\n(.*?)(?=^\\s*def\\s|\\z)")
            .find(source)?.value.orEmpty().take(4096)
        val label = Regex("return\\s+[\\\"']([^\\\"'\\r\\n]+)[\\\"']").find(method)?.groupValues?.get(1).orEmpty()
        if (hasText && !hasImages && !hasVideo && (label.contains("小说") || label.startsWith("阅读"))) return Group.NOVEL
        return Group.OTHER
    }
    fun local(name: String, path: String): Group {
        val file = File(path)
        val source = runCatching {
            if (!file.isFile || file.length() > 2L * 1024 * 1024) ""
            else file.inputStream().use { input ->
                val buffer = ByteArray(128 * 1024)
                var total = 0
                while (total < buffer.size) {
                    val n = input.read(buffer, total, buffer.size - total)
                    if (n < 0) break
                    total += n
                }
                String(buffer, 0, total, Charsets.UTF_8)
            }
        }.getOrDefault("")
        return classify(name, file.name, source)
    }
}
