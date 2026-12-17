package dev.yingzhou.app.diagnostics

import java.io.FileNotFoundException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * 错误人话：把异常翻译成用户能照着做的话，永不把异常类名/堆栈/URL/本地路径/
 * 凭据直接摆到界面上。原始细节只进日志（且经 LogRedaction）。
 *
 * 用法：message = HumanError.describe(e, "导入失败")
 * 已是中文人话的业务异常（require/check 的消息）原样保留但做脱敏与截断。
 */
object HumanError {

    enum class Kind { NETWORK, TIMEOUT, DNS, TLS, HTTP, STORAGE, PERMISSION, PARSE, TOO_LARGE, MEMORY, CANCELLED, UNKNOWN }

    data class Human(val kind: Kind, val title: String, val hint: String) {
        val text: String get() = if (hint.isBlank()) title else "$title。$hint"
    }

    /** 业务代码已经写好的人话：含中文、无 URL/路径/类名痕迹、长度合理。 */
    fun isHumanMessage(raw: String?): Boolean {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text.length > 220) return false
        if (text.none { it.code in 0x4E00..0x9FFF }) return false
        if ("://" in text || '\n' in text) return false
        if (Regex("""(?i)\b(exception|error:|null|stack|at dev\.|java\.|kotlin\.)\b""").containsMatchIn(text)) return false
        if (Regex("""/(data|storage|sdcard|home|tmp)/""").containsMatchIn(text)) return false
        return true
    }

    fun classify(error: Throwable): Kind {
        var e: Throwable? = error
        var depth = 0
        while (e != null && depth++ < 6) {
            when (e) {
                is kotlinx.coroutines.CancellationException -> return Kind.CANCELLED
                is SocketTimeoutException -> return Kind.TIMEOUT
                is UnknownHostException -> return Kind.DNS
                is SSLException -> return Kind.TLS
                is ConnectException -> return Kind.NETWORK
                is SecurityException -> return Kind.PERMISSION
                is OutOfMemoryError -> return Kind.MEMORY
                is FileNotFoundException -> return Kind.STORAGE
            }
            val name = e.javaClass.name
            val msg = e.message.orEmpty()
            when {
                name.contains("Json", true) || name.contains("Parse", true) ||
                    msg.contains("JSON", true) && msg.contains("parse", true) -> return Kind.PARSE
                msg.contains("ENOSPC") || msg.contains("No space left", true) -> return Kind.STORAGE
                msg.contains("超过") && (msg.contains("MiB") || msg.contains("MB") || msg.contains("过大")) -> return Kind.TOO_LARGE
                Regex("""(?i)\bHTTP\s*[45]\d\d\b""").containsMatchIn(msg) -> return Kind.HTTP
                msg.contains("timed out", true) || msg.contains("timeout", true) -> return Kind.TIMEOUT
                msg.contains("Unable to resolve host", true) -> return Kind.DNS
                msg.contains("SSL", true) || msg.contains("certificate", true) -> return Kind.TLS
                e is IOException -> return Kind.NETWORK
            }
            e = e.cause?.takeIf { it !== e }
        }
        return Kind.UNKNOWN
    }

    private fun httpCode(error: Throwable): Int? =
        Regex("""(?i)\bHTTP\s*([45]\d\d)\b""").find(error.message.orEmpty())
            ?.groupValues?.get(1)?.toIntOrNull()

    fun humanize(error: Throwable, action: String = "操作失败"): Human {
        if (error is kotlinx.coroutines.CancellationException)
            return Human(Kind.CANCELLED, "已取消", "")
        // 业务人话优先：主题校验/导入校验等 require 消息本身就是给用户看的。
        val raw = error.message?.trim()
        if (error is IllegalArgumentException || error is IllegalStateException) {
            if (isHumanMessage(raw)) return Human(classify(error), raw!!, "")
        }
        return when (classify(error)) {
            Kind.TIMEOUT -> Human(Kind.TIMEOUT, "$action：连接超时", "网络较慢或对方站点无响应，稍后再试")
            Kind.DNS -> Human(Kind.DNS, "$action：找不到这个地址", "检查网络，或确认地址没有写错")
            Kind.TLS -> Human(Kind.TLS, "$action：安全连接失败", "对方站点证书异常，或系统时间不对；换个网络再试")
            Kind.NETWORK -> Human(Kind.NETWORK, "$action：连不上对方站点", "检查网络后重试")
            Kind.HTTP -> when (httpCode(error)) {
                401, 403 -> Human(Kind.HTTP, "$action：对方拒绝访问", "可能需要登录，或该资源已下架")
                404 -> Human(Kind.HTTP, "$action：对方没有这个资源", "链接可能已失效，换个来源试试")
                429 -> Human(Kind.HTTP, "$action：请求太频繁", "等一会儿再试")
                in 500..599 -> Human(Kind.HTTP, "$action：对方站点出错", "稍后再试，或换个来源")
                else -> Human(Kind.HTTP, "$action：对方返回异常", "稍后再试")
            }
            Kind.STORAGE -> Human(Kind.STORAGE, "$action：保存不了", "检查手机剩余空间，或所选位置是否可写")
            Kind.PERMISSION -> Human(Kind.PERMISSION, "$action：没有权限", "在系统设置里允许映舟访问后重试")
            Kind.PARSE -> Human(Kind.PARSE, "$action：文件内容看不懂", "确认是映舟支持的格式，且文件完整")
            Kind.TOO_LARGE -> Human(Kind.TOO_LARGE, raw?.takeIf { isHumanMessage(it) } ?: "$action：文件过大", "换个较小的文件")
            Kind.MEMORY -> Human(Kind.MEMORY, "$action：内存不够", "关掉其他应用，或换个较小的文件")
            Kind.CANCELLED -> Human(Kind.CANCELLED, "已取消", "")
            Kind.UNKNOWN -> Human(Kind.UNKNOWN, action, "重试一次；还不行可到「设置-日志」导出记录反馈")
        }
    }

    /** 界面一句话。action 如「导入失败」「导出失败」。 */
    fun describe(error: Throwable, action: String = "操作失败"): String = humanize(error, action).text

    /** 已有字符串消息的安全化：人话保留，其余替换为通用句并脱敏截断。 */
    fun sanitize(message: String?, fallback: String): String {
        val text = message?.trim().orEmpty()
        if (text.isEmpty()) return fallback
        // 长中文说明截断保留；纯英文/带 URL/路径/类名的才整体替换。
        val looksHuman = text.any { it.code in 0x4E00..0x9FFF } && "://" !in text &&
            !Regex("""/(data|storage|sdcard|home|tmp)/""").containsMatchIn(text) &&
            !Regex("""(?i)\b(exception|stack trace|at dev\.|java\.|kotlin\.)""").containsMatchIn(text)
        if (!looksHuman) return fallback
        return LogRedaction.text(text.replace('\n', ' '), 220)
    }
}
