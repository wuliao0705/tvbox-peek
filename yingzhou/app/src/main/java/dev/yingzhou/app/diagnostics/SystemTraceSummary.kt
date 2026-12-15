package dev.yingzhou.app.diagnostics

import java.io.InputStream

/** Only stack frames, thread states and signal names; register dumps and user strings stay private. */
internal fun systemTraceSummary(input: InputStream): String {
    val bytes = ByteArray(96 * 1024)
    var size = 0
    while (size < bytes.size) {
        val read = input.read(bytes, size, bytes.size - size)
        if (read < 0) break
        if (read == 0) break
        size += read
    }
    if (size == 0) return "系统跟踪文件为空"
    val native = Regex("(?:native:\\s*)?#([0-9]{1,3})\\s+pc\\s+[a-fA-F0-9]+\\s+(\\S+)")
    val java = Regex("\\bat\\s+([A-Za-z_$][A-Za-z0-9_.$]{0,220})\\(([^)]{0,160})\\)")
    val main = Regex("\"main\"[^\\r\\n]{0,180}")
    val signal = Regex("signal\\s+([0-9]{1,2})\\s+\\((SIG[A-Z0-9]{1,12})\\)")
    val raw = String(bytes, 0, size, Charsets.UTF_8).lines()
    val mainStart = raw.indexOfFirst { main.containsMatchIn(it) }
    val mainEnd = if (mainStart < 0) -1 else ((mainStart + 1 until raw.size).firstOrNull {
        raw[it].trimStart().startsWith('"') || raw[it].startsWith("----- end")
    } ?: raw.size)
    // Reserve the budget for main first; arbitrary worker ordering in an ANR dump is not meaningful.
    val ordered = raw.filter { signal.containsMatchIn(it) }.take(2) +
        (if (mainStart >= 0) raw.subList(mainStart, mainEnd) else emptyList()) + raw
    val lines = ArrayList<String>()
    for (line in ordered) {
        if (lines.size >= 24) break
        val j = java.find(line)
        val n = native.find(line)
        when {
            main.containsMatchIn(line) -> lines += "主线程跟踪"
            j != null -> {
                val where = j.groupValues[2]
                val location = Regex(":([0-9]{1,7})$").find(where)?.groupValues?.get(1)
                lines += "  ${j.groupValues[1]}" + (location?.let { ":$it" } ?: "")
            }
            n != null -> {
                val library = n.groupValues[2].substringAfterLast('/').takeIf { it.matches(Regex("[A-Za-z0-9_.+-]{1,100}\\.so")) }
                if (library != null) lines += "  native #${n.groupValues[1]} $library"
            }
            else -> signal.find(line)?.let { lines += "信号 ${it.groupValues[1]} ${it.groupValues[2]}" }
        }
    }
    return if (lines.isEmpty()) "系统跟踪文件可用 · 二进制或未包含可显示的栈帧" else
        LogRedaction.text("系统栈摘要\n" + lines.joinToString("\n"), 6000)
}
