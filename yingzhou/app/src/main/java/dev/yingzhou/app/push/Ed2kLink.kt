package dev.yingzhou.app.push

/**
 * ed2k（eDonkey2000）链接解析与分块规则（纯逻辑，可单测）。
 *
 * 形态：ed2k://|file|<文件名>|<大小>|<32位hex MD4 根哈希>|
 *       [p=<分块哈希冒号串>|][h=<AICH根哈希>|][s=<来源IP:端口>|]/
 * 机制学习：jed2k/FluxDown 的 server+Kad 找源、MD4 校验、首尾块优先预览；
 * 本实现只学机制不并代码（对方 GPL/AGPL 系）。
 */
data class Ed2kInfo(
    val name: String,
    val size: Long,
    val hashHex: String,
    val partHashes: List<String> = emptyList(),
    val aichHash: String = "",
    val sources: List<String> = emptyList(),
) {
    val hashBytes: ByteArray get() = hashHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    val partCount: Int get() = Ed2kLink.partCount(size)
    val cacheKey: String get() = "ed2k-$hashHex"
    val extension: String get() = name.substringAfterLast('.', "").lowercase()
}

object Ed2kLink {
    /** eDonkey 分块大小 9500 KiB；请求块 180 KiB（协议惯例）。 */
    const val PART_SIZE = 9_728_000L
    const val BLOCK_SIZE = 184_320L
    private val hex32 = Regex("[0-9a-fA-F]{32}")
    private val candidate = Regex("(?i)ed2k://\\|file\\|[^\\s\"'<>]+")

    fun partCount(size: Long): Int =
        if (size <= 0) 0 else ((size + PART_SIZE - 1) / PART_SIZE).toInt()

    fun parse(input: String): Ed2kInfo? {
        val text = input.trim()
        if (!text.startsWith("ed2k://|file|", ignoreCase = true)) return null
        // 文件名本身不含 '|'（协议分隔符），按段切分。
        val body = text.substring("ed2k://|file|".length).trimEnd('/')
        val parts = body.split('|')
        if (parts.size < 3) return null
        val name = dev.yingzhou.app.data.UrlCodec.percentDecode(parts[0]).trim()
            .substringAfterLast('/').substringAfterLast('\\')
        val size = parts[1].trim().toLongOrNull() ?: return null
        val hash = parts[2].trim()
        if (name.isBlank() || size <= 0 || !hex32.matches(hash)) return null
        var partHashes = emptyList<String>()
        var aich = ""
        val sources = mutableListOf<String>()
        for (extra in parts.drop(3)) {
            val e = extra.trim()
            when {
                e.startsWith("p=", true) -> {
                    val list = e.substring(2).split(':').map { it.trim() }
                    // 分块哈希个数必须与文件大小推出的分块数一致，拼坏链接拒绝。
                    if (list.all { hex32.matches(it) } && list.size == partCount(size))
                        partHashes = list.map { it.lowercase() }
                }
                e.startsWith("h=", true) -> aich = e.substring(2).trim().take(64)
                e.startsWith("s=", true) -> {
                    val src = dev.yingzhou.app.data.UrlCodec.percentDecode(e.substring(2)).trim()
                    if (src.matches(Regex("[0-9a-zA-Z.\\-]+:\\d{1,5}"))) sources += src
                }
            }
        }
        return Ed2kInfo(name, size, hash.lowercase(), partHashes, aich, sources.distinct())
    }

    fun isValid(input: String): Boolean = parse(input) != null

    /** 从整段粘贴文本抽第一条合法 ed2k。 */
    fun extract(text: String): String? =
        candidate.findAll(text).map {
            it.value.trimEnd('。', '，', ',', '；', ';', ')', '）', ']', '】', '>', '」')
        }.firstOrNull { parse(it) != null }

    fun errorMessage(input: String): String {
        val text = input.trim()
        return when {
            text.isBlank() -> "请先粘贴 ed2k 链接"
            !text.startsWith("ed2k://", true) -> "请输入 ed2k://|file|文件名|大小|哈希|/ 链接"
            parse(text) == null ->
                "ed2k 链接无效（须含文件名、大小与 32 位 hex 哈希），请检查链接是否完整"
            else -> ""
        }
    }

    fun describe(info: Ed2kInfo): String =
        "${info.name} · ${TorrentCacheManager.formatBytes(info.size)} · ${info.partCount} 个分块"

    /**
     * 下载优先序：播放头所在块 → 首块 → 尾块（moov 索引）→ 顺序向后 →
     * 其余按序。seek 时以新播放头重排，旧位置不再抢带宽。
     */
    fun partPriority(size: Long, playhead: Long): List<Int> {
        val count = partCount(size)
        if (count == 0) return emptyList()
        val head = (playhead.coerceIn(0, size - 1) / PART_SIZE).toInt()
        val out = LinkedHashSet<Int>()
        out += head
        if (head + 1 < count) out += head + 1
        out += 0
        out += count - 1
        for (i in head until count) out += i
        for (i in 0 until count) out += i
        return out.toList()
    }

