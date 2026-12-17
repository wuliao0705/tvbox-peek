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

/** 书名/作者规范化：去空白标点书名号后小写。合并与在架匹配共用同一口径。 */
internal fun normIdentity(text: String): String =
    text.trim().lowercase().replace(Regex("[\\s　·・:：\\-—_《》<>\"'“”‘’]"), "")

fun shelfIdentityKeys(id: ShelfIdentity): Set<String> {
    val keys = mutableSetOf<String>()
    if (id.sourceId.isNotBlank() && id.vodId.isNotBlank()) keys += "id:${id.sourceId}|${id.vodId}"
    val name = normIdentity(id.name)
    val author = normIdentity(id.author)
    if (name.isNotBlank() && author.isNotBlank()) keys += "na:$name|$author"
    if (name.isNotBlank() && id.sourceId.isNotBlank()) keys += "ns:$name|${id.sourceId}"
    return keys
}

fun isOnShelf(candidate: ShelfIdentity, shelf: Collection<ShelfIdentity>): Boolean {
    if (shelf.isEmpty()) return false
    val mine = shelfIdentityKeys(candidate)
    if (mine.isEmpty()) return false
    val myAuthor = normIdentity(candidate.author)
    return shelf.any { other ->
        // 双方作者都明确且不同：同源同名也不能标在架（同名不同书）。
        val otherAuthor = normIdentity(other.author)
        if (myAuthor.isNotEmpty() && otherAuthor.isNotEmpty() && myAuthor != otherAuthor) {
            candidate.sourceId.isNotBlank() && candidate.vodId.isNotBlank() &&
                candidate.sourceId == other.sourceId && candidate.vodId == other.vodId
        } else shelfIdentityKeys(other).intersect(mine).isNotEmpty()
    }
}

/** 校验结果副标题：成功/失败一句话，超长截断，空结果不出副标题。 */
fun validateSubtitle(ok: Boolean, detail: String): String {
    val text = detail.trim().replace(Regex("\\s+"), " ")
    if (text.isEmpty()) return ""
    val prefix = if (ok) "校验通过 · " else "校验未通过 · "
    val body = text.removePrefix("校验通过").removePrefix("校验未通过").trim(' ', '·', '：', ':')
    return (prefix + body).take(80)
}
