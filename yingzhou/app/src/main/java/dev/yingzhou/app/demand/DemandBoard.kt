package dev.yingzhou.app.demand

// 作者：无聊
// 需求榜单状态机：蒸馏 JieBuDiao AI 工作云台机制（每日额度/查重/投票/巡检/状态流转）。

enum class DemandStatus { PUBLISHED, EVALUATING, PENDING_APPROVAL, WORKING, DONE, REJECTED }

data class DemandItem(
    val id: String,
    val title: String,
    val authorId: String,
    val dayKey: String,
    val votes: Set<String> = emptySet(),
    val status: DemandStatus = DemandStatus.PUBLISHED,
)

object DemandBoardRules {
    const val DAILY_LIMIT = 3
    const val PATROL_TOP_N = 3

    private val TRANSITIONS: Map<DemandStatus, Set<DemandStatus>> = mapOf(
        DemandStatus.PUBLISHED to setOf(DemandStatus.EVALUATING, DemandStatus.REJECTED),
        DemandStatus.EVALUATING to setOf(DemandStatus.PENDING_APPROVAL, DemandStatus.REJECTED),
        DemandStatus.PENDING_APPROVAL to setOf(DemandStatus.WORKING, DemandStatus.REJECTED),
        DemandStatus.WORKING to setOf(DemandStatus.DONE, DemandStatus.REJECTED),
        DemandStatus.DONE to emptySet(),
        DemandStatus.REJECTED to emptySet(),
    )

    fun canTransition(from: DemandStatus, to: DemandStatus): Boolean =
        to in TRANSITIONS[from].orEmpty()

    fun isOpen(item: DemandItem): Boolean =
        item.status != DemandStatus.DONE && item.status != DemandStatus.REJECTED

    /** 标题归一化查重：去空白标点小写。 */
    fun normalizeTitle(title: String): String =
        title.lowercase().filter { it.isLetterOrDigit() }

    fun findDuplicate(items: List<DemandItem>, title: String): DemandItem? {
        val key = normalizeTitle(title)
        if (key.isEmpty()) return null
        return items.firstOrNull { isOpen(it) && normalizeTitle(it.title) == key }
    }

    fun remainingToday(items: List<DemandItem>, authorId: String, dayKey: String): Int =
        (DAILY_LIMIT - items.count { it.authorId == authorId && it.dayKey == dayKey })
            .coerceAtLeast(0)

    /** 提交：额度内、无重复才上榜，自动锁定作者 1 票。返回错误文案，null 为成功。 */
    fun submitError(items: List<DemandItem>, authorId: String, dayKey: String, title: String): String? = when {
        title.isBlank() -> "标题不能为空"
        title.trim().length > 60 -> "标题太长，请控制在 60 字内"
        remainingToday(items, authorId, dayKey) <= 0 -> "今日额度已用完"
        findDuplicate(items, title) != null -> "已有同名需求，去给它点赞"
        else -> null
    }

    fun newItem(id: String, title: String, authorId: String, dayKey: String): DemandItem =
        DemandItem(id, title.trim(), authorId, dayKey, votes = setOf(authorId))

    /** 作者自己的票锁定不可取消；他人可切换。 */
    fun toggleVote(item: DemandItem, voterId: String): DemandItem = when {
        voterId.isBlank() || voterId == item.authorId -> item
        voterId in item.votes -> item.copy(votes = item.votes - voterId)
        else -> item.copy(votes = item.votes + voterId)
    }

    /** 巡检：已发布按票数取前 N（同票先提交者优先由调用方稳定排序保证）。 */
    fun patrol(items: List<DemandItem>, topN: Int = PATROL_TOP_N): List<DemandItem> =
        items.filter { it.status == DemandStatus.PUBLISHED }
            .sortedByDescending { it.votes.size }
            .take(topN.coerceAtLeast(0))
}
