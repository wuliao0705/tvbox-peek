package dev.yingzhou.app.music

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

// 作者：无聊
// 音源压缩包导入：用户常收到 zip 里装多条 .js 音源（2026-12-16 实收
// Telegram_Files.zip：小熙/新星澜/独家 v7/v8 + 一个 rar）。
// zip 直接解出全部 .js 逐条导入；rar 无法在 App 内解，给人话提示先解压。
// 条目名可能是 #Uxxxx 转义形态（Telegram 转发常见），还原成中文展示。

object MusicArchiveImport {

    data class ScriptEntry(val fileName: String, val script: String)

    const val MAX_ENTRIES = 32
    const val MAX_ENTRY_BYTES = 2 * 1024 * 1024
    const val MAX_TOTAL_BYTES = 8 * 1024 * 1024

    fun isZip(bytes: ByteArray): Boolean =
        bytes.size >= 4 && bytes[0] == 'P'.code.toByte() &&
            bytes[1] == 'K'.code.toByte() &&
            bytes[2] == 3.toByte() && bytes[3] == 4.toByte()

    fun isRar(bytes: ByteArray): Boolean =
        bytes.size >= 7 && String(bytes, 0, 7, Charsets.US_ASCII) == "Rar!\u001A\u0007\u0000" ||
            (bytes.size >= 8 && String(bytes, 0, 8, Charsets.US_ASCII) == "Rar!\u001A\u0007\u0001\u0000")

    /** 还原 #U5c0f#U7199 形态的转义文件名；普通文件名原样返回。 */
    fun decodeEntryName(name: String): String {
        val base = name.substringAfterLast('/').substringAfterLast('\\')
        if ("#U" !in base && "#u" !in base) return base
        return Regex("""#[Uu]([0-9a-fA-F]{4})""").replace(base) { m ->
            m.groupValues[1].toInt(16).toChar().toString()
        }
    }

    /**
     * 解 zip 里的 .js 条目（跳过目录、__MACOSX、非 .js）。
     * 单条超 2MB / 总量超 8MB / 超 32 条的跳过，不整包失败。
     * 不是 zip 或一条 .js 都没有时返回空表，由调用方给原因。
     */
    fun extractJsScripts(bytes: ByteArray): List<ScriptEntry> {
        if (!isZip(bytes)) return emptyList()
        val out = ArrayList<ScriptEntry>()
        var total = 0
        runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                while (out.size < MAX_ENTRIES) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name.orEmpty()
                    if (entry.isDirectory || name.startsWith("__MACOSX/") ||
                        !name.lowercase().endsWith(".js")
                    ) {
                        zip.closeEntry(); continue
                    }
                    val buf = ByteArrayOutputStream()
                    val block = ByteArray(16 * 1024)
                    var tooBig = false
                    while (true) {
                        val n = zip.read(block); if (n < 0) break
                        if (buf.size() + n > MAX_ENTRY_BYTES ||
                            total + buf.size() + n > MAX_TOTAL_BYTES
                        ) { tooBig = true; break }
                        buf.write(block, 0, n)
                    }
                    zip.closeEntry()
                    if (tooBig || buf.size() == 0) continue
                    total += buf.size()
                    out += ScriptEntry(
                        decodeEntryName(name),
                        buf.toByteArray().toString(Charsets.UTF_8),
                    )
                }
            }
        }
        return out
    }
}
