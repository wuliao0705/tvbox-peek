package dev.yingzhou.app.gapfix

/**
* 全局搜索结果归一/去重/排序（纯逻辑）。
*
* 背景：多源并发搜索时同一部片在各源标题写法不一（全半角、标点、
* 「第x季/Season x」、年份后缀），直接拼接会出现一屏重复且好源被埋。
* 本对象做标题归一键、跨源去重（保留信息最全的一条并记录来源数）、
* 与关键词的相关度评分。影视/阅读/音乐/TG 搜索共用同一套规则。
*/
object SearchRank {

data class Hit(
val title: String,
val sourceId: String,
val itemId: String,
val year: Int = 0,
val remarks: String = "",
val hasPoster: Boolean = false,
)

data class Ranked(val hit: Hit, val score: Int, val sourceCount: Int)

private val PUNCT = Regex("[\\s·・:：\\-—_.,，。!！?？'\"“”‘’()（）\\[\\]/\\\\|]+")
private val SEASON = Regex("(第[0-9一二三四五六七八九十]+季|season\\s*[0-9]+|s[0-9]{1,2}(?![0-9]))", RegexOption.IGNORE_CASE)
private val YEAR_SUFFIX = Regex("[\\(（]?\\s*(19|20)[0-9]{2}\\s*[\\)）]?\\s*$")

/** 归一键：全角转半角、去标点空格、去季/年后缀、小写。 */
fun normalizeKey(title: String): String {
val half = buildString(title.length) {
for (c in title) {
append(
when {
c == '　' -> ' '
c.code in 0xFF01..0xFF5E -> (c.code - 0xFEE0).toChar()
else -> c
}
)
}
}
return half.lowercase()
.replace(YEAR_SUFFIX, "")
.replace(SEASON, "")
.replace(PUNCT, "")
.trim()
}

/** 相关度：精确 > 前缀 > 包含 > 备注命中；有海报/年份微加分。 */
fun score(query: String, hit: Hit): Int {
val q = normalizeKey(query)
if (q.isEmpty()) return 0
val t = normalizeKey(hit.title)
var s = when {
t == q -> 100
t.startsWith(q) -> 80
t.contains(q) -> 60
q.contains(t) && t.isNotEmpty() -> 40
else -> 0
}
if (s > 0) {
if (hit.hasPoster) s += 3
if (hit.year > 0) s += 2
if (hit.remarks.contains("完结") || hit.remarks.contains("全集")) s += 1
}
return s
}

/**
* 去重 + 排序：同归一键只留评分最高（并列取信息更全）的一条，
* sourceCount 记录该片在几个源出现（多源都有≈更可靠，微加权）。
* 评分 0 的结果剔除（源站塞的无关推荐不进全局搜索）。
*/
fun rank(query: String, hits: List<Hit>): List<Ranked> {
val groups = LinkedHashMap<String, MutableList<Hit>>()
for (h in hits) {
if (h.title.isBlank() || h.itemId.isBlank()) continue
groups.getOrPut(normalizeKey(h.title)) { mutableListOf()} += h
}
val out = mutableListOf<Ranked>()
for ((_, group) in groups) {
val best = group.maxWithOrNull(
compareBy<Hit>({ score(query, it)}, { it.hasPoster}, { it.year})
)?: continue
val sc = score(query, best)
if (sc <= 0) continue
val sources = group.map { it.sourceId}.distinct().size
out += Ranked(best, sc + minOf(sources - 1, 5), sources)
}
return out.sortedWith(compareByDescending<Ranked> { it.score}.thenBy { it.hit.title})
}
}
