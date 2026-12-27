package dev.yingzhou.app.player

/**
 * 沉浸入口计划纯逻辑：点视频先进入可选择的沉浸界面，不直接播放。
 * 思路参考 anilbeesetti/nextplayer（GPL-3.0）与 flixclusiveorg/Flixclusive（MIT）的播放器入口组织，只借鉴概念，不复制代码。
 * 不接播放器、不接网络；只有用户明确选择才产生播放意图。
 */
object ImmersiveEntryPlanner {
    enum class OptionState { READY, DISABLED, REJECTED }
    data class Option(val id: String, val label: String, val state: OptionState,
                      val disabledReason: String? = null, val expiresAtMs: Long? = null)
    data class Plan(val generation: Long, val options: List<Option>, val empty: Boolean)
    data class PlaybackIntent(val optionId: String, val generation: Long)
    sealed class ChoiceResult {
        data class Accepted(val intent: PlaybackIntent) : ChoiceResult()
        data class Rejected(val reason: String) : ChoiceResult()
    }

    /** 规则：被拒绝来源不进入候选；暂不可用项保留并带禁用原因；
     *  单个可用项也只返回选择计划、绝不自动播放；无候选返回空状态计划。 */
    fun plan(generation: Long, options: List<Option>): Plan {
        val visible = options.filter { it.state != OptionState.REJECTED }
            .distinctBy { it.id }
        return Plan(generation, visible, visible.isEmpty())
    }

    /** 规则：只有明确选择 READY 项才产生意图；选过期/禁用/不存在项拒绝且不自动换项；
     *  代次不匹配（计划已刷新）要求重新生成计划。 */
    fun choose(plan: Plan, optionId: String, planGeneration: Long, nowMs: Long): ChoiceResult {
        if (planGeneration != plan.generation) return ChoiceResult.Rejected("stale_plan")
        val opt = plan.options.firstOrNull { it.id == optionId }
            ?: return ChoiceResult.Rejected("option_not_found")
        if (opt.state != OptionState.READY)
            return ChoiceResult.Rejected("option_disabled:${opt.disabledReason ?: "unknown"}")
        if (opt.expiresAtMs != null && nowMs > opt.expiresAtMs)
            return ChoiceResult.Rejected("option_expired")
        return ChoiceResult.Accepted(PlaybackIntent(opt.id, plan.generation))
    }
}
