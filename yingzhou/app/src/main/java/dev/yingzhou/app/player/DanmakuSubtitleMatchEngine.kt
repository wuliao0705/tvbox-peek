package dev.yingzhou.app.player

/**
* 弹幕/字幕候选匹配（蒸馏自 xyoye/DanDanPlayForAndroid 的自动匹配思路，只学概念，独立实现）。
* 标题规范化 + 集数解析 + 确定性打分：季度冲突/类型不符直接拒绝，
* 最高分并列返回 Ambiguous 不自动选，低于阈值 Rejected。只做决策不做 IO。
*/
object DanmakuSubtitleMatchEngine {
enum class Kind { MAIN, OVA, SPECIAL, MOVIE}
enum class Verdict { MATCHED, AMBIGUOUS, REJECTED}
data class Media(val title: String, val workId: String = "", val season: Int = 0,
val episode: Int = 0, val kind: Kind = Kind.MAIN)
data class Candidate(val id: String, val title: String, val workId: String = "",
val season: Int = 0, val episode: Int = 0, val kind: Kind = Kind.MAIN)
data class Scored(val candidate: Candidate, val score: Int, val reasons: List<String>)
data class Decision(val verdict: Verdict, val best: Scored?, val ranked: List<Scored>)

const val THRESHOLD = 60

fun normalizeTitle(raw: String): String {
val half = raw.map { c -> when {
c in 'Ａ'..'Ｚ' -> 'A' + (c - 'Ａ')
c in 'ａ'..'ｚ' -> 'a' + (c - 'ａ')
c in '０'..'９' -> '0' + (c - '０')
c == '　' -> ' '
else -> c
}}.joinToString("")
return half.lowercase()
.replace(Regex("[\\[\\]()（）<>《》「」『』:：·・\\-—_~～!！?？,，.。/\\\\|]+"), " ")
.replace(Regex("\\s+"), " ").trim()
}

/** 解析 S02E03 / EP03 / 第3话 / 第3集，返回 (季,集)，解析不到为 (0,0)。 */
fun parseEpisodeToken(raw: String): Pair<Int, Int> {
val s = raw.uppercase()
Regex("S(\\d{1,2})\\s*E(\\d{1,4})").find(s)?.let {
return it.groupValues[1].toInt() to it.groupValues[2].toInt()
}
Regex("(?:EP|E)\\s*(\\d{1,4})\\b").find(s)?.let { return 0 to it.groupValues[1].toInt()}
Regex("第\\s*(\\d{1,4})\\s*[话集話]").find(raw)?.let { return 0 to it.groupValues[1].toInt()}
return 0 to 0
}

private fun titleSimilarity(a: String, b: String): Int {
if (a.isEmpty() || b.isEmpty()) return 0
if (a == b) return 40
if (a.contains(b) || b.contains(a)) return 28
val ta = a.split(' ').toSet(); val tb = b.split(' ').toSet()
val inter = ta.intersect(tb).size
if (inter == 0) return 0
return (24.0 * inter / maxOf(ta.size, tb.size)).toInt()
}

fun score(media: Media, c: Candidate): Scored? {
if (media.kind!= c.kind) return null // 正片/OVA/特别篇/剧场版不互配
val (cs, ce) = if (c.season > 0 || c.episode > 0) c.season to c.episode
else parseEpisodeToken(c.title)
if (media.season > 0 && cs > 0 && media.season!= cs) return null // 季度冲突拒绝
if (media.episode > 0 && ce > 0 && media.episode!= ce) return null // 集数冲突拒绝
val reasons = mutableListOf<String>()
var score = 0
if (media.workId.isNotEmpty() && media.workId == c.workId) { score += 50; reasons += "作品ID精确"}
val sim = titleSimilarity(normalizeTitle(media.title), normalizeTitle(c.title))
if (sim > 0) { score += sim; reasons += "标题相似$sim"}
if (media.episode > 0 && ce == media.episode) { score += 20; reasons += "集数精确"}
if (media.season > 0 && cs == media.season) { score += 10; reasons += "季度精确"}
return Scored(c, score, reasons)
}

fun decide(media: Media, candidates: List<Candidate>): Decision {
val ranked = candidates.mapNotNull { score(media, it)}
.sortedWith(compareByDescending<Scored> { it.score}.thenBy { it.candidate.id})
val best = ranked.firstOrNull()
if (best == null || best.score < THRESHOLD) return Decision(Verdict.REJECTED, null, ranked)
val tied = ranked.count { it.score == best.score} > 1
return if (tied) Decision(Verdict.AMBIGUOUS, null, ranked)
else Decision(Verdict.MATCHED, best, ranked)
}

fun cacheKey(source: String, workId: String, season: Int, episode: Int, version: String): String =
listOf(source.trim().lowercase(), workId.trim(), season.toString(), episode.toString(),
version.trim()).joinToString("|")
}
