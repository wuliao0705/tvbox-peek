package dev.yingzhou.app.data

/**
 * 本地媒体索引对账纯逻辑。
 * 思路参考 qianmokano/Asukaplayer（Apache-2.0，local-first 索引媒体库+持久播放状态），
 * 只借鉴概念，不复制代码。只出对账计划，不删文件、不清播放状态。
 */
object LocalMediaIndexReconcilePlanner {
    data class Entry(val id: String, val stableId: String? = null, val uri: String,
                     val sizeBytes: Long = 0L, val modifiedMs: Long = 0L)
    data class Plan(val keepIds: List<String>, val addUris: List<String>,
                    val renameMatches: Map<String, String>,
                    val pendingDeleteIds: List<String>,
                    val softDeleteCandidateIds: List<String>,
                    val ambiguousIds: List<String>, val reason: String = "")

    /** 规则：扫描不完整/无权限时全保留、不增不删（防误删）；
     *  先稳定 ID 后 URI 匹配；重命名只认大小+修改时间双证据且双方唯一，
     *  多对一标歧义不合并；删除需连续两次完整扫描都缺失才成候选。 */
    fun plan(old: List<Entry>, scanned: List<Entry>, scanComplete: Boolean,
             permissionOk: Boolean, priorMissCounts: Map<String, Int> = emptyMap()): Plan {
        if (!scanComplete || !permissionOk)
            return Plan(old.map { it.id }, emptyList(), emptyMap(), emptyList(),
                        emptyList(), emptyList(), "scan_incomplete")
        val matchedOld = mutableSetOf<String>()
        val matchedNew = mutableSetOf<Int>()
        scanned.forEachIndexed { i, n ->
            val hit = old.firstOrNull { o ->
                o.id !in matchedOld &&
                ((n.stableId != null && o.stableId == n.stableId) || o.uri == n.uri)
            }
            if (hit != null) { matchedOld += hit.id; matchedNew += i }
        }
        val restOld = old.filter { it.id !in matchedOld }
        val restNew = scanned.filterIndexed { i, _ -> i !in matchedNew }
        val renames = mutableMapOf<String, String>()
        val ambiguous = mutableListOf<String>()
        val usedNewUris = mutableSetOf<String>()
        for (o in restOld) {
            if (o.sizeBytes <= 0L || o.modifiedMs <= 0L) continue
            val cands = restNew.filter {
                it.uri !in usedNewUris && it.sizeBytes == o.sizeBytes &&
                it.modifiedMs == o.modifiedMs }
            val rivals = restOld.count {
                it.sizeBytes == o.sizeBytes && it.modifiedMs == o.modifiedMs }
            when {
                cands.size == 1 && rivals == 1 -> {
                    renames[o.id] = cands[0].uri; usedNewUris += cands[0].uri }
                cands.isNotEmpty() -> ambiguous += o.id
            }
        }
        val gone = restOld.filter { it.id !in renames && it.id !in ambiguous }
        val pending = gone.filter { (priorMissCounts[it.id] ?: 0) + 1 < 2 }.map { it.id }
        val softDelete = gone.filter { (priorMissCounts[it.id] ?: 0) + 1 >= 2 }.map { it.id }
        return Plan(
            keepIds = old.filter { it.id in matchedOld || it.id in renames ||
                                     it.id in ambiguous || it.id in pending }.map { it.id },
            addUris = restNew.filter { it.uri !in usedNewUris }.map { it.uri },
            renameMatches = renames, pendingDeleteIds = pending,
            softDeleteCandidateIds = softDelete, ambiguousIds = ambiguous)
    }
}
