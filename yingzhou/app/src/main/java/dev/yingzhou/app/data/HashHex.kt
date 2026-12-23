package dev.yingzhou.app.data

import java.security.MessageDigest

/**
 * 哈希十六进制共用口径（优化56-路B 合并：阅读缓存/目录缓存/书签键/布局键/
 * 章节身份此前各写一份 SHA-256+UTF-8+小写 hex，逐字等价）。
 * 键名/文件名直接依赖此输出，改算法等于丢缓存与存档，禁止擅改。
 */
object HashHex {

    /** SHA-256(UTF-8) 小写十六进制，全长 64 位。 */
    fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 255) }
}
