package dev.yingzhou.app.gapfix

/**
 * 登录态健康判定（纯逻辑）：网盘/书源/音乐/WebDAV 共用。
 *
 * 背景：各区块登录态失效的表现不一（401、跳登录页、返回空列表、
 * Cookie 过期），用户常分不清「没登录」还是「源挂了」。
 * 本对象统一分类：未登录/有效/即将过期/已过期/被踢下线，
 * 并给出是否应静默探测、是否提示重新登录。凭据本身不进本对象。
 */
object LoginHealth {

    enum class State { NOT_LOGGED_IN, HEALTHY, EXPIRING_SOON, EXPIRED, KICKED }

    data class Input(
        val hasCredential: Boolean,
        /** 凭据过期时间毫秒，0 = 未知/不过期。 */
        val expiresAt: Long = 0,
        /** 上次成功验证时间，0 = 从未验证。 */
        val lastVerifiedAt: Long = 0,
        /** 最近一次请求是否明确返回未授权（401/403/跳登录页）。 */
        val lastUnauthorized: Boolean = false,
        val now: Long,
    )

    data class Decision(
        val state: State,
        /** 是否值得后台静默探测一次（不打扰用户）。 */
        val probeSilently: Boolean,
        /** 是否应提示用户重新登录。 */
        val promptRelogin: Boolean,
        val reason: String,
    )

    const val EXPIRING_SOON_MS = 24L * 60 * 60 * 1000
    /** 验证结果保鲜期：一天内验过就不再重复探测，省流量。 */
    const val VERIFY_FRESH_MS = 24L * 60 * 60 * 1000

    fun decide(input: Input): Decision {
        if (!input.hasCredential) {
            return Decision(State.NOT_LOGGED_IN, false, false, "尚未登录")
        }
        if (input.lastUnauthorized) {
            return Decision(State.KICKED, false, true, "服务端返回未授权，登录态已被踢或失效")
        }
        if (input.expiresAt > 0 && input.expiresAt <= input.now) {
            return Decision(State.EXPIRED, false, true, "凭据已过期")
        }
        val fresh = input.lastVerifiedAt > 0 && input.now - input.lastVerifiedAt < VERIFY_FRESH_MS
        if (input.expiresAt > 0 && input.expiresAt - input.now <= EXPIRING_SOON_MS) {
            return Decision(State.EXPIRING_SOON, !fresh, false, "凭据 24 小时内过期")
        }
        return Decision(State.HEALTHY, !fresh, false, if (fresh) "登录态有效" else "登录态待复检")
    }

    /**
     * Cookie 头里是否含已过期项的粗判：解析 expires/max-age 需完整解析器，
     * 这里只处理调用方已抽出的过期时间列表。任一关键 Cookie 过期即视为过期。
     */
    fun anyExpired(expiryTimes: List<Long>, now: Long): Boolean =
        expiryTimes.any { it in 1..now }
}
