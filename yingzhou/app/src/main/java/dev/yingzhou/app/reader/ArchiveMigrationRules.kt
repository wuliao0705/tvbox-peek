package dev.yingzhou.app.reader

/**
 * Archive 阅读环境搬迁的纯规则层（学思路、独立重写，不含 GPL 代码）：
 * 能力位驱动显隐、在架身份匹配、发现状态点。UI 只读这里的结论。
 */

/** 书源发现状态点：无发现能力不出点；有发现且启用=强调；有发现被关=警示。 */
enum class ExploreDot { NONE, ON, OFF }

fun exploreDot(exploreDeclared: Boolean, exploreEnabled: Boolean, sourceEnabled: Boolean): ExploreDot = when {
    !exploreDeclared -> ExploreDot.NONE
    exploreEnabled && sourceEnabled -> ExploreDot.ON
    else -> ExploreDot.OFF
}

/** 在架身份：同源同 id 最强；其次书名+作者；作者缺失时只认书名+同源，避免同名误标。 */
data class ShelfIdentity(val sourceId: String, val vodId: String, val name: String, val author: String)

private val identityNoise = Regex("[\\s　·・:：\\-—_《》<>\"'“”‘’]")

/** 书名/作者规范化：去空白标点书名号后小写。合并与在架匹配共用同一口径。 */
internal fun normIdentity(text: String): String =
    text.trim().lowercase().replace(identityNoise, "")

fun shelfIdentityKeys(id: ShelfIdentity): Set<String> {
    val keys = mutableSetOf<String>()
    if (id.sourceId.isNotBlank() && id.vodId.isNotBlank()) keys += "id:${id.sourceId}|${id.vodId}"
    val name = normIdentity(id.name)
    val author = normIdentity(id.author)
    if (name.isNotBlank() && author.isNotBlank()) keys += "na:$name|$author"
    if (name.isNotBlank() && id.sourceId.isNotBlank()) keys += "ns:$name|${id.sourceId}"
    return keys
}

/**
 * 在架索引：书架变化时建一次，发现/搜索每张卡 O(1) 查询。
 * 旧版每卡全表扫描且每本都重算规范化（还新建 Regex），书架几百本时
 * 滚动组合新卡明显掉帧。语义与逐本比对完全一致：
 * 同源同 id 最强；书名+作者次之；书名+同源仅在作者不冲突时成立
 * （双方作者都明确且不同＝同名不同书，只认 id）。
 */
class ShelfIndex(shelf: Collection<ShelfIdentity>) {
    private val ids = HashSet<String>()
    private val nameAuthor = HashSet<String>()
    // "书名|源" -> 该组在架书的规范化作者集合（含空串）
    private val nameSourceAuthors = HashMap<String, MutableSet<String>>()

    init {
        for (other in shelf) {
            if (other.sourceId.isNotBlank() && other.vodId.isNotBlank())
                ids += "${other.sourceId}|${other.vodId}"
            val name = normIdentity(other.name)
            if (name.isBlank()) continue
            val author = normIdentity(other.author)
            if (author.isNotBlank()) nameAuthor += "$name|$author"
            if (other.sourceId.isNotBlank())
                nameSourceAuthors.getOrPut("$name|${other.sourceId}") { HashSet() } += author
        }
    }

    fun contains(candidate: ShelfIdentity): Boolean {
        if (candidate.sourceId.isNotBlank() && candidate.vodId.isNotBlank() &&
            "${candidate.sourceId}|${candidate.vodId}" in ids) return true
        val name = normIdentity(candidate.name)
        if (name.isBlank()) return false
        val author = normIdentity(candidate.author)
        if (author.isNotBlank() && "$name|$author" in nameAuthor) return true
        if (candidate.sourceId.isBlank()) return false
        val authors = nameSourceAuthors["$name|${candidate.sourceId}"] ?: return false
        // 作者冲突（双方明确且不同）时书名+同源不成立；任一侧缺作者可成立。
        return author.isEmpty() || authors.any { it.isEmpty() || it == author }
    }
}

fun isOnShelf(candidate: ShelfIdentity, shelf: Collection<ShelfIdentity>): Boolean =
    shelf.isNotEmpty() && ShelfIndex(shelf).contains(candidate)

/** 校验结果副标题：成功/失败一句话，超长截断，空结果不出副标题。 */
fun validateSubtitle(ok: Boolean, detail: String): String {
    val text = detail.trim().replace(Regex("\\s+"), " ")
    if (text.isEmpty()) return ""
    val prefix = if (ok) "校验通过 · " else "校验未通过 · "
    val body = text.removePrefix("校验通过").removePrefix("校验未通过").trim(' ', '·', '：', ':')
    return (prefix + body).take(80)
}
