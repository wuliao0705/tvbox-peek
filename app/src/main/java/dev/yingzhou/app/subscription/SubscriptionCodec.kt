package dev.yingzhou.app.subscription

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.Charset

/**
 * 配置正文解码层。下载层只保留字节，这里探测常见封装：
 * 明文（UTF-8/UTF-16 BOM/声明 charset/GB18030 兜底）、gzip（EPG .xml.gz 等）、base64、hex、
 * TVBox 2423 AES-CBC 加密配置、2424/2425/2426 的 ** base64 封装、
 * 图片伪装（PNG/JPEG/GIF 头后尾随正文）、ZIP 本地包（包内配置条目）。
 * 解码结果必须是可识别的配置（JSON/M3U/TXT/XML/py）才接受，绝不乱解；
 * 像加密块但解不开时给明确诊断「疑似加密配置」。
 *
 * 2423 规则（FongMi/TV Decoder 同款，pan.meil.wang 两条接口实测）：
 * 整串是 hex，解出后形如 "$#<key>#$<AES-128-CBC 密文><13 位时间戳>"，
 * key 与时间戳各右补 '0' 到 16 字节作密钥与 IV（key 先转小写），
 * PKCS5Padding 解密即正文。2424/2425/2426 保留旧的 "**<base64>" 封装兼容。
 */
object SubscriptionCodec {
    private const val MAX_DEPTH = 3

    fun decode(bytes: ByteArray, charset: String? = null): String = decodeAt(bytes, charset, 0)

    // gzip/ZIP 嵌套深度上限：防嵌套压缩包递归爆栈，正常包最多套一层。
    private fun decodeAt(bytes: ByteArray, charset: String?, depth: Int): String {
        if (depth > 3) throw SubscriptionFailure("格式", "NESTED_TOO_DEEP",
            "配置封装嵌套层数过多，请解压/解包后导入里面的配置文件")
        // EPG 常用 .xml.gz：gzip 魔数先解压再走文本/封装识别，绝不误判加密配置。
        if (isGzip(bytes)) {
            val plain = gunzip(bytes) ?: throw SubscriptionFailure("格式", "GZIP_INVALID",
                "正文是 gzip 压缩但解压失败或解压后过大，请检查地址")
            return decodeAt(plain, charset, depth + 1)
        }
        // ZIP 本地包/远程 zip 接口：此前 PK 头落到「疑似加密配置」误诊。
        // 只在内存里挑配置条目解开（不落盘、不执行包内代码）；包内相对
        // 资源（jar/ext 文件）不在此展开，文件导入的相对资源守卫会明示
        // 需填资源基址，远程包相对地址按包地址解析。
        if (isZip(bytes)) return decodeZip(bytes, charset, depth)
        val bom = when {
            bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() -> "UTF-8"
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> "UTF-16LE"
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> "UTF-16BE"
            else -> null
        }
        if (bom != null) strictText(bytes, bom)?.let { return unwrap(it) }
        if (isImage(bytes)) {
            extractFromImage(bytes)?.let { return it }
            throw SubscriptionFailure("格式", "ENCRYPTED_CONFIG",
                "正文是图片且未找到尾随配置，疑似加密配置或图片伪装，请换用明文/安卓接口地址")
        }
        val declared = charset?.takeIf { it.isNotBlank() }
        val text = (declared?.let { strictText(bytes, it) } ?: strictText(bytes, "UTF-8"))
            ?: strictText(bytes, "GB18030")?.takeIf { printableRatio(it) > 0.9 }
        if (text != null) return unwrap(text)
        // 非文本但可能前置了垃圾字节：找配置标记再试
        extractByMarkers(bytes)?.let { return it }
        throw SubscriptionFailure("格式", "ENCRYPTED_CONFIG",
            "正文不是可读文本，疑似加密配置，请换用明文/安卓接口地址")
    }

    /** 明文若是 base64/hex/242x 封装则解开；解不开且像加密块时明确报错，其余原样返回。 */
    fun unwrap(text: String): String {
        val clean = text.removePrefix("\uFEFF")
        if (looksLikeConfig(clean)) return clean
        // 双重编码：整份配置被 JSON 字符串包了一层（"{\"sites\":...}"），
        // 部分中转/网盘直链返回这种形态，此前整份判未识别。
        unquoteJsonString(clean)?.let { inner ->
            if (looksLikeConfig(inner)) return inner
            decodeText(inner)?.let { return it }
        }
        decodeText(clean)?.let { return it }
        if (isEncodedBlob(clean)) throw SubscriptionFailure("格式", "ENCRYPTED_CONFIG",
            "正文疑似加密配置（base64/hex 封装但解码后不是可识别配置），请换用明文/安卓接口地址")
        return clean
    }

