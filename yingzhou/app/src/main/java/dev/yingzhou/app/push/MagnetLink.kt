package dev.yingzhou.app.push

import java.net.URLDecoder
import java.util.Base64

/**
 * 磁力链接解析与校验（纯逻辑，可单测）。
 *
 * 支持 BEP9/BEP52：xt=urn:btih:<40位hex|32位base32>（v1）、
 * xt=urn:btmh:<1220+64位hex multihash>（v2，sha2-256），混合种子两者可并存；
 * dn 显示名、tr tracker、xl 大小。非法 hash 在进入下载流程前就拒绝，
 * 不再只验 "magnet:" 前缀。ed2k 明确不路由到 BT；thunder:// 先解出内层地址再分流。
 */
data class MagnetInfo(
    val infoHashV1Hex: String? = null,
    val infoHashV2Hex: String? = null,
    val displayName: String = "",
    val trackers: List<String> = emptyList(),
    val exactLength: Long = 0,
) {
    /** 缓存目录键：同一资源重复打开复用已下载 piece。 */
    val cacheKey: String get() = infoHashV1Hex ?: "v2-$infoHashV2Hex"
}

object MagnetLink {
    private val candidate = Regex("(?i)magnet:\\?[^\\s\"'<>]+")
    private val hex40 = Regex("[0-9a-fA-F]{40}")
    private val base32 = Regex("[A-Za-z2-7]{32}")
    private val btmh = Regex("(?i)1220[0-9a-f]{64}")

    fun parse(input: String): MagnetInfo? {
        val text = input.trim()
        if (!text.startsWith("magnet:?", ignoreCase = true)) return null
        val query = text.substringAfter('?', "")
        if (query.isBlank()) return null
        var v1: String? = null
        var v2: String? = null
        var name = ""
        var length = 0L
        val trackers = mutableListOf<String>()
        for (pair in query.split('&')) {
            val idx = pair.indexOf('=')
            if (idx <= 0) continue
            val key = pair.substring(0, idx).lowercase()
            val value = runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }
                .getOrDefault(pair.substring(idx + 1))
            when (key) {
                "xt" -> {
                    val lower = value.lowercase()
                    when {
                        lower.startsWith("urn:btih:") -> {
                            val hash = value.substring(9)
                            v1 = when {
                                hex40.matches(hash) -> hash.lowercase()
                                base32.matches(hash) -> base32ToHex(hash)
                                else -> return null
                            }
                        }
                        lower.startsWith("urn:btmh:") -> {
                            val hash = value.substring(9)
                            if (!btmh.matches(hash)) return null
                            v2 = hash.lowercase().removePrefix("1220")
                        }
                        // 其他 xt（如 urn:sha1）不作为 BT 资源标识，忽略。
                    }
                }
                "dn" -> name = value
                "tr" -> if (value.isNotBlank()) trackers += value
                "xl" -> length = value.toLongOrNull() ?: 0L
            }
        }
        if (v1 == null && v2 == null) return null
        return MagnetInfo(v1, v2, name, trackers, length)
    }

    fun isValid(input: String): Boolean = parse(input) != null

    /** 从整段粘贴文本里抽出第一条合法磁力链接。 */
    fun extract(text: String): String? =
        candidate.findAll(text).firstOrNull { parse(it.value) != null }?.value

    /** 给用户的具体拒绝原因，而不是笼统「格式无效」。 */
    fun errorMessage(input: String): String {
        val text = input.trim()
        return when {
            text.startsWith("ed2k://", ignoreCase = true) ->
                "电驴（ed2k）链接暂不支持，请换磁力链接或导入 .torrent 种子文件"
            !text.startsWith("magnet:", ignoreCase = true) ->
                "请输入 magnet:?xt=urn:btih:… 磁力链接，或导入 .torrent 种子文件"
            parse(text) == null ->
                "磁力链接的 infohash 无效（须为 40 位 hex、32 位 base32 或 v2 btmh），请检查链接是否完整"
            else -> ""
        }
    }

    /** thunder://<base64(AA+内层地址+ZZ)> 解出内层地址，失败返回 null。 */
    fun decodeThunder(input: String): String? {
        val text = input.trim()
        if (!text.startsWith("thunder://", ignoreCase = true)) return null
        val decoded = runCatching {
            String(Base64.getDecoder().decode(text.substring(10).trim()), Charsets.UTF_8)
        }.getOrNull() ?: return null
        val inner = decoded.removePrefix("AA").removeSuffix("ZZ").trim()
        return inner.takeIf { it.startsWith("magnet:", true) || it.startsWith("http", true) || it.startsWith("ed2k://", true) }
    }

    fun isEd2k(input: String): Boolean = input.trim().startsWith("ed2k://", ignoreCase = true)

    /** .torrent 文件嗅探：bencode 字典且含 info 键；限长防误选大文件。 */
    fun isTorrentBytes(bytes: ByteArray): Boolean {
        if (bytes.size < 32 || bytes.size > MAX_TORRENT_BYTES) return false
        val head = String(bytes, 0, minOf(bytes.size, 4096), Charsets.ISO_8859_1)
        return head.startsWith("d") && "4:info" in String(bytes, Charsets.ISO_8859_1)
    }

    const val MAX_TORRENT_BYTES = 16 * 1024 * 1024

    private fun base32ToHex(value: String): String? {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        var buffer = 0
        var bits = 0
        val out = StringBuilder()
        for (ch in value.uppercase()) {
            val v = alphabet.indexOf(ch)
            if (v < 0) return null
            buffer = (buffer shl 5) or v
            bits += 5
            if (bits >= 8) {
                bits -= 8
                out.append("%02x".format((buffer shr bits) and 0xFF))
            }
        }
        return out.toString().takeIf { it.length == 40 }
    }
}
