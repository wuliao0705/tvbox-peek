package dev.yingzhou.app.subscription

import java.net.IDN

/**
 * URL 规范化：中文域名转 punycode，路径/查询中的非 ASCII 与空格做百分号编码。
 * java.net.URI 对 IDN host 返回 null、且直接拒绝中文字符，导入地址、线路 url、
 * 站点 api 在校验/下载前都先过这里。已编码的 %XX 保持不变，不重复编码。
 */
object SubscriptionUrls {
    private val schemePattern = Regex("^([A-Za-z][A-Za-z0-9+.-]*)://(.*)$", RegexOption.DOT_MATCHES_ALL)
    // 非 ASCII 路径（哈基米.png）必须保留：旧版 ASCII 白名单会在中文文件名处
    // 截断地址（真机 404 实证）。只排除空白与中英文包裹/句读符号。
    private val embeddedUrl = Regex("(?i)https?://[^\\s<>\"'“”‘’【】《》〈〉「」『』（），。；、]+")
    // 裸域名可带 user:pass@ 前缀（唐门猫源常整段复制时丢 scheme），一并认。
    // 主机标签允许下划线（NAS/机场域名），单标签只认 localhost
    // （192.168.x.x/localhost:8080 的局域网接口丢 scheme 也要能导入，
    // 普通单词不误认成地址）。
    private val hostLike = Regex(
        "(?i)^([^@\\s/]+@)?([\\p{L}0-9_-]+(\\.[\\p{L}0-9_-]+)+|localhost)(:[0-9]{1,5})?([/?#].*)?$")
    private val knownExtension = Regex(
        "(?i)\\.(json|png|jpe?g|gif|webp|txt|m3u8?|xml|py|js|jar)(?![A-Za-z0-9])")

    /**
     * 粘贴清洗：接口地址常从聊天/网页整段复制，混着说明文字、换行、零宽字符、
     * 全角符号（https：／／…）与包裹引号。掩码输入框里看不见，脏字符会一路
     * 带到下载阶段报成莫名其妙的连接错误，这里在入口统一洗干净：
     * 全角转半角、去零宽、从整段文字里提取第一个 http(s) 地址、去尾随标点；
     * 没写 scheme 的裸域名补 https://。洗不出的原样返回，交给校验报错。
     */
    fun cleanInput(raw: String): String {
        var value = raw.map { c ->
            when {
                c.code in 0xFF01..0xFF5E -> (c.code - 0xFEE0).toChar()
                c == '\u3000' -> ' '
                else -> c
            }
        }.joinToString("")
            .filterNot { it in "\u200B\u200C\u200D\uFEFF\u00AD" }
            .trim()
        // 换行折断的地址（…/bzds1/ 换行 meijia.json）先接回去；行尾是完整
        // 文件名、下一行是中文说明时不接，避免把说明粘进地址。
        value = Regex("(?<=[/._~%&=\\-])\\s*\\n\\s*(?=[A-Za-z0-9])").replace(value, "")
        embeddedUrl.find(value)?.let { match ->
            value = trimEmbeddedTail(match.value)
        } ?: run {
            // 无完整地址：去掉内部空白（换行折断的粘贴）与包裹符号后再看。
            value = value.filterNot { it.isWhitespace() }
                .trim('"', '\'', '<', '>', '(', ')', '[', ']', '{', '}')
        }
        // 尾随的句读/括号多半是复制时带上的，不属于地址本身。
        while (value.isNotEmpty() && value.last() in ".,;:!?，。；：！？、") value = value.dropLast(1)
        while (value.endsWith(")") && value.count { it == '(' } < value.count { it == ')' })
            value = value.dropLast(1)
        if (!schemePattern.matches(value) && hostLike.matches(value)) value = "https://$value"
        return value
    }

    /**
     * 整段文字里地址与中文说明无空格相连时（…/哈基米.png好用记得收藏），
     * 提取会把说明粘进路径。已知文件扩展名后若紧跟非 ASCII 且不是 ?query，
     * 只保留到扩展名；扩展名后的 ASCII 查询/路径原样保留。
     */
    internal fun trimEmbeddedTail(value: String): String {
        val match = knownExtension.findAll(value).lastOrNull() ?: return value
        val tail = value.substring(match.range.last + 1)
        if (tail.isEmpty() || tail.startsWith("?") || tail.startsWith("#") ||
            tail.startsWith("/") || tail.startsWith("&") || tail.startsWith(";")) return value
        // 全角括号在清洗第一步已转半角：…/哈基米.png(159 站) 的 (159 是说明不是路径。
        return if (tail.first().code > 127 || tail.first() in "([{<")
            value.substring(0, match.range.last + 1) else value
    }

