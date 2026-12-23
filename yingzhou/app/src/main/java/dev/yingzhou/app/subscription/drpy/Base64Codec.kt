package dev.yingzhou.app.subscription.drpy

// 手写 Base64（minSdk 24 无 java.util.Base64，android.util.Base64 单测跑不了）。
object Base64Codec {
    private const val ALPHABET =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    fun encode(bytes: ByteArray): String {
        val out = StringBuilder((bytes.size + 2) / 3 * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val b1 = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xFF else 0
            out.append(ALPHABET[b0 shr 2])
            out.append(ALPHABET[((b0 and 3) shl 4) or (b1 shr 4)])
            out.append(if (i + 1 < bytes.size) ALPHABET[((b1 and 15) shl 2) or (b2 shr 6)] else '=')
            out.append(if (i + 2 < bytes.size) ALPHABET[b2 and 63] else '=')
            i += 3
        }
        return out.toString()
    }

    fun decode(text: String): ByteArray {
        val clean = text.filter { it in ALPHABET || it == '=' }
        val out = mutableListOf<Byte>()
        var i = 0
        while (i + 3 < clean.length) {
            val v = IntArray(4) { j ->
                val ch = clean[i + j]
                if (ch == '=') 0 else ALPHABET.indexOf(ch)
            }
            out += ((v[0] shl 2) or (v[1] shr 4)).toByte()
            if (clean[i + 2] != '=') out += (((v[1] and 15) shl 4) or (v[2] shr 2)).toByte()
            if (clean[i + 3] != '=') out += (((v[2] and 3) shl 6) or v[3]).toByte()
            i += 4
        }
        return out.toByteArray()
    }
}
