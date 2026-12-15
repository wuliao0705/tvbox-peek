package dev.yingzhou.app.player

import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Fail closed: only this audited source revision has self-contained episode metadata.
 * Never cache signed URLs or share a Spider with browsing/another playback lease.
 */
internal object PlaybackPreparationPolicy {
    // 短剧·正经·红果短剧有弹幕.py v2.1.0, exact revision; self-contained metadata checked below.
    private const val HONGGUO_SHA256 = "a8189a261b40c429043162650119b133e4f6b3128a869d742f001a27c0f764a2"
    private const val HONGGUO_BYTES = 288132L
    private val episode = Regex("mc-episode-v1:[0-9]{1,30}:(auto|1080|720|540|480|360):([0-9]{1,30}):([0-9]{1,7})")

    suspend fun requiresDetail(path: String, token: String, vodId: String): Boolean {
        val match = episode.matchEntire(token) ?: return true
        val sid = match.groupValues[2]
        val duration = match.groupValues[3].toLongOrNull() ?: return true
        if (sid != vodId.removePrefix("hg-series-v1:") || duration !in 1L..7_200_000L) return true
        // Hash every eligible request on IO. No path/mtime cache can accidentally bless a
        // replaced stateful source; filename, display name and token prefix alone prove nothing.
        return withContext(Dispatchers.IO) {
            try {
                val file = File(path)
                if (!file.isFile || file.length() != HONGGUO_BYTES) return@withContext true
                val digest = MessageDigest.getInstance("SHA-256")
                file.inputStream().use { input ->
                    val buffer = ByteArray(8192)
                    var remaining = HONGGUO_BYTES
                    while (remaining > 0) {
                        val n = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                        if (n < 0) return@withContext true
                        digest.update(buffer, 0, n)
                        remaining -= n
                    }
                    if (input.read() != -1) return@withContext true
                }
                val hash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
                hash != HONGGUO_SHA256
            } catch (_: java.io.IOException) { true }
              catch (_: SecurityException) { true }
        }
    }
}
