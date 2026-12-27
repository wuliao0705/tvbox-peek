package dev.yingzhou.app.player

/**
 * 投屏接收会话仲裁纯逻辑。
 * 思路参考 mycode2025-ui/CastHub（MIT，TV 多协议投屏接收），只借鉴概念，不复制代码。
 * 只管会话状态机，不接投屏协议、不解密受保护流；与 DLNA 发送端互不改状态。
 */
object CastReceiverSessionArbiter {
    enum class Phase { IDLE, PLAYING, PAUSED }
    enum class EventType { START, PAUSE, RESUME, STOP, TIMEOUT }
    data class State(val sessionId: String? = null, val generation: Long = 0L,
                     val phase: Phase = Phase.IDLE, val lastEventMs: Long = 0L)
    data class Event(val type: EventType, val sessionId: String, val generation: Long,
                     val nowMs: Long, val supported: Boolean = true)
    data class Decision(val accepted: Boolean, val state: State, val reason: String = "")

    /** 规则：同一出口只许一个活动会话，新会话不隐式抢占；重复事件幂等；
     *  旧代次/非活动会话的迟到回调拒绝；不支持的内容直接拒绝；
     *  超时才释放租约，未到时不误杀。 */
    fun apply(state: State, event: Event, timeoutMs: Long = 30_000L): Decision {
        fun reject(reason: String) = Decision(false, state, reason)
        if (event.sessionId.isBlank()) return reject("invalid_session")
        if (event.type == EventType.START) {
            if (!event.supported) return reject("unsupported_content")
            if (state.phase == Phase.IDLE) {
                if (event.generation <= state.generation && state.generation > 0L)
                    return reject("stale_generation")
                return Decision(true, State(event.sessionId, event.generation,
                                            Phase.PLAYING, event.nowMs))
            }
            if (state.sessionId == event.sessionId && state.generation == event.generation)
                return Decision(true, state.copy(lastEventMs = event.nowMs), "idempotent")
            return reject("busy_no_preempt")
        }
        if (state.phase == Phase.IDLE) return reject("no_active_session")
        if (state.sessionId != event.sessionId) return reject("not_active_session")
        if (event.generation != state.generation) return reject("stale_generation")
        return when (event.type) {
            EventType.PAUSE ->
                if (state.phase == Phase.PAUSED)
                    Decision(true, state.copy(lastEventMs = event.nowMs), "idempotent")
                else Decision(true, state.copy(phase = Phase.PAUSED,
                                               lastEventMs = event.nowMs))
            EventType.RESUME ->
                if (state.phase == Phase.PLAYING)
                    Decision(true, state.copy(lastEventMs = event.nowMs), "idempotent")
                else Decision(true, state.copy(phase = Phase.PLAYING,
                                               lastEventMs = event.nowMs))
            EventType.STOP ->
                Decision(true, State(null, state.generation, Phase.IDLE, event.nowMs))
            EventType.TIMEOUT ->
                if (event.nowMs - state.lastEventMs >= timeoutMs)
                    Decision(true, State(null, state.generation, Phase.IDLE, event.nowMs))
                else reject("not_timed_out")
            EventType.START -> reject("unreachable")
        }
    }
}
