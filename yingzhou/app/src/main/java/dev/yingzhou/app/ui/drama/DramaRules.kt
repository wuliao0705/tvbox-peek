package dev.yingzhou.app.ui.drama

import dev.yingzhou.app.data.PlayGroup
import dev.yingzhou.app.data.Vod
import java.io.File
import java.security.MessageDigest

/** Recognition is independent of a renamed file, site alias, or current homepage. */
internal object DramaRules {
    const val RED = "hongguo"
    const val BUILTIN = "builtin"
    private const val redHash = "a8189a261b40c429043162650119b133e4f6b3128a869d742f001a27c0f764a2"
    private val adapters = listOf(BUILTIN to Regex("映舟内置短剧"), RED to Regex("短剧·正经·红果短剧"))
    fun adapter(header: String, digest: String): String? = if (digest == redHash) RED
        else adapters.firstOrNull { it.second.containsMatchIn(header.take(2048)) }?.first
    fun inspect(file: File): Pair<String, String>? = runCatching {
        if (!file.isFile || file.length() !in 1L..2097152L) return null
        val bytes = file.readBytes()
        val header = String(bytes, 0, minOf(4096, bytes.size), Charsets.UTF_8)
        if (!header.contains("红果短剧") && !header.contains("映舟内置短剧")) return null
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val kind = adapter(header, digest) ?: return null
        kind to digest
    }.getOrNull()
    fun isBundledRevision(hash: String) = hash == redHash
    fun isBuiltin(adapter: String) = adapter == BUILTIN
    fun cards(items: List<Vod>) = items.filter { it.vodId.isNotBlank() && it.vodName.isNotBlank() }.distinctBy { it.vodId }
    fun initial(groups: List<PlayGroup>, savedLine: Int, savedIndex: Int, savedToken: String): Pair<Int, Int>? {
        if (savedToken.isNotBlank() && groups.getOrNull(savedLine)?.episodes?.getOrNull(savedIndex)?.url == savedToken)
            return savedLine to savedIndex
        groups.forEachIndexed { line, group ->
            val index = group.episodes.indexOfFirst { it.url.isNotBlank() }
            if (index >= 0) return line to index
        }
        return null
    }
    fun position(exact: Boolean, position: Long, duration: Long) =
        if (exact && position > 0L && (duration <= 0L || position < duration - 1500L)) position else 0L
    fun page(previous: List<Vod>, incoming: List<Vod>, more: Boolean, page: Int, requested: Int): Pair<List<Vod>, Boolean> {
        val result = cards(previous + incoming)
        return result to (more && result.size > previous.size && page >= requested && page < Int.MAX_VALUE)
    }
}
