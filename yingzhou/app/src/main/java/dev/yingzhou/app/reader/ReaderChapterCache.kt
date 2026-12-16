package dev.yingzhou.app.reader

import android.content.Context
import dev.yingzhou.app.player.PlaybackItem
import java.io.File
import java.security.MessageDigest

/**
 * 章节离线缓存：只存已解析正文/图片列表，不存源 URL、token 与请求头。
 * 键为 sourceId+bookId+章节 token 的哈希，文件在 filesDir/reader_chapters。
 */
class ReaderChapterCache(context: Context) {
    private val dir = File(context.applicationContext.filesDir, "reader_chapters").apply { mkdirs() }

    private fun file(item: PlaybackItem): File {
        val raw = item.sourceId + "\u0000" + item.vodId + "\u0000" + item.episodeToken
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return File(dir, digest.joinToString("") { "%02x".format(it.toInt() and 255) } + ".txt")
    }

    fun has(item: PlaybackItem): Boolean = file(item).let { it.isFile && it.length() > 0 }

    fun read(item: PlaybackItem): ResolvedDocument? = try {
        val f = file(item)
        if (!f.isFile || f.length() == 0L || f.length() > MAX_BYTES) null else {
            val raw = f.readText(Charsets.UTF_8)
            val split = raw.indexOf('\n')
            if (split < 0) { f.delete(); null } else {
                val title = raw.substring(0, split)
                val body = raw.substring(split + 1)
                val document = when {
                    body.startsWith(IMAGE_MARK) -> ResolvedDocument.Images(title,
                        body.removePrefix(IMAGE_MARK).lines().filter { it.isNotBlank() })
                    body.startsWith(INCOMPLETE_MARK) ->
                        ResolvedDocument.Text(title, body.removePrefix(INCOMPLETE_MARK), incomplete = true)
                    else -> ResolvedDocument.Text(title, body)
                }
                // Poison/blank entries (failed or truncated loads from older
                // builds) must not white-screen forever: drop and refetch.
                if (isUsable(document)) document else { f.delete(); null }
            }
        }
    } catch (_: Exception) { null }

    fun write(item: PlaybackItem, document: ResolvedDocument) {
        try {
            val body = when (document) {
                is ResolvedDocument.Text ->
                    (if (document.incomplete) INCOMPLETE_MARK else "") + document.content
                is ResolvedDocument.Images -> IMAGE_MARK + document.pages.joinToString("\n")
            }
            if (body.length > MAX_CHARS || !isUsable(document)) return
            val tmp = File(dir, file(item).name + ".tmp")
            tmp.writeText(document.title.replace('\n', ' ') + "\n" + body, Charsets.UTF_8)
            if (!tmp.renameTo(file(item))) { tmp.copyTo(file(item), overwrite = true); tmp.delete() }
            prune()
        } catch (_: Exception) { /* 缓存失败不影响阅读 */ }
    }

    fun count(): Int = dir.listFiles { f -> f.name.endsWith(".txt") }?.size ?: 0
    fun bytes(): Long = dir.listFiles { f -> f.name.endsWith(".txt") }?.sumOf { it.length() } ?: 0L
    fun clear(): Int {
        var removed = 0
        dir.listFiles()?.forEach { if (it.delete()) removed++ }
        return removed
    }

    private fun prune() {
        val files = dir.listFiles { f -> f.name.endsWith(".txt") }?.sortedByDescending { it.lastModified() } ?: return
        files.drop(MAX_FILES).forEach { it.delete() }
    }

    companion object {
        /** A cached document is usable only if it has visible text or pages. */
        internal fun isUsable(document: ResolvedDocument): Boolean = when (document) {
            is ResolvedDocument.Text -> TextPagination.hasVisibleText(document.content)
            is ResolvedDocument.Images -> document.pages.any { it.isNotBlank() }
        }

        private const val IMAGE_MARK = "\u0001IMG\u0001"
        private const val INCOMPLETE_MARK = "\u0001INC\u0001"
        private const val MAX_CHARS = 2_000_000
        private const val MAX_BYTES = 8_000_000L
        private const val MAX_FILES = 600
    }
}

