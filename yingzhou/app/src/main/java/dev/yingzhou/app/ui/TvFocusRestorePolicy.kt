package dev.yingzhou.app.ui

/**
 * TV 遥控焦点恢复纯逻辑：列表刷新/返回页面后把焦点还给用户原来的位置。
 * 思路参考 jellyfin-androidtv 的 TV 焦点与继续观看、leancast/DreamPlayer 的 TV 场景，
 * 只借鉴口径，不复制代码；不依赖具体 View。
 */
object TvFocusRestorePolicy {

    data class Item(val id: String, val group: String, val visible: Boolean = true, val focusable: Boolean = true)

    data class Request(
        val targetId: String,
        val targetGroup: String,
        /** 发起恢复时的导航代次；页面已切走（代次变了）就丢弃。 */
        val generation: Int,
        val currentGeneration: Int,
        /** 等待布局期间用户已主动移动焦点 -> 不抢。 */
        val userMovedFocus: Boolean = false,
        /** 模态层/焦点锁定中 -> 不抢，等上层重新请求。 */
        val focusLocked: Boolean = false,
        val defaultId: String? = null,
    )

    enum class Reason { EXACT, NEIGHBOR_SAME_GROUP, PAGE_DEFAULT, NONE, STALE_GENERATION, USER_MOVED, LOCKED }

    data class Decision(val focusId: String?, val reason: Reason)

    /**
     * 规则：原项仍在且可见可聚焦 -> 原项；原项没了 -> 同组离原位置最近的可用项；
     * 再不行 -> 页面默认焦点；都没有 -> NONE。
     * 代次不匹配/用户已动/焦点锁定一律不恢复（返回对应原因，不抢焦点）。
     */
    fun restore(items: List<Item>, request: Request, previousIndex: Int = -1): Decision {
        if (request.generation != request.currentGeneration) return Decision(null, Reason.STALE_GENERATION)
        if (request.userMovedFocus) return Decision(null, Reason.USER_MOVED)
        if (request.focusLocked) return Decision(null, Reason.LOCKED)
        val usable = items.filter { it.visible && it.focusable }
        usable.firstOrNull { it.id == request.targetId }?.let { return Decision(it.id, Reason.EXACT) }
        val sameGroup = usable.filter { it.group == request.targetGroup }
        if (sameGroup.isNotEmpty()) {
            val picked = if (previousIndex < 0) sameGroup.first()
            else sameGroup.minByOrNull { kotlin.math.abs(items.indexOf(it) - previousIndex) } ?: sameGroup.first()
            return Decision(picked.id, Reason.NEIGHBOR_SAME_GROUP)
        }
        val def = request.defaultId?.let { id -> usable.firstOrNull { it.id == id } }
        if (def != null) return Decision(def.id, Reason.PAGE_DEFAULT)
        return Decision(null, Reason.NONE)
    }
}
