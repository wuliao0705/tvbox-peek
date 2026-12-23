package dev.yingzhou.app.data

import dev.yingzhou.app.gapfix.SearchRank

/**
 * 历史跨源合并与进度迁移（自主想法 05+06，纯逻辑可单测）。
 *
 * 合并只影响呈现、不删数据：同剧换源看生成的多条历史（键=sourceId+vodId）
 * 按「归一标题+季」合成一卡，primary=最近真播放过的一条，其余为 variants。
 * 防误合并：季不同不合并（第一季/第二季分开）；归一标题为空不合并；
 * 类型都非空且不同（如电影 vs 电视剧同名）不合并。
 *
 * 进度迁移口径（串集比丢进度更伤）：目标集单里集号精确对上才带进度；
 * 只有集索引位置对得上（集名无数字）只定位到集、不带进度并明示；
 * 对不上不迁移。已看完的进度不迁移（换源重看从该集开头）。
 */
object CrossSourceHistory {

    data class Group(
        val key: String,
        val primary: LibraryStore.HistoryEntry,
        val variants: List<LibraryStore.HistoryEntry>,
    ) {
        val sourceCount: Int get() = variants.map { it.sourceId }.distinct().size
    }

    private const val CN_DIGITS = "一二三四五六七八九十"
    private val SEASON = Regex(
        "(第[0-9一二三四五六七八九十]+季|season\\s*[0-9]+|s[0-9]{1,2}(?![0-9]))",
        RegexOption.IGNORE_CASE,
    )

    /** 合并键；不可合并（标题归一为空）回 null，调用方单独成组。 */
    fun mergeKey(entry: LibraryStore.HistoryEntry): String? {
        val title = SearchRank.normalizeKey(entry.vodName)
        if (title.isBlank()) return null
        // 季号数字归一：「第二季」与「第2季」/Season 2 视为同一季。
        val seasonRaw = SEASON.find(entry.vodName)?.value?.lowercase().orEmpty()
        val seasonNumber = Regex("[0-9]+").find(seasonRaw)?.value?.toIntOrNull()
            ?: seasonRaw.firstOrNull { it in CN_DIGITS }
                ?.let { CN_DIGITS.indexOf(it) + 1 }
        val season = seasonNumber?.let { "s$it" } ?: seasonRaw.replace(Regex("\\s+"), "")
        return "$title|$season"
    }

    fun group(history: List<LibraryStore.HistoryEntry>): List<Group> {
        val buckets = LinkedHashMap<String, MutableList<LibraryStore.HistoryEntry>>()
        history.forEach { entry ->
            val key = mergeKey(entry) ?: "single|${entry.sourceId}|${entry.vodId}"
            buckets.getOrPut(key) { mutableListOf() } += entry
        }
        return buckets.map { (key, entries) ->
            // 类型冲突拆组：同键内类型都非空且不同，保留 primary 类型的一组，
            // 其余各自成组，避免同名电影/电视剧误合并。
            val primary = entries.maxWithOrNull(
                compareBy<LibraryStore.HistoryEntry>({ !it.isMetadataOnly }, { it.updatedAt }),
            ) ?: entries.first()
            val sameKind = entries.filter {
                it.typeName.isBlank() || primary.typeName.isBlank() ||
                    it.typeName == primary.typeName
            }
            Group(key, primary, sameKind.sortedByDescending { it.updatedAt })
        }.sortedByDescending { it.primary.updatedAt }
    }

    /** 被类型冲突拆出的条目也须呈现：group 的补集单独成组，不丢历史。 */
    fun groupAll(history: List<LibraryStore.HistoryEntry>): List<Group> {
        val groups = group(history)
        val covered = groups.flatMap { it.variants }
            .map { it.sourceId to it.vodId }.toSet()
        val leftovers = history.filter { (it.sourceId to it.vodId) !in covered }
            .map { Group("single|${it.sourceId}|${it.vodId}", it, listOf(it)) }
        return (groups + leftovers).sortedByDescending { it.primary.updatedAt }
    }

    enum class MigrationKind { EXACT_EPISODE, INDEX_ONLY, NONE }

    data class Migration(
        val kind: MigrationKind,
        val targetEpisodeIndex: Int = -1,
        val positionMs: Long = 0L,
        val notice: String = "",
    )

    /**
     * 把 [from] 的进度迁到目标源集单 [targetEpisodeNames]。
     * 集号从集名解析（第N集/EPN）；目标集单集号重复或倒序视为不可信，
     * 只按索引定位、不带进度。
     */
    fun migrate(
        from: LibraryStore.HistoryEntry,
        targetEpisodeNames: List<String>,
    ): Migration {
        if (targetEpisodeNames.isEmpty() || from.isMetadataOnly) {
            return Migration(MigrationKind.NONE, notice = "没有可迁移的播放进度")
        }
        val fromNumber = dev.yingzhou.app.follow.FollowCenterRules
            .episodeNumber(from.episodeName)
        val targetNumbers = targetEpisodeNames.map {
            dev.yingzhou.app.follow.FollowCenterRules.episodeNumber(it)
        }
        val trusted = targetNumbers.all { it > 0 } &&
            targetNumbers.distinct().size == targetNumbers.size &&
            targetNumbers == targetNumbers.sorted()
        if (fromNumber > 0 && trusted) {
            val index = targetNumbers.indexOf(fromNumber)
            if (index >= 0) {
                val finished = ContinueWatchingRules.isFinished(from.positionMs, from.durationMs)
                return Migration(
                    MigrationKind.EXACT_EPISODE,
                    targetEpisodeIndex = index,
                    positionMs = if (finished) 0L else from.positionMs,
                    notice = if (finished) "已定位到第 $fromNumber 集（上次已看完，从头播）"
                        else "已按集号定位到第 $fromNumber 集并带上进度",
                )
            }
            return Migration(MigrationKind.NONE,
                notice = "目标源没有第 $fromNumber 集，未迁移进度")
        }
        // 集号不可信：只按索引定位（索引在目标集单范围内），不带进度。
        if (from.episodeIndex in targetEpisodeNames.indices) {
            return Migration(
                MigrationKind.INDEX_ONLY,
                targetEpisodeIndex = from.episodeIndex,
                positionMs = 0L,
                notice = "集号对不上，只定位到相同序号的集，未带进度",
            )
        }
        return Migration(MigrationKind.NONE, notice = "集数对不上，未迁移进度")
    }
}
