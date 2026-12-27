package dev.yingzhou.app.ui.drama

import dev.yingzhou.app.data.PlayGroup
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.data.VodFilter
import java.io.File
import java.security.MessageDigest

/** Recognition is independent of a renamed file, site alias, or current homepage. */
internal object DramaRules {
    const val RED = "hongguo"
    const val YELLOW = "huangguo"
    /** 通用 py 短剧源：无标记，凭 homeContent + (detailContent|playerContent) 准入。 */
    const val GENERIC = "generic"
    private const val redHash = "a8189a261b40c429043162650119b133e4f6b3128a869d742f001a27c0f764a2"
    // 无内置短剧源：标记只认用户一键导入的自备 py（红果/黄果），其余走通用准入。
    private val adapters = listOf(
        RED to Regex("红果短剧|hongguo|\\bHG\\b|红果", RegexOption.IGNORE_CASE),
        YELLOW to Regex("黄果短剧|huangguo", RegexOption.IGNORE_CASE))
    fun adapter(header: String, digest: String): String? = if (digest == redHash) RED
        else adapters.firstOrNull { it.second.containsMatchIn(header.take(65536)) }?.first
    private val homeDef = Regex("""(?m)^[ \t]*(?:async[ \t]+)?def[ \t]+homeContent[ \t]*\(""")
    private val detailDef = Regex("""(?m)^[ \t]*(?:async[ \t]+)?def[ \t]+detailContent[ \t]*\(""")
    private val playerDef = Regex("""(?m)^[ \t]*(?:async[ \t]+)?def[ \t]+playerContent[ \t]*\(""")
    /** 通用准入只看方法定义（注释/字符串里提一句不算），全文搜索窗。 */
    fun isGenericScript(text: String): Boolean =
        homeDef.containsMatchIn(text) && (detailDef.containsMatchIn(text) || playerDef.containsMatchIn(text))
    /** UTF-8 严格解码失败回退 GB18030（老源常见编码），再失败用替换字符兜底。 */
    fun decodeScript(bytes: ByteArray): String {
        runCatching {
            return Charsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        }
        runCatching { return String(bytes, java.nio.charset.Charset.forName("GB18030")) }
        return String(bytes, Charsets.UTF_8)
    }
    fun inspect(file: File): Pair<String, String>? = runCatching {
        if (!file.isFile || file.length() !in 1L..2097152L) return null
        val bytes = file.readBytes()
        val text = decodeScript(bytes)
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        // D-S14：解密/破解特征脚本不准入，短剧只合法公开源。
        if (DramaDetailRules.isDecryptScript(text.take(65536))) return null
        // 标记源优先：先认红果/黄果标记，认不出再走通用准入。
        val kind = adapter(text, digest) ?: if (isGenericScript(text)) GENERIC else return null
        kind to digest
    }.getOrNull()
    /** 排序/自动选择优先级：标记源 > 通用源。 */
    fun priority(adapter: String): Int = when (adapter) {
        RED, YELLOW -> 0; GENERIC -> 1; else -> 2
    }
    fun isMarked(adapter: String) = adapter != GENERIC
    fun isBundledRevision(hash: String) = hash == redHash
    /** 旧版内置落盘记录的 sourceKey，升级后清除、不再复活。 */
    fun isLegacyBundledKey(sourceKey: String) =
        sourceKey.startsWith("builtin_") || sourceKey.startsWith("huangguo_")
    /** Ranking categories keep source order; the badge is only a presentation of that order. */
    fun isRankingClass(name: String): Boolean =
        listOf("榜", "排行", "热播", "热门", "热搜", "必看", "收藏榜", "预约榜").any { name.contains(it) }
    fun cards(items: List<Vod>) = items.filter { it.vodId.isNotBlank() && it.vodName.isNotBlank() }.distinctBy { it.vodId }
    fun initial(groups: List<PlayGroup>, savedLine: Int, savedIndex: Int, savedToken: String): Pair<Int, Int>? {
        // 图集线路不进播放器：初始选集与历史恢复都跳过（08）。
        if (savedToken.isNotBlank() && groups.getOrNull(savedLine)?.let { !DramaGalleryRules.isGalleryGroup(it) } == true &&
            groups[savedLine].episodes.getOrNull(savedIndex)?.url == savedToken)
            return savedLine to savedIndex
        groups.forEachIndexed { line, group ->
            if (DramaGalleryRules.isGalleryGroup(group)) return@forEachIndexed
            val index = group.episodes.indexOfFirst { it.url.isNotBlank() }
            if (index >= 0) return line to index
        }
        return null
    }
    /** 路线（vod_play_from 多组，如自动优选/高清1080/省流480）尝试顺序：选中路线优先，其余按源顺序兜底。 */
    fun routeOrder(groups: List<PlayGroup>, preferred: Int): List<Int> =
        groups.indices.filter { !DramaGalleryRules.isGalleryGroup(groups[it]) &&
            groups[it].episodes.any { ep -> ep.url.isNotBlank() } }
            .sortedBy { if (it == preferred) 0 else 1 }
    /** 按路线名找回上次选择（组序变化也不串），找不到返回 -1。 */
    fun routeIndexByName(groups: List<PlayGroup>, name: String): Int =
        if (name.isBlank()) -1 else groups.indexOfFirst { it.name == name }
    fun position(exact: Boolean, position: Long, duration: Long) =
        if (exact && position > 0L && (duration <= 0L || position < duration - 1500L)) position else 0L
    private val seasonPattern = Regex("""第\s*([0-9]+|[一二三四五六七八九十]+)\s*[季部]""")
    private val seasonEnPattern = Regex("""(?i)\bseason\s*([0-9]+)\b|\bS([0-9]{1,2})\b""")
    private fun chineseNumber(text: String): Int? {
        val digits = mapOf('一' to 1,'二' to 2,'三' to 3,'四' to 4,'五' to 5,'六' to 6,'七' to 7,'八' to 8,'九' to 9)
        return when {
            text == "十" -> 10
            text.startsWith("十") -> 10 + (digits[text.getOrNull(1)] ?: 0)
            text.endsWith("十") -> (digits[text.first()] ?: return null) * 10
            text.contains("十") -> (digits[text.first()] ?: return null) * 10 + (digits[text.last()] ?: 0)
            else -> digits[text.singleOrNull()] 
        }
    }
    fun seasonNumber(name: String): Int? {
        seasonPattern.find(name)?.groupValues?.get(1)?.let { return it.toIntOrNull() ?: chineseNumber(it) }
        val en = seasonEnPattern.find(name) ?: return null
        return (en.groupValues[1].ifBlank { en.groupValues[2] }).toIntOrNull()
    }
    /** Title without its season marker, used to find sibling seasons in the same source. */
    fun baseTitle(name: String): String = name
        .replace(seasonPattern, " ").replace(seasonEnPattern, " ")
        .replace(Regex("""[\s·・:：\-—_()（）\[\]【】]+$"""), "")
        .replace(Regex("""\s+"""), " ").trim()
    private fun titleKey(name: String) = baseTitle(name).lowercase().filter { it.isLetterOrDigit() }
    fun seasonLabel(vod: Vod): String = seasonNumber(vod.vodName)?.let { "第${it}季" } ?: vod.vodName
    /** Other seasons of the same show from search candidates, in season order. */
    fun relatedSeasons(current: Vod, candidates: List<Vod>): List<Vod> {
        val key = titleKey(current.vodName)
        if (key.length < 2) return emptyList()
        return cards(candidates)
            .filter { !it.isFolder && it.vodId != current.vodId && titleKey(it.vodName) == key }
            .sortedWith(compareBy({ seasonNumber(it.vodName) ?: Int.MAX_VALUE }, { it.vodName }))
            .take(12)
    }
    fun page(previous: List<Vod>, incoming: List<Vod>, more: Boolean, page: Int, requested: Int): Pair<List<Vod>, Boolean> {
        val result = cards(previous + incoming)
        return result to (more && result.size > previous.size && page >= requested && page < Int.MAX_VALUE)
    }
    /** 分类结果没带筛选维度（null）时回填 home.filters；结果显式空列表表示源已清空，不回填。 */
    fun filtersFor(result: List<VodFilter>?, base: List<VodFilter>, home: List<VodFilter>): List<VodFilter> =
        result ?: base.ifEmpty { home }
    /** 源声明的默认筛选（filter init），只取与选项值对得上的。 */
    fun initialPicks(filters: List<VodFilter>): Map<String, String> = filters.mapNotNull { filter ->
        filter.init.takeIf { init -> init.isNotEmpty() && filter.values.any { it.value == init } }
            ?.let { filter.key to it }
    }.toMap()
    /**
     * 分类海报布局：land 横版宽格，rect 按源 ratio（无则默认竖版 .71），
     * 返回 (宽高比, 网格最小格宽 dp)。保持分类样式，不跨分类串用。
     */
    fun posterLayout(styleType: String, ratio: Float): Pair<Float, Int> = when (styleType.lowercase()) {
        "land" -> (if (ratio in 1.1f..2.6f) ratio else 16f / 9f) to 160
        "rect" -> if (ratio in 0.45f..2.6f) ratio to (if (ratio > 1f) 150 else 100) else 0.71f to 100
        else -> 0.71f to 100
    }
}
