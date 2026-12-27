package dev.yingzhou.app.plugin

/**
 * 来源访问准入纯逻辑。
 * 思路参考 HnDK0/NoveLA（GPL-3.0，多源阅读）与 Knikt/APL-TV（多来源能力声明），
 * 只借鉴口径，不复制代码。只判断「能不能按这条路径访问」，
 * 不发请求、不做解密、不保存任何认证信息。
 */
object SourceAccessPolicyEvaluator {

    enum class Operation { LOCAL_READ, REMOTE_FETCH, REMOTE_PLAY }

    enum class AccessKind {
        PUBLIC_FREE,
        USER_OWN_ACCOUNT,
        LOCAL_USER_FILE,
        PAYWALL,
        DRM_OR_ENCRYPTED,
        AUTH_BYPASS,
        UNKNOWN,
    }

    enum class Reason {
        ALLOWED,
        PAYWALL_BLOCKED,
        DRM_BLOCKED,
        AUTH_BYPASS_BLOCKED,
        UNKNOWN_SOURCE,
        OPERATION_MISMATCH,
    }

    data class Decision(val allowed: Boolean, val reason: Reason)

    /**
     * 规则：付费墙、DRM/加密流解密、绕认证一律阻止；
     * 来源性质不明默认拒绝自动访问；本地用户文件只允许本地读，
     * 不得借本地身份去抓远端；用户自有账号与公开免费可访问。
     * 网络成败不改变准入结论（本模块根本不接收网络结果）。
     */
    fun evaluate(operation: Operation, access: AccessKind): Decision =
        when (access) {
            AccessKind.PAYWALL -> Decision(false, Reason.PAYWALL_BLOCKED)
            AccessKind.DRM_OR_ENCRYPTED -> Decision(false, Reason.DRM_BLOCKED)
            AccessKind.AUTH_BYPASS -> Decision(false, Reason.AUTH_BYPASS_BLOCKED)
            AccessKind.UNKNOWN -> Decision(false, Reason.UNKNOWN_SOURCE)
            AccessKind.LOCAL_USER_FILE ->
                if (operation == Operation.LOCAL_READ) {
                    Decision(true, Reason.ALLOWED)
                } else {
                    Decision(false, Reason.OPERATION_MISMATCH)
                }
            AccessKind.PUBLIC_FREE, AccessKind.USER_OWN_ACCOUNT ->
                if (operation == Operation.LOCAL_READ) {
                    Decision(false, Reason.OPERATION_MISMATCH)
                } else {
                    Decision(true, Reason.ALLOWED)
                }
        }
}
