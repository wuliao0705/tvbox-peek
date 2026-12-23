package dev.yingzhou.app.ui

// 进程被杀导航恢复 + 路由栈保活策略（优化22 待拍板架构项 / 23 大改待办）。
// 旧版 tab/route/stack 全是 remember：系统回收进程后回前台直接落首页，
// 详情/选集/搜索上下文全丢。现把导航快照编码成单个字符串走
// rememberSaveable（Bundle），进程被杀、配置变更、系统回收都可恢复。
// 纯逻辑无 Android 依赖；UiRoute ↔ token 映射在 AppNavigation。

/** 导航快照：根页签 + 路由栈（栈底→栈顶，含当前页为最后一项）。 */
data class NavSnapshot(val tabKey: String, val routeTokens: List<String>)

object NavStateStore {
    /** 栈深上限：防异常深栈把 Bundle 撑爆（TransactionTooLarge）。 */
    const val MAX_STACK = 12
    /** 单 token 上限（文件夹快照字段截断后远小于此）。 */
    const val MAX_TOKEN_CHARS = 2_048
    /** 整串上限，超限从栈底丢最旧页保当前页。 */
    const val MAX_ENCODED_CHARS = 16_384

    private const val VERSION = "v1"

    fun encode(snapshot: NavSnapshot): String {
        val tokens = snapshot.routeTokens
            .map { it.take(MAX_TOKEN_CHARS) }
            .takeLast(MAX_STACK)
        var parts = listOf(VERSION, escape(snapshot.tabKey)) + tokens.map(::escape)
        var encoded = parts.joinToString("\n")
        // 超限丢栈底（最旧）保栈顶当前页；至少保留当前页。
        while (encoded.length > MAX_ENCODED_CHARS && parts.size > 3) {
            parts = listOf(parts[0], parts[1]) + parts.drop(3)
            encoded = parts.joinToString("\n")
        }
        return encoded
    }

    /** 解码失败/版本不符回 null，调用方落首页，不崩、不半恢复。 */
    fun decode(raw: String?): NavSnapshot? {
        if (raw.isNullOrBlank() || raw.length > MAX_ENCODED_CHARS * 2) return null
        val parts = raw.split("\n")
        if (parts.size < 2 || parts[0] != VERSION) return null
        val tab = unescape(parts[1]).takeIf { it.isNotBlank() } ?: return null
        val tokens = parts.drop(2).map(::unescape)
            .filter { it.isNotBlank() && it.length <= MAX_TOKEN_CHARS }
            .takeLast(MAX_STACK)
        return NavSnapshot(tab, tokens)
    }

    // 字段级转义：token 内部用 | 分字段、: 分类型，值里出现分隔符必须转义。
    fun escapeField(value: String): String = buildString {
        for (ch in value) when (ch) {
            '%' -> append("%25"); '|' -> append("%7C"); ':' -> append("%3A")
            '\n' -> append("%0A"); '\r' -> append("%0D")
            else -> append(ch)
        }
    }

    fun unescapeField(value: String): String {
        if ('%' !in value) return value
        val out = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            if (value[i] == '%' && i + 2 < value.length) {
                val code = value.substring(i + 1, i + 3).toIntOrNull(16)
                if (code != null) { out.append(code.toChar()); i += 3; continue }
            }
            out.append(value[i]); i++
        }
        return out.toString()
    }

    private fun escape(value: String): String =
        value.replace("%", "%25").replace("\n", "%0A").replace("\r", "%0D")

    private fun unescape(value: String): String = unescapeField(value)
}

/**
 * 路由栈保活策略：栈内页面状态（滚动/筛选/表单）经 SaveableStateProvider
 * 按 routeKey 保活，pop 回去不重拉不丢位置；ViewModelStore 只保留最近
 * [MAX_RETAINED_STORES] 个目的地，防多播放器/大列表 VM 常驻内存
 * （AppNavigation 旧注释的保活评估结论：不做全保活）。
 */
object NavKeepAlivePolicy {
    const val MAX_RETAINED_STORES = 4

    /** 给定栈（底→顶）与已保留 key，算出应释放的 key（超出上限的最旧者）。 */
    fun evictKeys(stackKeys: List<String>, retained: Collection<String>): List<String> {
        val keep = stackKeys.takeLast(MAX_RETAINED_STORES).toSet()
        return retained.filter { it !in keep }
    }

    /** 根页签状态保活：五根页全保（SaveableStateProvider 已接），阅读走 Archive 不在此列。 */
    fun rootTabKeepsState(tabKey: String): Boolean =
        tabKey in setOf("home", "drama", "live", "music", "settings")
}
