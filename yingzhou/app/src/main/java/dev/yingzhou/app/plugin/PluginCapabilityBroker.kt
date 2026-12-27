package dev.yingzhou.app.plugin

/**
 * 插件运行时能力经纪纯逻辑。
 * 思路参考 muedsa/TvBox（MIT，插件化媒体容器），只借鉴口径，不复制代码。
 * 只做能力声明校验、调用预算与熔断决策，不加载插件、不执行调用、不碰签名与市场。
 */
object PluginCapabilityBroker {

    enum class Capability { CATALOG_READ, SEARCH_SUBMIT, MEDIA_RESOLVE,
                            PLAYBACK_CONTROL, STORAGE_READ, NETWORK_FETCH }

    data class Budget(val maxConcurrent: Int = 2, val timeoutMs: Long = 5_000L,
                      val maxResponseBytes: Long = 2_000_000L)

    data class PluginState(val declared: Set<Capability>, val budget: Budget = Budget(),
                           val inFlight: Int = 0, val consecutiveFailures: Int = 0,
                           val circuitOpenUntilMs: Long = 0L)

    enum class Deny { NONE, NOT_DECLARED, CONCURRENCY_LIMIT, CIRCUIT_OPEN, INVALID_BUDGET }

    data class Decision(val allowed: Boolean, val deny: Deny)

    const val FAILURE_THRESHOLD = 3
    const val COOLDOWN_MS = 60_000L

    /**
     * 规则：未声明能力默认拒绝；预算非法拒绝；熔断冷却期内拒绝、到期半开
     * （允许一次试探，成功清零失败、失败再熔断）；并发达上限拒绝；
     * 单插件状态独立，一个熔断不影响其他插件（由调用方按插件持有状态保证）。
     */
    fun admit(state: PluginState, capability: Capability, nowMs: Long): Decision {
        if (state.budget.maxConcurrent <= 0 || state.budget.timeoutMs <= 0L ||
            state.budget.maxResponseBytes <= 0L) {
            return Decision(false, Deny.INVALID_BUDGET)
        }
        if (capability !in state.declared) return Decision(false, Deny.NOT_DECLARED)
        if (nowMs < state.circuitOpenUntilMs) return Decision(false, Deny.CIRCUIT_OPEN)
        if (state.inFlight >= state.budget.maxConcurrent)
            return Decision(false, Deny.CONCURRENCY_LIMIT)
        return Decision(true, Deny.NONE)
    }

    fun onStart(state: PluginState): PluginState =
        state.copy(inFlight = state.inFlight + 1)

    fun onSuccess(state: PluginState): PluginState = state.copy(
        inFlight = maxOf(0, state.inFlight - 1),
        consecutiveFailures = 0, circuitOpenUntilMs = 0L)

    /** 失败计数达阈值开熔断；响应超限按失败计。 */
    fun onFailure(state: PluginState, nowMs: Long,
                  responseBytes: Long = 0L): PluginState {
        val failures = state.consecutiveFailures + 1
        val openUntil = if (failures >= FAILURE_THRESHOLD ||
            responseBytes > state.budget.maxResponseBytes) {
            nowMs + COOLDOWN_MS
        } else state.circuitOpenUntilMs
        return state.copy(inFlight = maxOf(0, state.inFlight - 1),
            consecutiveFailures = failures, circuitOpenUntilMs = openUntil)
    }
}