    /** 尝试把封装文本解成配置正文；不是封装或解出后不可识别时返回 null。 */
    fun decodeText(text: String, depth: Int = 0): String? {
        if (depth > MAX_DEPTH) return null
        val compact = text.filterNot { it.isWhitespace() }
            .let { if (it.startsWith("0x", true)) it.substring(2) else it }
        if (compact.length < 16) return null
        if (compact.startsWith("2423") && isHex(compact)) {
            decode2423Cbc(compact)?.let { plain ->
                val clean = plain.removePrefix("\uFEFF")
                if (looksLikeConfig(clean)) return clean
                decodeText(clean, depth + 1)?.let { return it }
            }
        }
        val candidate: String = when {
            // 通用 ** 封装：任意短前缀 + "**" + base64（儿童线路 PNG 尾随
            // "dOSgoCvw**eyA..." 实测；242x 是其特例）。前缀不校验内容，
            // 解出后仍须 looksLikeConfig 才接受，不乱解。
            "**" in compact && compact.substringAfter("**").length >= 40 -> {
                val after = compact.substringAfter("**")
                // hex 字符集是 base64 子集：先 hex 后 base64，且解出不可
                // 识别时继续试下一个，不互斥吞掉（Ai868 评审 P2-05）。
                val attempts = listOfNotNull(
                    if (isHex(after)) hexDecode(after) else null,
                    if (isBase64(after)) base64Decode(after) else null)
                attempts.firstNotNullOfOrNull { bytes ->
                    strictText(bytes, "UTF-8")?.takeIf { looksLikeConfig(it) }
                } ?: attempts.firstNotNullOfOrNull { strictText(it, "UTF-8") }
            }
            compact.length >= 4 && compact.substring(0, 4) in setOf("2423", "2424", "2425", "2426") &&
                isHex(compact) -> {
                val hexText = hexDecode(compact)?.let { strictText(it, "UTF-8") }
                val after = hexText?.substringAfter("**", "")?.takeIf { it.isNotEmpty() }
                after?.let { base64Decode(it) }?.let { strictText(it, "UTF-8") }
            }
            isHex(compact) && compact.length >= 32 ->
                hexDecode(compact)?.let { strictText(it, "UTF-8") }
            isBase64(compact) && compact.length >= 40 ->
                base64Decode(compact)?.let { strictText(it, "UTF-8") }
            else -> null
        } ?: return null
        val clean = candidate.removePrefix("\uFEFF")
        if (looksLikeConfig(clean)) return clean
        return decodeText(clean, depth + 1)
    }


    /** 2423 AES-CBC：hex 解出 "$#key#$密文+13位时间戳"，key/时间戳右补 '0' 至 16 字节。 */
    private fun decode2423Cbc(compact: String): String? = try {
        val raw = hexDecode(compact) ?: return null
        val open = indexOf(raw, "$#".toByteArray(Charsets.US_ASCII))
        val close = if (open < 0) -1 else indexOf(raw, "#$".toByteArray(Charsets.US_ASCII), open + 2)
        if (open != 0 || close <= open + 2 || close - open - 2 > 64 ||
            raw.size - close - 2 - 13 < 16) null else {
            val key = String(raw, open + 2, close - open - 2, Charsets.US_ASCII).lowercase()
            val ivSeed = String(raw, raw.size - 13, 13, Charsets.US_ASCII)
            val cipherBytes = raw.copyOfRange(close + 2, raw.size - 13)
            if (cipherBytes.size % 16 != 0) null else {
                val cipher = javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding")
                cipher.init(
                    javax.crypto.Cipher.DECRYPT_MODE,
                    javax.crypto.spec.SecretKeySpec(padEnd16(key), "AES"),
                    javax.crypto.spec.IvParameterSpec(padEnd16(ivSeed)),
                )
                strictText(cipher.doFinal(cipherBytes), "UTF-8")
            }
        }
    } catch (_: Exception) { null }

