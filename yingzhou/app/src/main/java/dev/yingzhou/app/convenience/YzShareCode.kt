package dev.yingzhou.app.convenience

import org.json.JSONObject
import java.util.Base64
import java.util.zip.CRC32

/**
 * 映舟分享口令（优化27-C，纯逻辑可单测）。
 *
 * 分享文本带一段可识别口令：`YZ1.<类型>.<base64url(JSON)>.<校验6位>`。
 * 对方复制整段到「设置-快捷导入」粘贴即可识别；校验和对不上、版本
 * 不认识、字段不合法都给出具体原因，绝不静默当普通文本吞掉。
 *
 * 安全口径：剧目口令只带片名/备注/类型，不带 sourceId/vodId（py 源的
 * sourceId 含本机路径、跨设备也无意义），对方按片名跨源搜索找片；
 * 接口口令带接口链接本身（分享即授权对方使用该链接，链接可能含
 * token，分享前由用户自己决定，界面文案明示）。
 */
object YzShareCode {

    const val PREFIX = "YZ1"
    private const val MAX_CODE_CHARS = 4096
    private val CODE = Regex("""YZ(\d+)\.(title|interface)\.([A-Za-z0-9_-]+)\.([0-9a-f]{6})""")
    private val LOOSE = Regex("""YZ\d+\.[A-Za-z]+\.[^\s，。；、）】]+""")

    sealed interface Payload {
        data class Title(val name: String, val remarks: String = "", val typeName: String = "") : Payload
        data class Interface(val url: String, val label: String = "") : Payload
    }

    sealed interface Decoded {
        data class Ok(val payload: Payload) : Decoded
        data class Invalid(val reason: String) : Decoded
        data object None : Decoded
    }

    fun encodeTitle(name: String, remarks: String = "", typeName: String = ""): String? {
        val clean = name.trim().take(120)
        if (clean.isBlank()) return null
        val json = JSONObject().put("n", clean)
            .put("r", remarks.trim().take(120)).put("t", typeName.trim().take(60))
        return encode("title", json)
    }

    fun encodeInterface(url: String, label: String = ""): String? {
        val clean = url.trim()
        if (!isHttpUrl(clean) || clean.length > 2048) return null
        val json = JSONObject().put("u", clean).put("l", label.trim().take(80))
        return encode("interface", json)
    }

    /** 剧目分享整段文本：人能读 + 口令 + 对方怎么用，一段复制全带走。 */
    fun titleShareText(name: String, remarks: String = "", typeName: String = ""): String {
        val head = listOf(name, remarks, typeName).map { it.trim() }
            .filter { it.isNotBlank() }.distinct().joinToString(" · ")
        val code = encodeTitle(name, remarks, typeName) ?: return head
        return "$head\n映舟口令：$code\n复制整段到映舟「设置-快捷导入」粘贴，即可按片名找片源"
    }

    fun interfaceShareText(url: String, label: String = ""): String? {
        val code = encodeInterface(url, label) ?: return null
        val name = label.trim().ifBlank { "影视接口" }
        return "映舟接口分享：$name\n映舟口令：$code\n" +
            "复制整段到映舟「设置-快捷导入」粘贴导入（口令含接口链接本身，请勿公开转发）"
    }

    /**
     * 在整段文本里找口令并解码。没口令返回 [Decoded.None]（走原有识别）；
     * 有口令但坏了返回具体原因，调用方必须明示、不许回退成普通链接误导。
     */
    fun decodeFromText(text: String): Decoded {
        val match = CODE.find(text)
        if (match == null) {
            return if (LOOSE.containsMatchIn(text))
                Decoded.Invalid("映舟口令不完整或已损坏，请让对方重新复制整段分享文本")
            else Decoded.None
        }
        val (version, kind, body, checksum) = match.destructured
        if (version != "1") return Decoded.Invalid("映舟口令版本 YZ$version 本版还不认识，请升级映舟后再粘贴")
        if (body.length > MAX_CODE_CHARS) return Decoded.Invalid("映舟口令过长，已拒绝识别")
        if (checksumOf(body) != checksum)
            return Decoded.Invalid("映舟口令校验对不上（复制时可能漏字或被改动），请重新复制整段")
        val json = runCatching {
            JSONObject(String(Base64.getUrlDecoder().decode(body), Charsets.UTF_8))
        }.getOrNull() ?: return Decoded.Invalid("映舟口令内容损坏，无法解析")
        return when (kind) {
            "title" -> {
                val name = json.optString("n").trim().take(120)
                if (name.isBlank()) Decoded.Invalid("映舟口令里没有片名，无法找片")
                else Decoded.Ok(Payload.Title(name,
                    json.optString("r").trim().take(120),
                    json.optString("t").trim().take(60)))
            }
            else -> {
                val url = json.optString("u").trim()
                if (!isHttpUrl(url) || url.length > 2048)
                    Decoded.Invalid("映舟口令里的接口链接不合法（须为完整 http/https 地址）")
                else Decoded.Ok(Payload.Interface(url, json.optString("l").trim().take(80)))
            }
        }
    }

    private fun encode(kind: String, json: JSONObject): String {
        val body = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(json.toString().toByteArray(Charsets.UTF_8))
        return "$PREFIX.$kind.$body.${checksumOf(body)}"
    }

    private fun checksumOf(body: String): String {
        val crc = CRC32().apply { update(body.toByteArray(Charsets.UTF_8)) }
        return "%06x".format(crc.value and 0xFFFFFF)
    }

    private fun isHttpUrl(url: String): Boolean {
        if (url.any { it.isWhitespace() }) return false
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return false
        return uri.scheme in setOf("http", "https") && !uri.host.isNullOrBlank()
    }
}
