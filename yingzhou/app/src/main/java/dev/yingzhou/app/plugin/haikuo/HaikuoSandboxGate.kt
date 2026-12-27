package dev.yingzhou.app.plugin.haikuo

import dev.yingzhou.app.plugin.modules.HaikuoHybridRules

// 作者：无聊
// 接线线路E：海阔双隔离的运行时闸门（清单级权限 + 引擎内沙箱）。
// 每一次小程序调用宿主能力都先过闸：会话存活 → 能力有宿主映射 →
// 权限三方交集（小程序清单 ∩ 引擎放行 ∩ 宿主允许）→ 网络域名双白名单
// → 存储命名空间只能是自己的 → 载荷上限 → 单小程序调用预算。
// 任一层不过即明确拒绝并给出原因，绝不静默跳过、绝不借引擎权限。

enum class HaikuoDenyReason {
    SESSION_DEAD,          // 会话已失效（停用/更新/卸载/引擎停用后）
    UNKNOWN_MINI,          // 小程序未注册
    UNMAPPED_CAPABILITY,   // 能力无宿主映射（含 Java 桥/加密类调用）
    PERMISSION_NOT_GRANTED,// 权限未过三方交集
    DOMAIN_NOT_ALLOWED,    // 域名未过双白名单
    STORAGE_FOREIGN,       // 试图读写别的小程序/引擎的存储
    PAYLOAD_TOO_LARGE,     // 载荷超上限
    BUDGET_EXCEEDED,       // 单小程序窗口内调用预算耗尽
}

sealed interface HaikuoGateResult {
    data class Allowed(
        val mapping: HaikuoHybridRules.HaikuoHostMapping,
        val effectivePermissions: Set<String>,
    ) : HaikuoGateResult

    data class Denied(val reason: HaikuoDenyReason, val message: String) :
        HaikuoGateResult
}

/** 一次宿主能力调用的闸门输入；domain/storageNamespace 按能力需要填。 */
data class HaikuoCallRequest(
    val session: HaikuoSession,
    /** 海阔能力名：列表/详情/搜索/播放/收藏（映射表外一律拒）。 */
    val capability: String,
    val domain: String? = null,
    val storageNamespace: String? = null,
    val payloadBytes: Int = 0,
)

class HaikuoSandboxGate(
    private val runtime: HaikuoRuntime,
    /** 引擎放行的权限集（引擎自身权限不自动转给小程序，仍须清单声明）。 */
    private val engineGranted: Set<String>,
    /** 宿主当前允许的权限集（用户在插件中心关掉的项不在此列）。 */
    private val hostAllowed: Set<String>,
    /** 宿主/引擎侧放行域名（与小程序清单域名取双白名单）。 */
    private val hostGrantedDomains: List<String>,
    private val maxPayloadBytes: Int = DEFAULT_MAX_PAYLOAD_BYTES,
    private val maxCallsPerWindow: Int = DEFAULT_MAX_CALLS_PER_WINDOW,
    private val windowMs: Long = DEFAULT_WINDOW_MS,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val callLog = mutableMapOf<String, ArrayDeque<Long>>()

    fun authorize(request: HaikuoCallRequest): HaikuoGateResult {
        val miniId = request.session.miniPluginId
        val descriptor = runtime.descriptorOf(miniId)
            ?: return denied(HaikuoDenyReason.UNKNOWN_MINI,
                "小程序 $miniId 未注册，调用已拒绝")
        if (!runtime.isSessionLive(request.session))
            return denied(HaikuoDenyReason.SESSION_DEAD,
                "「${descriptor.title}」会话已失效（可能已停用/更新），请重新打开")
        val mapping = HaikuoHybridRules.hostMapping(request.capability)
            ?: return denied(HaikuoDenyReason.UNMAPPED_CAPABILITY,
                HaikuoHybridRules.unsupportedCapabilityError(request.capability)
                    ?: "海阔能力「${request.capability}」无宿主映射，已明确拒绝")
        val effective = HaikuoHybridRules.effectivePermissions(
            descriptor, engineGranted, hostAllowed)
        val required = mapping.requiredPermission
        if (required != null && required !in effective)
            return denied(HaikuoDenyReason.PERMISSION_NOT_GRANTED,
                "「${descriptor.title}」未获 $required 权限" +
                    "（清单/引擎/宿主三方须同时放行），${request.capability} 已拒绝")
        if (request.domain != null &&
            !HaikuoHybridRules.networkAllowed(descriptor, hostGrantedDomains,
                request.domain))
            return denied(HaikuoDenyReason.DOMAIN_NOT_ALLOWED,
                "域名 ${request.domain} 未同时命中「${descriptor.title}」清单与宿主白名单，已拒绝")
        if (request.storageNamespace != null &&
            !HaikuoHybridRules.canAccessStorage(miniId, request.storageNamespace))
            return denied(HaikuoDenyReason.STORAGE_FOREIGN,
                "「${descriptor.title}」只能读写自己的存储命名空间，跨小程序访问已拒绝")
        if (request.payloadBytes > maxPayloadBytes)
            return denied(HaikuoDenyReason.PAYLOAD_TOO_LARGE,
                "载荷 ${request.payloadBytes} 字节超过上限 $maxPayloadBytes，已拒绝")
        if (!consumeBudget(miniId))
            return denied(HaikuoDenyReason.BUDGET_EXCEEDED,
                "「${descriptor.title}」调用过于频繁，稍后再试")
        return HaikuoGateResult.Allowed(mapping, effective)
    }

    /** 单小程序滑动窗口预算：一家刷爆不影响其它小程序（隔离的配额面）。 */
    private fun consumeBudget(miniPluginId: String): Boolean {
        val now = clockMs()
        val log = callLog.getOrPut(miniPluginId) { ArrayDeque() }
        while (log.isNotEmpty() && now - log.first() >= windowMs) log.removeFirst()
        if (log.size >= maxCallsPerWindow) return false
        log.addLast(now)
        return true
    }

    private fun denied(reason: HaikuoDenyReason, message: String) =
        HaikuoGateResult.Denied(reason, message)

    companion object {
        const val DEFAULT_MAX_PAYLOAD_BYTES = 1_048_576
        const val DEFAULT_MAX_CALLS_PER_WINDOW = 120
        const val DEFAULT_WINDOW_MS = 60_000L

        /**
         * 规则文本静态扫描（导入/打开前）：Java 桥、反射、全局变量等
         * 无宿主映射的专用接口一律列明拒绝，不等运行到一半才崩。
         * 返回命中的禁用项列表，空=通过。纯字符串扫描，不执行规则。
         */
        fun scanRuleText(ruleText: String): List<String> {
            val hits = mutableListOf<String>()
            // java: 只认桥调用形态 java:com.xxx.，标题/链接里的 java: 字样不误杀
            if (Regex("java:[A-Za-z_][\\w.]*\\.").containsMatchIn(ruleText))
                hits += "Java 桥调用（java:）"
            for ((needle, label) in FORBIDDEN_PATTERNS) {
                if (needle in ruleText) hits += label
            }
            return hits
        }

        private val FORBIDDEN_PATTERNS = listOf(
            "Packages." to "Java 桥调用（Packages）",
            "Class.forName" to "反射加载类（Class.forName）",
            "getClassLoader" to "类加载器访问（getClassLoader）",
            "DexClassLoader" to "动态加载 dex（DexClassLoader）",
            // getVar/putVar 不在此列：引擎已实现为每小程序独立变量存储，
            // 导入层再拦会把大量正常规则误杀（2026-12-26 审查修复）。
        )
    }
}