    /** 返回规范化后的绝对 URL；无法识别为 scheme:// 形式时返回 null。 */
    fun normalize(raw: String): String? {
        val value = raw.trim()
        val match = schemePattern.matchEntire(value) ?: return null
        val scheme = match.groupValues[1].lowercase()
        var rest = match.groupValues[2]
        val fragment = rest.substringAfter('#', "").also { rest = rest.substringBefore('#') }
        val query = rest.substringAfter('?', "").also { rest = rest.substringBefore('?') }
        val slash = rest.indexOf('/')
        val authority = if (slash >= 0) rest.substring(0, slash) else rest
        val path = if (slash >= 0) rest.substring(slash) else ""
        val userInfo = authority.substringBeforeLast('@', "")
        val hostPort = authority.substringAfterLast('@')
        val host: String
        val port: String
        if (hostPort.startsWith("[")) {
            val close = hostPort.indexOf(']')
            if (close < 0) return null
            host = hostPort.substring(0, close + 1)
            val tail = hostPort.substring(close + 1)
            if (tail.isNotEmpty() && !tail.matches(Regex(":[0-9]*"))) return null
            port = tail
        } else {
            val colon = hostPort.lastIndexOf(':')
            if (colon >= 0 && hostPort.substring(colon + 1).all { it.isDigit() }) {
                host = hostPort.substring(0, colon); port = hostPort.substring(colon)
            } else { host = hostPort; port = "" }
        }
        if (scheme in setOf("http", "https") && host.isBlank()) return null
        // https://host:/path 的空端口（部分配置生成器产物）按无端口
        // 处理，旧版 toIntOrNull 为 null 直接判无效地址。
        val effectivePort = if (port == ":") "" else port
        if (effectivePort.isNotEmpty()) {
            val portNumber = effectivePort.removePrefix(":").toIntOrNull()
            if (portNumber == null || portNumber !in 1..65535) return null
        }
        val asciiHost = when {
            host.startsWith("[") -> host
            host.isEmpty() && scheme == "file" -> ""
            else -> asciiHost(host) ?: return null
        }
        return buildString {
            append(scheme).append("://")
            // userinfo 里的 @ 必须编码，否则拆凭据时 host 边界错位、密码被截断。
            if (userInfo.isNotEmpty()) append(encodeLoose(userInfo).replace("@", "%40")).append('@')
            append(asciiHost).append(effectivePort)
            append(encodeLoose(path))
            if (query.isNotEmpty()) append('?').append(encodeLoose(query))
            if (fragment.isNotEmpty()) append('#').append(encodeLoose(fragment))
        }
    }

    fun isHttp(raw: String): Boolean {
        val normalized = normalize(raw) ?: return false
        if (!normalized.startsWith("http://") && !normalized.startsWith("https://")) return false
        // 不用 URI.host 判定：下划线主机名（my_host.local、部分 NAS/机场域名）
        // URI 返回 null，但 OkHttp/浏览器都能连，旧判定把这类接口直接拒了。
        val authority = normalized.substringAfter("://")
            .substringBefore('/').substringBefore('?').substringBefore('#')
        val hostPort = authority.substringAfterLast('@')
        val host = if (hostPort.startsWith("[")) hostPort.substringBefore(']')
            else hostPort.substringBeforeLast(':')
        return host.isNotBlank()
    }

    private fun asciiHost(host: String): String? {
        val trimmed = host.trim().trimEnd('.')
        if (trimmed.isEmpty()) return null
        val labels = trimmed.split('.')
        if (labels.any { it.isEmpty() }) return null
        return try {
            labels.joinToString(".") { label ->
                if (label.all { it.code < 128 }) label.lowercase() else IDN.toASCII(label).lowercase()
            }
        } catch (_: Exception) { null }
    }

    /**
     * 对相对引用或 URL 片段做最小百分号编码：只编码非 ASCII、空格与控制字符
     * 及 URI 非法字符，保留结构字符（/?#&= 等）与已有 %XX。
     */
    fun encodeLoose(value: String): String {
        val out = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            when {
                c == '%' && i + 2 < value.length && value[i + 1].isHex() && value[i + 2].isHex() -> {
                    out.append(value, i, i + 3); i += 3
                }
                // [ ] 在路径/查询里 URI 非法（?a[]=1 的接口此前 normalize 后
                // URI() 直接抛错被判无效地址），编码后服务端解码等价。
                c.code in 33..126 && c !in "<>\"^`{|}\\[]" -> { out.append(c); i++ }
                else -> {
                    // 按码点编码，避免代理对被拆开
                    val codePoint = Character.codePointAt(value, i)
                    for (byte in String(Character.toChars(codePoint)).toByteArray(Charsets.UTF_8))
                        out.append('%').append("%02X".format(byte.toInt() and 0xFF))
                    i += Character.charCount(codePoint)
                }
            }
        }
        return out.toString()
    }

    private fun Char.isHex() = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'
}
