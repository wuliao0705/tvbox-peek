package dev.yingzhou.app.push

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
            // 磁力参数是百分号编码不是表单编码：dn 里的 + 是字面加号，不能解成空格。
            val value = percentDecode(pair.substring(idx + 1))
            when (key) {
                "xt" -> {
                    val lower = value.lowercase()
                    when {
                        lower.startsWith("urn:btih:") -> {
                            val hash = value.substring(9)
                            val parsed = when {
                                hex40.matches(hash) -> hash.lowercase()
                                base32.matches(hash) -> base32ToHex(hash)
                                else -> return null
                            }
                            // 两个不同的 v1 hash 是拼坏的链接，不能静默以后一个为准下错资源。
                            if (v1 != null && v1 != parsed) return null
                            v1 = parsed
                        }
                        lower.startsWith("urn:btmh:") -> {
                            val hash = value.substring(9)
                            if (!btmh.matches(hash)) return null
                            val parsedV2 = hash.lowercase().removePrefix("1220")
                            // 与 v1 同口径：两个不同 v2 hash 是拼坏的链接，拒绝而非静默覆盖。
                            if (v2 != null && v2 != parsedV2) return null
                            v2 = parsedV2
                        }
                        // 其他 xt（如 urn:sha1）不作为 BT 资源标识，忽略。
                    }
                }
                "dn" -> if (name.isBlank()) name = value.trim().take(200)
                "tr" -> if (value.isNotBlank() && trackers.none {
                        it.equals(value, true) }) trackers += value.trim()
                "xl" -> length = (value.toLongOrNull() ?: 0L).coerceAtLeast(0L)
            }
        }
        if (v1 == null && v2 == null) return null
        return MagnetInfo(v1, v2, name, trackers, length)
    }

    fun isValid(input: String): Boolean = parse(input) != null

    /**
     * 公共 tracker（无 tr 的磁力只靠 DHT，国内 UDP 常被拦导致 0 连接）。
     * 注入磁力 URI 的 tr 参数，libtorrent 会同时向 tracker 与 DHT 找 peer。
     */
    val PUBLIC_TRACKERS = listOf(
        "udp://tracker.opentrackr.org:1337/announce",
        "udp://open.tracker.cl:1337/announce",
        "udp://tracker.openbittorrent.com:6969/announce",
        "udp://exodus.desync.com:6969/announce",
        "udp://tracker.torrent.eu.org:451/announce",
        "udp://open.stealth.si:80/announce",
        "udp://tracker-udp.gbitt.info:80/announce",
        "udp://explodie.org:6969/announce",
        "udp://tracker.dler.org:6969/announce",
        "udp://tracker.qu.ax:6969/announce",
        "https://tracker.gbitt.info/announce",
        "http://tracker.openbittorrent.com:80/announce",
    )

    /** 给磁力补齐公共 tracker（已有 tr 不重复添加），返回可直接喂 libtorrent 的 URI。 */
    fun withPublicTrackers(input: String): String {
        val info = parse(input) ?: return input
        val have = info.trackers.map { it.lowercase().trimEnd('/') }.toSet()
        val add = PUBLIC_TRACKERS.filter { it.lowercase().trimEnd('/') !in have }
        if (add.isEmpty()) return input
        val encoded = add.joinToString("") {
            "&tr=" + java.net.URLEncoder.encode(it, "UTF-8")
        }
        // 参数必须插在 #fragment 之前，否则 tracker 被当片段吞掉、补了等于没补。
        val trimmed = input.trim()
        val hashIdx = trimmed.indexOf('#')
        return if (hashIdx < 0) trimmed + encoded
            else trimmed.substring(0, hashIdx) + encoded + trimmed.substring(hashIdx)
    }

    /** 从整段粘贴文本里抽出第一条合法磁力链接。 */
    fun extract(text: String): String? =
        candidate.findAll(text).map {
            // 粘贴文案常带收尾标点/括号，不属于链接本体。
            it.value.trimEnd('。', '，', ',', '；', ';', ')', '）', ']', '】', '>', '」')
        }.firstOrNull { parse(it) != null }

    /** 给用户的具体拒绝原因，而不是笼统「格式无效」。 */
    fun errorMessage(input: String): String {
        val text = input.trim()
        return when {
            text.isBlank() -> "请先粘贴磁力链接，或导入 .torrent 种子文件"
            text.startsWith("thunder://", ignoreCase = true) ->
                if (decodeThunder(text) == null)
                    "迅雷链接解不出内层地址，请换磁力链接或导入 .torrent 种子文件"
                else ""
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
        if (!head.startsWith("d")) return false
        // 只扫前 64KB 找 info 键（announce 等键在前也够），不把 16MB 全转字符串；
        // 任意位置出现 "4:info" 的普通文件不再误判为种子。
        val scan = String(bytes, 0, minOf(bytes.size, 64 * 1024), Charsets.ISO_8859_1)
        return "4:info" in scan
    }

    const val MAX_TORRENT_BYTES = 16 * 1024 * 1024

    /** 百分号解码（UTF-8），+ 保持字面；坏编码原样保留不抛错。 */
    private fun percentDecode(value: String): String {
        if ('%' !in value) return value
        val out = java.io.ByteArrayOutputStream(value.length)
        var i = 0
        while (i < value.length) {
            val hex = if (value[i] == '%' && i + 2 < value.length)
                value.substring(i + 1, i + 3).toIntOrNull(16) else null
            if (hex != null) { out.write(hex); i += 3 } else {
                out.write(value[i].toString().toByteArray(Charsets.UTF_8)); i++
            }
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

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