    private fun padEnd16(value: String): ByteArray =
        (value + "0000000000000000").substring(0, 16).toByteArray(Charsets.US_ASCII)

    fun looksLikeConfig(text: String): Boolean {
        val t = text.trimStart().removePrefix("\uFEFF").trimStart()
        if (t.isEmpty()) return false
        if (t.startsWith("{") || t.startsWith("[") || t.startsWith("//") || t.startsWith("/*")) return true
        if (t.startsWith("#EXTM3U", true) || t.startsWith("#EXTINF", true)) return true
        if (t.startsWith("<")) {
            // HTML 错误页/验证页不是配置：当配置接受会把旧订阅冲掉。
            val lower = t.take(512).lowercase()
            return !lower.startsWith("<!doctype html") && !lower.startsWith("<html")
        }
        if (t.contains("#genre#", true) || t.contains("class Spider")) return true
        // py/js 脚本源正文（地址无 .py/.js 后缀或 base64 封装时靠内容认）：
        // 类名不叫 Spider 的 py 源与 drpy 规则此前被判加密/未识别。
        val head = t.take(8192)
        if ("from base.spider" in head || "(Spider)" in head ||
            Regex("(?m)^\\s*def\\s+(homeContent|categoryContent|detailContent|playerContent|searchContent)\\s*\\(")
                .containsMatchIn(head)) return true
        if ("var rule" in head || "__jsEvalReturn" in head || "module.exports" in head ||
            Regex("(?m)^\\s*rule\\s*=\\s*\\{").containsMatchIn(head)) return true
        return t.lineSequence().take(50).any { line ->
            txtNameValue(line)?.second?.let {
                it.startsWith("http://", true) || it.startsWith("https://", true)
            } == true
        }
    }

    /** 整串像 base64/hex 加密块（长、无结构字符）。普通 JS/py/直播 TXT 不会命中。 */
    fun isEncodedBlob(text: String): Boolean {
        val compact = text.filterNot { it.isWhitespace() }
        if (compact.length < 100) return false
        return isHex(compact) || isBase64(compact)
    }

    private fun isGzip(bytes: ByteArray): Boolean =
        bytes.size >= 3 && bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte() &&
            bytes[2] == 8.toByte()

