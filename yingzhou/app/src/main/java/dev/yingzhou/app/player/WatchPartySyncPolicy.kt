package dev.yingzhou.app.player

/**
 * 一起看实时会话同步纯逻辑。
 * 思路参考 mhbxyz/OpenWatchParty（MIT，实时一起看同步），只借鉴口径，不复制代码。
 * 只归约会话事件与漂移决策，不接网络、不控制播放器、不写持久化观看进度。
 */
object WatchPartySyncPolicy {

    data class SessionState(
        val generation: Long = 0L,
        val lastSeq: Long = 0L,
        val hostId: String? = null,
        val playing: Boolean = false,
        val positionMs: Long = 0L,
        val needsSnapshot: Boolean = false,
        val frozen: Boolean = false,
    )

    data class Event(
        val generation: Long,
        val seq: Long,
        val hostId: String,
        val playing: Boolean,
        val positionMs: Long,
    )

    enum class DriftAction { NONE, RATE_NUDGE, SEEK, HOLD }

    /**
     * 规则：旧代际事件直接忽略；同代际重复/乱序（seq 不大于已见）忽略；
     * 序号缺口不猜测丢失事件，标记需要完整快照且不推进状态；
     * 主持者变更必须以新代际到达，冻结状态下不接受控制事件。
     */
    fun reduce(state: SessionState, event: Event): SessionState {
        if (event.generation < state.generation) return state
        if (event.generation > state.generation) {
            if (event.seq <= 0L || event.hostId.isBlank()) return state
            return SessionState(
                generation = event.generation,
                lastSeq = event.seq,
                hostId = event.hostId,
                playing = event.playing,
                positionMs = event.positionMs.coerceAtLeast(0L),
            )
        }
        if (state.frozen) return state
        if (event.hostId != state.hostId) return state
        if (event.seq <= state.lastSeq) return state
        if (event.seq > state.lastSeq + 1L) {
            return state.copy(needsSnapshot = true)
        }
        return state.copy(
            lastSeq = event.seq,
            playing = event.playing,
            positionMs = event.positionMs.coerceAtLeast(0L),
            needsSnapshot = false,
        )
    }

    fun freeze(state: SessionState): SessionState =
        state.copy(frozen = true, playing = false)

    /**
     * 漂移分级：时钟不确定度过大或任一位置非法时不自动纠偏；
     * 200ms 内不处理，200ms–2s 轻微速率校正，超过 2s 明确定位校正。
     * 暂停状态下只在偏差超过 2s 时定位，避免暂停画面抖动。
     */
    fun drift(
        localPositionMs: Long,
        hostPositionMs: Long,
        clockUncertaintyMs: Long,
        playing: Boolean,
    ): DriftAction {
        if (localPositionMs < 0L || hostPositionMs < 0L ||
            clockUncertaintyMs < 0L || clockUncertaintyMs > 1_000L
        ) {
            return DriftAction.HOLD
        }
        val diff = kotlin.math.abs(localPositionMs - hostPositionMs)
        return when {
            diff <= 200L -> DriftAction.NONE
            diff <= 2_000L -> if (playing) DriftAction.RATE_NUDGE else DriftAction.NONE
            else -> DriftAction.SEEK
        }
    }
}
