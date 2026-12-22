package dev.yingzhou.app.player

/**
 * 播放状态的 UI 订阅口径（优化23 速度性能线）。
 *
 * 服务每 500ms publish 一次带 positionMs 的整状态；播放页/迷你条
 * 根本不读 position/duration，却被整页重组拖着跑（控件进度另有
 * 本地节拍，短剧进度条才读整状态）。UI 订阅走 [withoutProgress]
 * 后的去重流：只有条目/播放态/错误/顺序/定时等真变化才发射。
 */
object PlaybackStateRules {

    /** 抹掉高频进度字段，其余原样保留（定时截止等低频字段不抹）。 */
    fun withoutProgress(state: PlaybackService.PlaybackState): PlaybackService.PlaybackState =
        if (state.positionMs == 0L && state.durationMs == 0L) state
        else state.copy(positionMs = 0L, durationMs = 0L)

    /** 两个状态对 UI 是否等价（只差进度即等价）。 */
    fun sameUiState(
        a: PlaybackService.PlaybackState,
        b: PlaybackService.PlaybackState,
    ): Boolean = withoutProgress(a) == withoutProgress(b)
}