    /** 块内请求窗：从 offset 起顺序请求，单请求至多 3 块（协议上限）。 */
    fun requestBlocks(size: Long, offset: Long, have: (Long, Long) -> Boolean): List<Pair<Long, Long>> {
        val out = mutableListOf<Pair<Long, Long>>()
        var pos = offset.coerceIn(0, maxOf(0, size - 1))
        while (out.size < 3 && pos < size) {
            val end = minOf(pos + BLOCK_SIZE, size)
            if (!have(pos, end)) out += pos to end
            pos = end
            // 已有块跳过继续找缺口，但扫描不无限延伸。
            if (pos - offset > BLOCK_SIZE * 12) break
        }
        return out
    }
}

/** MD4（RFC 1320）：eDonkey 根哈希/分块哈希校验，JCA 无此算法故纯实现。 */
object Md4 {
    fun digest(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): ByteArray {
        var a = 0x67452301; var b = 0xefcdab89.toInt(); var c = 0x98badcfe.toInt(); var d = 0x10325476
        val padded = run {
            val rem = (length + 9) % 64
            val total = length + 9 + if (rem == 0) 0 else 64 - rem
            val buf = ByteArray(total)
            System.arraycopy(data, offset, buf, 0, length)
            buf[length] = 0x80.toByte()
            val bits = length.toLong() * 8
            for (i in 0 until 8) buf[total - 8 + i] = (bits shr (8 * i)).toByte()
            buf
        }
        val x = IntArray(16)
        fun f(x: Int, y: Int, z: Int) = (x and y) or (x.inv() and z)
        fun g(x: Int, y: Int, z: Int) = (x and y) or (x and z) or (y and z)
        fun h(x: Int, y: Int, z: Int) = x xor y xor z
        fun rol(v: Int, s: Int) = (v shl s) or (v ushr (32 - s))
        var block = 0
        while (block < padded.size) {
            for (i in 0 until 16) {
                val j = block + i * 4
                x[i] = (padded[j].toInt() and 0xFF) or ((padded[j + 1].toInt() and 0xFF) shl 8) or
                    ((padded[j + 2].toInt() and 0xFF) shl 16) or ((padded[j + 3].toInt() and 0xFF) shl 24)
            }
            val aa = a; val bb = b; val cc = c; val dd = d
            val s1 = intArrayOf(3, 7, 11, 19)
            for (i in 0 until 16) {
                val k = i; val s = s1[i % 4]
                when (i % 4) {
                    0 -> a = rol(a + f(b, c, d) + x[k], s)
                    1 -> d = rol(d + f(a, b, c) + x[k], s)
                    2 -> c = rol(c + f(d, a, b) + x[k], s)
                    else -> b = rol(b + f(c, d, a) + x[k], s)
                }
            }
            val s2 = intArrayOf(3, 5, 9, 13)
            val order2 = intArrayOf(0, 4, 8, 12, 1, 5, 9, 13, 2, 6, 10, 14, 3, 7, 11, 15)
            for (i in 0 until 16) {
                val k = order2[i]; val s = s2[i % 4]
                when (i % 4) {
                    0 -> a = rol(a + g(b, c, d) + x[k] + 0x5a827999, s)
                    1 -> d = rol(d + g(a, b, c) + x[k] + 0x5a827999, s)
                    2 -> c = rol(c + g(d, a, b) + x[k] + 0x5a827999, s)
                    else -> b = rol(b + g(c, d, a) + x[k] + 0x5a827999, s)
                }
            }
            val s3 = intArrayOf(3, 9, 11, 15)
            val order3 = intArrayOf(0, 8, 4, 12, 2, 10, 6, 14, 1, 9, 5, 13, 3, 11, 7, 15)
            for (i in 0 until 16) {
                val k = order3[i]; val s = s3[i % 4]
                when (i % 4) {
                    0 -> a = rol(a + h(b, c, d) + x[k] + 0x6ed9eba1, s)
                    1 -> d = rol(d + h(a, b, c) + x[k] + 0x6ed9eba1, s)
                    2 -> c = rol(c + h(d, a, b) + x[k] + 0x6ed9eba1, s)
                    else -> b = rol(b + h(c, d, a) + x[k] + 0x6ed9eba1, s)
                }
            }
            a += aa; b += bb; c += cc; d += dd
            block += 64
        }
        val out = ByteArray(16)
        listOf(a, b, c, d).forEachIndexed { i, v ->
            for (j in 0 until 4) out[i * 4 + j] = (v shr (8 * j)).toByte()
        }
        return out
    }

    fun hex(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): String =
        digest(data, offset, length).joinToString("") { "%02x".format(it) }
}
