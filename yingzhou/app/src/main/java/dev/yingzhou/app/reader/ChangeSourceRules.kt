package dev.yingzhou.app.reader

// 作者：无聊
// 换源迁移纯规则（学 Archive 换源思路、独立重写，不含 GPL 代码）：
// 只产出迁移计划，不联网、不写书架/缓存。执行层按计划落盘：
// 进度/分组/置顶继承、同名同作者才认同一本书、章节缓存按章号/章名重映射，
// 对不上的章节缓存宁可丢弃也不错挂到别的章节。

object ChangeSourceRules {

enum class BookMatch { SAME_NAME_AUTHOR, NAME_ONLY_AUTHOR_MISSING, REJECT}

enum class ProgressReason { CHAPTER_NUMBER, CHAPTER_TITLE, INDEX_CLAMPED, NO_CHAPTERS, NO_HISTORY}

/**
 * 执行顺序（执行层必须照此落盘）：先把新书完整建好（入架/分组/置顶/进度/缓存），
 * 最后才删旧书。任一步失败时旧书都还在，绝不出现「旧的删了、新的没建好」。
 */
enum class MigrationStep { ADD_NEW, APPLY_GROUP_PIN, RECORD_PROGRESS, REMAP_CACHE, REMOVE_OLD }

/** 旧书在架状态（执行层从书架记录填）。 */
data class OldBook(
val name: String,
val author: String,
val group: String,
val pinned: Boolean,
val chapterIndex: Int,
val chapterName: String,
val lastReadAt: Long,
)

/** 新源候选书（执行层从搜索/详情填）；chapters 为新目录章名序，tokens 与之对齐。 */
data class Candidate(
val name: String,
val author: String,
val chapterNames: List<String>,
val chapterTokens: List<String> = emptyList(),
)

/** 一条章节缓存重映射：旧章节标识 -> 新章节标识（同章才配对）。 */
data class CacheRemap(val oldToken: String, val newToken: String, val chapterIndex: Int)

data class MigrationPlan(
val match: BookMatch,
/** 继承的分组名；目标分组集没有时 [createGroup] 为 true，执行层先建组再移入，不静默降默认组。 */
val group: String,
val createGroup: Boolean,
val pinned: Boolean,
/** 新目录中的进度章序；-1 表示无进度可继承（未读或新目录为空）。 */
val progressIndex: Int,
val progressReason: ProgressReason,
val cacheRemaps: List<CacheRemap>,
)

private fun norm(text: String): String = text.trim().lowercase()
.removePrefix("作者：").removePrefix("作者:")
.replace(Regex("[\\s　·・:：\\-—_《》<>\"'“”‘’\\[\\]()（）]"), "")

/**
* 同一本书判定：书名归一后必须相同；双方作者都非空时必须相同，
* 任一作者缺失只按书名认（NAME_ONLY_AUTHOR_MISSING，执行层应让用户确认）。
* 同名异作者一律 REJECT，不拿进度/缓存去套另一本书。
*/
fun matchBook(oldName: String, oldAuthor: String, candidateName: String, candidateAuthor: String): BookMatch {
val oldTitle = norm(oldName)
if (oldTitle.isBlank() || oldTitle!= norm(candidateName)) return BookMatch.REJECT
val a = norm(oldAuthor)
val b = norm(candidateAuthor)
return when {
a.isNotBlank() && b.isNotBlank() ->
if (a == b) BookMatch.SAME_NAME_AUTHOR else BookMatch.REJECT
else -> BookMatch.NAME_ONLY_AUTHOR_MISSING
}
}

/**
* 进度章定位：先按章号唯一命中，再按章名归一唯一命中，
* 都对不上才按旧章序钳制到新目录范围内（同序大概率同章）。
* 章号/章名在新目录里重复出现时不猜，落到钳制。
*/
fun locateProgress(old: OldBook, newChapterNames: List<String>): Pair<Int, ProgressReason> {
if (newChapterNames.isEmpty()) return -1 to ProgressReason.NO_CHAPTERS
if (old.lastReadAt <= 0L && old.chapterName.isBlank() && old.chapterIndex <= 0) {
return -1 to ProgressReason.NO_HISTORY
}
val number = LegadoLoadRules.chapterNumber(old.chapterName)
if (number!= null) {
val hits = newChapterNames.indices.filter {
LegadoLoadRules.chapterNumber(newChapterNames[it]) == number
}
if (hits.size == 1) return hits.single() to ProgressReason.CHAPTER_NUMBER
}
val title = norm(old.chapterName)
if (title.isNotBlank()) {
val hits = newChapterNames.indices.filter { norm(newChapterNames[it]) == title}
if (hits.size == 1) return hits.single() to ProgressReason.CHAPTER_TITLE
}
return old.chapterIndex.coerceIn(0, newChapterNames.lastIndex) to ProgressReason.INDEX_CLAMPED
}

/**
* 章节缓存重映射计划：旧目录每章按章号（优先）或章名唯一对应到新目录同章，
* 才生成 oldToken -> newToken；重复章号/章名、对应不上的旧章一律不映射。
* 同一新章只被一条旧章占用（先到先得，后到丢弃），避免两份缓存互相覆盖。
*/
fun cacheRemapPlan(
oldChapterNames: List<String>,
oldChapterTokens: List<String>,
candidate: Candidate,
): List<CacheRemap> {
if (oldChapterNames.isEmpty() || candidate.chapterNames.isEmpty()) return emptyList()
if (oldChapterTokens.size!= oldChapterNames.size) return emptyList()
if (candidate.chapterTokens.size!= candidate.chapterNames.size) return emptyList()

fun uniqueIndex(values: List<String>, key: (String) -> Any?): Map<Any, Int> {
val seen = mutableMapOf<Any, Int>()
val dup = mutableSetOf<Any>()
values.forEachIndexed { index, name ->
val k = key(name)?: return@forEachIndexed
if (k in seen) dup += k else seen[k] = index
}
dup.forEach { seen.remove(it)}
return seen
}
val byNumber = uniqueIndex(candidate.chapterNames) { LegadoLoadRules.chapterNumber(it)}
val byTitle = uniqueIndex(candidate.chapterNames) { norm(it).takeIf { t -> t.isNotBlank()}}

val usedNew = mutableSetOf<Int>()
val plan = mutableListOf<CacheRemap>()
oldChapterNames.forEachIndexed { oldIndex, name ->
val oldToken = oldChapterTokens[oldIndex]
if (oldToken.isBlank()) return@forEachIndexed
val number = LegadoLoadRules.chapterNumber(name)
val target = (number?.let { byNumber[it]}?: byTitle[norm(name)])
?.takeIf { it!in usedNew}?: return@forEachIndexed
val newToken = candidate.chapterTokens[target]
if (newToken.isBlank() || newToken == oldToken) return@forEachIndexed
usedNew += target
plan += CacheRemap(oldToken, newToken, target)
}
return plan
}

/**
* 完整迁移计划；REJECT 返回 null（不许换源到另一本书）。
* 分组原样继承（缺组时标记创建）、置顶继承、进度与缓存按上规则定位。
*/
fun plan(
old: OldBook,
candidate: Candidate,
existingGroups: Collection<String>,
oldChapterNames: List<String> = emptyList(),
oldChapterTokens: List<String> = emptyList(),
): MigrationPlan? {
val match = matchBook(old.name, old.author, candidate.name, candidate.author)
if (match == BookMatch.REJECT) return null
val group = old.group.trim().ifBlank { "默认"}
val (progressIndex, reason) = locateProgress(old, candidate.chapterNames)
return MigrationPlan(
match = match,
group = group,
createGroup = group!in existingGroups,
pinned = old.pinned,
progressIndex = progressIndex,
progressReason = reason,
cacheRemaps = cacheRemapPlan(oldChapterNames, oldChapterTokens, candidate),
)
}
/** 按在架状态/进度/缓存计划生成执行步骤；试读（不在架）不写书架，只切目标。 */
fun executionSteps(onShelf: Boolean, plan: MigrationPlan): List<MigrationStep> {
    if (!onShelf) return emptyList()
    return buildList {
        add(MigrationStep.ADD_NEW)
        add(MigrationStep.APPLY_GROUP_PIN)
        if (plan.progressIndex >= 0) add(MigrationStep.RECORD_PROGRESS)
        if (plan.cacheRemaps.isNotEmpty()) add(MigrationStep.REMAP_CACHE)
        add(MigrationStep.REMOVE_OLD)
    }
}

/**
 * 迁移中途失败时是否回滚删除新书：新书是本次新建的才删（恢复到换源前）；
 * 新书本来就独立在架时绝不删它（那是用户原有的记录）；旧书已删完则不回滚。
 */
fun shouldRollbackNew(newPreexisting: Boolean, removeOldDone: Boolean): Boolean =
    !newPreexisting && !removeOldDone

/** 候选排序：同名同作者优先，作者缺失靠后；同档保持搜索到达顺序（稳定排序）。 */
fun <T> sortCandidates(items: List<T>, match: (T) -> BookMatch): List<T> =
    items.sortedBy { when (match(it)) {
        BookMatch.SAME_NAME_AUTHOR -> 0
        BookMatch.NAME_ONLY_AUTHOR_MISSING -> 1
        BookMatch.REJECT -> 2
    } }
}