    /** 有界解压防压缩炸弹：EPG 实测 1.45MB→8.8MB，上限 32MiB 与 EPG 下载限一致。 */
    private fun gunzip(bytes: ByteArray): ByteArray? = try {
        java.util.zip.GZIPInputStream(bytes.inputStream()).use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16384)
            while (true) {
                val n = input.read(buffer); if (n < 0) break
                if (out.size() + n > 32 * 1024 * 1024) return null
                out.write(buffer, 0, n)
            }
            out.toByteArray()
        }
    } catch (_: Exception) { null }

    private fun isZip(bytes: ByteArray): Boolean =
        bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() &&
            ((bytes[2] == 3.toByte() && bytes[3] == 4.toByte()) ||
                (bytes[2] == 5.toByte() && bytes[3] == 6.toByte()) ||
                (bytes[2] == 7.toByte() && bytes[3] == 8.toByte()))

    /**
     * ZIP 包内挑配置：候选条目按「像主配置」打分（config/tvbox/interface
     * 命名、根目录、.json 优先），逐个有界读出并递归 decode，首个解出
     * 可识别配置者胜。防压缩炸弹：条目数、单条目解压大小、候选数三重
     * 上限；__MACOSX/隐藏文件跳过。整包是 JAR（classes.dex）时明示这是
     * spider 包不是接口配置，不再误报加密配置。
     */
    private fun decodeZip(bytes: ByteArray, charset: String?, depth: Int): String {
        data class Candidate(val name: String, val score: Int, val data: ByteArray)
        val candidates = mutableListOf<Candidate>()
        var entries = 0
        var sawDex = false
        try {
            // 条目名编码：Windows 打包的中文文件名常是 GBK 无 EFS 标记，
            // 按 UTF-8 解会乱名（扩展名仍在但 config 命名打分失效）；
            // 带 EFS 标记的 UTF-8 条目 Java 仍按 UTF-8 解，不受影响。
            java.util.zip.ZipInputStream(bytes.inputStream(),
                Charset.forName("GB18030")).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (++entries > 512) throw SubscriptionFailure("格式", "ZIP_TOO_MANY",
                        "ZIP 包内文件过多（超过 512 个），请只打包接口配置再导入")
                    val name = entry.name.replace('\\', '/')
                    val base = name.substringAfterLast('/').lowercase()
                    if (base.matches(Regex("classes[0-9]*\\.dex"))) sawDex = true
                    val ext = base.substringAfterLast('.', "")
                    val wanted = !entry.isDirectory && !name.startsWith("__MACOSX/") &&
                        !base.startsWith(".") && ext in setOf(
                            "json", "txt", "m3u", "m3u8", "py", "js", "xml")
                    if (!wanted) { zip.closeEntry(); continue }
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(16384)
                    var oversize = false
                    while (true) {
                        val n = zip.read(buffer); if (n < 0) break
                        if (out.size() + n > 8 * 1024 * 1024) { oversize = true; break }
                        out.write(buffer, 0, n)
                    }
                    zip.closeEntry()
                    if (oversize || out.size() == 0) continue
                    val depth = name.count { it == '/' }
                    val score = when {
                        base in setOf("config.json", "tvbox.json", "interface.json", "jk.json") -> 0
                        listOf("config", "tvbox", "interface").any { it in base } -> 1
                        ext == "json" -> 2
                        ext == "txt" || ext == "m3u" || ext == "m3u8" -> 3
                        ext == "xml" -> 4
                        else -> 5 // py/js 脚本源靠后：包内有主配置时不抢
                    } * 10 + depth
                    candidates += Candidate(name, score, out.toByteArray())
                    if (candidates.size > 64) candidates.removeAt(
                        candidates.indices.maxByOrNull { candidates[it].score } ?: 0)
                }
            }
        } catch (failure: SubscriptionFailure) { throw failure }
        catch (_: Exception) {
            throw SubscriptionFailure("格式", "ZIP_INVALID",
                "正文是 ZIP 包但无法解压，请确认压缩包完整，或解压后导入里面的配置文件")
        }
        for (candidate in candidates.sortedBy { it.score }) {
            val text = runCatching { decodeAt(candidate.data, charset, depth + 1) }.getOrNull()
            if (text != null && looksLikeConfig(text)) return text
        }
        throw SubscriptionFailure("格式", if (sawDex) "ZIP_IS_JAR" else "ZIP_NO_CONFIG",
            if (sawDex) "这是 spider JAR 包，不是接口配置；请导入引用它的接口地址"
            else "ZIP 包内没有找到可识别的接口配置（.json/.txt/.m3u/.py/.js/.xml），请解压确认后导入配置文件")
    }

    private fun isImage(bytes: ByteArray): Boolean = when {
        bytes.size >= 8 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() -> true // PNG
        bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte() -> true // JPEG
        bytes.size >= 6 && String(bytes, 0, 6, Charsets.US_ASCII) in setOf("GIF87a", "GIF89a") -> true
        bytes.size >= 12 && String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP" -> true
        else -> false
    }

    private fun extractFromImage(bytes: ByteArray): String? {
        // 先试图片结束标记之后（PNG IEND / JPEG EOI），再全局找配置标记
        val ends = mutableListOf<Int>()
        indexOf(bytes, byteArrayOf(0x49, 0x45, 0x4E, 0x44, 0xAE.toByte(), 0x42, 0x60, 0x82.toByte()))
            .takeIf { it >= 0 }?.let { ends += it + 8 }
        lastIndexOf(bytes, byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
            .takeIf { it >= 0 }?.let { ends += it + 2 }
        for (start in ends) tailText(bytes, start)?.let { return it }
        return extractByMarkers(bytes)
    }

    private fun extractByMarkers(bytes: ByteArray): String? {
        val markers = listOf("{\"", "[{", "#EXTM3U", "#EXTINF", "<?xml", "<rss")
        val offsets = sortedSetOf<Int>()
        for (marker in markers) {
            var from = 0
            repeat(8) {
                val at = indexOf(bytes, marker.toByteArray(Charsets.US_ASCII), from)
                if (at < 0) return@repeat
                offsets += at; from = at + 1
            }
        }
        for (start in offsets) tailText(bytes, start)?.let { return it }
        return null
    }

    /** 从偏移处取尾随文本：严格 UTF-8（容忍尾部垃圾截断）或 base64/hex 封装。 */
    private fun tailText(bytes: ByteArray, start: Int): String? {
        if (start >= bytes.size) return null
        val tail = bytes.copyOfRange(start, bytes.size)
        val text = strictText(tail, "UTF-8") ?: run {
            // 尾部可能再跟垃圾字节：逐步回退到最后一个 } 或换行
            val end = maxOf(tail.lastIndexOf('}'.code.toByte()), tail.lastIndexOf('\n'.code.toByte()))
            if (end <= 0) null else strictText(tail.copyOfRange(0, end + 1), "UTF-8")
        } ?: return null
        val clean = text.trim()
        if (looksLikeConfig(clean)) return clean
        return decodeText(clean)
    }

    /** 整串是 JSON 字符串时解出内层文本（手动反转义，保持纯 JVM 可测）。 */
    private fun unquoteJsonString(text: String): String? {
        val t = text.trim()
        if (t.length < 2 || t.first() != '"' || t.last() != '"') return null
        val out = StringBuilder(t.length)
        var i = 1
        while (i < t.length - 1) {
            val c = t[i]
            if (c != '\\') { out.append(c); i++; continue }
            if (i + 1 >= t.length - 1) return null
            when (val e = t[i + 1]) {
                '"', '\\', '/' -> { out.append(e); i += 2 }
                'n' -> { out.append('\n'); i += 2 }
                'r' -> { out.append('\r'); i += 2 }
                't' -> { out.append('\t'); i += 2 }
                'b' -> { out.append('\b'); i += 2 }
                'f' -> { out.append('\u000C'); i += 2 }
                'u' -> {
                    if (i + 5 >= t.length) return null
                    val code = t.substring(i + 2, i + 6).toIntOrNull(16) ?: return null
                    out.append(code.toChar()); i += 6
                }
                else -> return null
            }
        }
        return out.toString()
    }

    private fun strictText(bytes: ByteArray, charset: String): String? = try {
        Charset.forName(charset).newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: Exception) { null }

    private fun printableRatio(text: String): Double {
        if (text.isEmpty()) return 0.0
        val printable = text.count { !it.isISOControl() || it == '\n' || it == '\r' || it == '\t' }
        return printable.toDouble() / text.length
    }

    private fun isHex(value: String): Boolean =
        value.length % 2 == 0 && value.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }

    private fun hexDecode(value: String): ByteArray? {
        if (!isHex(value)) return null
        return ByteArray(value.length / 2) { i ->
            ((Character.digit(value[i * 2], 16) shl 4) or Character.digit(value[i * 2 + 1], 16)).toByte()
        }
    }

    private fun isBase64(value: String): Boolean {
        if (value.length % 4 == 1) return false
        val body = value.trimEnd('=')
        if (value.length - body.length > 2) return false
        return body.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it in "+/-_" }
    }

    /** 自带解码器：minSdk 24 无 java.util.Base64，且保持纯 JVM 可测。支持 URL-safe 与缺省填充。 */
    private fun base64Decode(value: String): ByteArray? {
        val compact = value.filterNot { it.isWhitespace() }.trimEnd('=')
        if (!isBase64(compact) || compact.length % 4 == 1) return null
        val out = java.io.ByteArrayOutputStream(compact.length * 3 / 4)
        var buffer = 0; var bits = 0
        for (c in compact) {
            val digit = when (c) {
                in 'A'..'Z' -> c - 'A'
                in 'a'..'z' -> c - 'a' + 26
                in '0'..'9' -> c - '0' + 52
                '+', '-' -> 62
                '/', '_' -> 63
                else -> return null
            }
            buffer = (buffer shl 6) or digit; bits += 6
            if (bits >= 8) { bits -= 8; out.write(buffer shr bits and 0xFF) }
        }
        return out.toByteArray()
    }

    private fun indexOf(bytes: ByteArray, needle: ByteArray, from: Int = 0): Int {
        if (needle.isEmpty() || bytes.size < needle.size) return -1
        outer@ for (i in from..bytes.size - needle.size) {
            for (j in needle.indices) if (bytes[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }

    private fun lastIndexOf(bytes: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty() || bytes.size < needle.size) return -1
        outer@ for (i in bytes.size - needle.size downTo 0) {
            for (j in needle.indices) if (bytes[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }
}
