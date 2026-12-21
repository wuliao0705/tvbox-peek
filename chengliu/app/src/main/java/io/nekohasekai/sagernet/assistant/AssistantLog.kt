package io.nekohasekai.sagernet.assistant

import android.content.Context
import io.nekohasekai.sagernet.SagerNet
import org.json.JSONObject
import java.io.File

/**
 * 助手操作日志：JSON-lines 存 filesDir/assistant-log.jsonl，App 内日志页可查。
 *
 * 写入前统一脱敏：节点分享链接、订阅 URL、password/token/uuid 等键值一律打码，
 * 凭据明文永不进日志（与服务端 redact 口径一致，并更严：普通 http(s) URL 也打码，
 * 因为订阅链接常带 token）。
 */
object AssistantLog {

    data class Entry(
        val ts: Long,
        val kind: String,
        val summary: String,
        val result: String
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("ts", ts)
            .put("kind", kind)
            .put("type", kind) // UI 日志页按 type 取标题的别名
            .put("summary", summary)
            .put("result", result)

        override fun toString(): String = "[$kind] $summary -> $result"

        companion object {
            fun fromJson(obj: JSONObject): Entry = Entry(
                ts = obj.optLong("ts"),
                kind = obj.optString("kind"),
                summary = obj.optString("summary"),
                result = obj.optString("result")
            )
        }
    }

    private const val FILE_NAME = "assistant-log.jsonl"
    private const val MAX_FILE_BYTES = 512 * 1024L
    private const val MAX_LINES_KEPT = 1000
    private const val MAX_SUMMARY_CHARS = 300
    private const val MAX_RESULT_CHARS = 500

    private val nodeLinkRegex = Regex(
        """(?i)\b(ss|ssr|vmess|vless|trojan|hysteria2|hy2|tuic|wireguard|wg|openvpn|socks5?|https?)://\S+"""
    )
    private val secretKvRegex = Regex(
        """(?i)\b(password|passwd|token|secret|uuid|auth|psk|private[-_ ]?key|public[-_ ]?key|api[-_ ]?key)\b(["'=:\s]+)[^\s"',}]+"""
    )
    private val longTokenRegex = Regex("""\b[A-Za-z0-9+/=_-]{48,}\b""")

    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private fun logFile(): File {
        val context = appContext ?: SagerNet.application
        return File(context.filesDir, FILE_NAME)
    }

    /** 脱敏：节点链接/URL 整段打码，敏感键值打码，超长疑似令牌串打码。 */
    fun sanitize(text: String): String {
        var out = nodeLinkRegex.replace(text) { "${it.groupValues[1]}://[redacted]" }
        out = secretKvRegex.replace(out) { "${it.groupValues[1]}${it.groupValues[2]}[redacted]" }
        out = longTokenRegex.replace(out, "[redacted]")
        return out
    }

    /**
     * 追加一条日志。[kind] 如 command/nodes.push/pair/revoke/chat；
     * [summary]/[result] 只写摘要（如指令类型、节点名、数量、ok/失败原因），
     * 即使误传凭据也会被脱敏，但调用方仍不应主动传明文。
     */
    @Synchronized
    fun append(kind: String, summary: String, result: String) {
        val entry = Entry(
            ts = System.currentTimeMillis(),
            kind = kind.take(64),
            summary = sanitize(summary).take(MAX_SUMMARY_CHARS),
            result = sanitize(result).take(MAX_RESULT_CHARS)
        )
        try {
            val file = logFile()
            file.appendText(entry.toJson().toString() + "\n")
            trimIfNeeded(file)
        } catch (e: Exception) {
            // 日志写失败不能影响通道本身；不打 Logcat，避免摘要外泄到系统日志。
        }
    }

    /** 最近 [limit] 条，按时间正序（旧 -> 新）返回，供 UI 直接展示。 */
    @Synchronized
    fun list(limit: Int = 200): List<Entry> {
        val file = logFile()
        if (!file.exists()) return emptyList()
        val entries = ArrayList<Entry>()
        try {
            file.forEachLine { line ->
                if (line.isNotBlank()) {
                    try {
                        entries.add(Entry.fromJson(JSONObject(line)))
                    } catch (e: Exception) {
                        // 跳过损坏行
                    }
                }
            }
        } catch (e: Exception) {
            return entries.takeLast(limit)
        }
        return entries.takeLast(limit.coerceAtLeast(0))
    }

    /** 最近 200 条的 JSON 形式，供 UI 日志页直接渲染（与 [list] 函数并存）。 */
    val list: List<JSONObject>
        get() = list(200).map { it.toJson() }

    @Synchronized
    fun clear() {
        try {
            logFile().delete()
        } catch (e: Exception) {
            // ignore
        }
    }

    private fun trimIfNeeded(file: File) {
        if (file.length() <= MAX_FILE_BYTES) return
        val lines = file.readLines().filter { it.isNotBlank() }
        if (lines.size <= MAX_LINES_KEPT) return
        val kept = lines.takeLast(MAX_LINES_KEPT)
        file.writeText(kept.joinToString("\n") + "\n")
    }
}
