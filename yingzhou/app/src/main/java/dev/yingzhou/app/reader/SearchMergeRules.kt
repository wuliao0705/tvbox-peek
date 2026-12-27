package dev.yingzhou.app.reader

/**
 * 多源搜索结果同书合并纯规则（学 Archive 思路、独立重写）：
 * 同名同作者视为同一本书合并成一条并显示来源数；作者不同不合并，
 * 避免同名不同书误并。合并只影响展示分组，每条原始结果仍可单独打开。
 */

/** 合并判定所需的最小命中事实；[payload] 是 UI 的原始结果对象，原样保留。 */
data class SearchHit<T>(
    val sourceId: String,
    val sourceName: String,
    val bookId: String,
    val name: String,
    val author: String,
    /** 信息完整度（封面/作者/简介等），同书多条时挑最完整的一条作主条。 */
    val richness: Int = 0,
    val payload: T,
)

data class MergedSearchHit<T>(
    /** 主条：同书里信息最完整的一条，点击默认打开它（多源时 UI 先让用户选源）。 */
    val primary: SearchHit<T>,
    /** 该书全部命中（同源同 id 已去重），主条在首位、其余按出现序。 */
    val hits: List<SearchHit<T>>,
) {
    val sourceCount: Int get() = hits.map { it.sourceId }.distinct().size
    val sourceNames: List<String> get() = hits.map { it.sourceName }.filter { it.isNotBlank() }.distinct()
    /** 来源数文案；单源返回空串，UI 据此不显示徽标。 */
    val sourceCountLabel: String get() = if (sourceCount > 1) "$sourceCount 个来源" else ""
}

/** 同书键：规范化书名+作者。书名为空返回 null＝不参与合并，单独成条。 */
fun mergedBookKey(name: String, author: String): String? {
    val title = normIdentity(name)
    if (title.isEmpty()) return null
    return "$title|${normIdentity(author)}"
}

/**
 * 合并多源命中：先按同源同 id 去重（同源分页重复），再按同书键分组；
 * 组序＝首次出现序（先返回的源靠前），组内主条＝完整度最高者（同分取先到）。
 */
fun <T> mergeSearchHits(hits: List<SearchHit<T>>): List<MergedSearchHit<T>> {
    // 同源同 id 去重保留首次位置，但内容取完整度最高者（续页常返回更全的记录）。
    val byId = linkedMapOf<String, SearchHit<T>>()
    for (hit in hits) {
        if (hit.bookId.isBlank()) continue
        val key = "${hit.sourceId}\u0000${hit.bookId}"
        val old = byId[key]
        if (old == null || hit.richness > old.richness) byId[key] = hit
    }
    val deduped = byId.values.toList()
    // 无作者命中（不少源搜索结果不带作者）：同名下只有一个明确作者时并入该组，
    // 否则同书会因一条缺作者重复出现；同名多作者并存时无作者条单独成组，
    // 不猜归属、避免同名不同书误并。
    val authorsByTitle = deduped.groupBy({ normIdentity(it.name) },
        { normIdentity(it.author) })
        .mapValues { (_, authors) -> authors.filter { it.isNotEmpty() }.distinct() }
    val groups = linkedMapOf<String, MutableList<SearchHit<T>>>()
    var anonymous = 0
    for (hit in deduped) {
        val title = normIdentity(hit.name)
        val key = when {
            title.isEmpty() -> "anon:${anonymous++}"
            normIdentity(hit.author).isNotEmpty() -> mergedBookKey(hit.name, hit.author)!!
            // 全无作者信息时按书名合并（旧口径）；恰一个明确作者时并入该组。
            (authorsByTitle[title]?.size ?: 0) <= 1 ->
                "$title|${authorsByTitle[title]?.singleOrNull().orEmpty()}"
            else -> "anon:${anonymous++}"
        }
        groups.getOrPut(key) { mutableListOf() } += hit
    }
    return groups.values.map { group ->
        val primary = group.maxByOrNull { it.richness } ?: group.first()
        MergedSearchHit(primary, listOf(primary) + group.filter { it !== primary })
    }
}
