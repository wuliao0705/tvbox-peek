package dev.yingzhou.app.reader.legado

// 作者：无聊
// 聚合书源口径（288 源实证：名称含聚合/合一 13 源，JS 动态 book.type 约 20 源）：
// 同一书源内小说/漫画/视频/音频并存，类型按条目与章节形态动态判定，
// 绝不以 bookSourceType 整源定死一类；混合列表按类型分组展示，
// 每组各自走对应阅读/播放逻辑。判定顺序与 MediaDispatchRules 一致：
// 实际形态（信封/扩展名）> 条目声明/kind 文案 > 书源类型标签兜底。

object AggregateSourceRules {

    /** 源级聚合信号：仅用于诊断标注与列表分组开关，不决定任何条目类型。 */
    fun looksAggregate(name: String, definitionText: String): Boolean {
        if (Regex("聚合|合一|全栖").containsMatchIn(name)) return true
        val dynamicType = Regex("""book\.type\s*=|setType\(|typeMap|isSpecialMedia|isDrama""")
            .containsMatchIn(definitionText)
        val mentions = listOf("漫画", "短剧", "听书", "有声").count { it in definitionText }
        return dynamicType && mentions >= 2
    }

    /**
     * 条目级动态判定（互审修正序）：条目显式类型（book.type/declared）最可信，
     * 其次 bookUrl 强形态（信封/媒体扩展名），再 kind/分类文案，最后源标签兜底。
     * 聚合源里同一列表可同时出现四类条目；判不出保留 UNKNOWN 不硬猜。
     */
    fun itemKind(
        bookUrl: String,
        kindText: String = "",
        declaredType: String = "",
        sourceType: String = "",
    ): MediaKind {
        MediaDispatchRules.declaredKind(declaredType)?.let { return it }
        val byUrl = MediaDispatchRules.classifyChapter(bookUrl)
        if (byUrl != MediaKind.UNKNOWN && byUrl != MediaKind.DOWNLOAD) return byUrl
        // 聚合条目直达下载文件（zip/epub/pdf 等强扩展名）逐条判下载；
        // .txt 可能是小说正文地址，不凭它判下载，继续走文案/源标签。
        if (byUrl == MediaKind.DOWNLOAD &&
            MediaDispatchRules.extension(bookUrl) in
            setOf("zip", "rar", "7z", "epub", "pdf", "mobi", "azw", "azw3", "exe", "apk"))
            return MediaKind.DOWNLOAD
        kindFromText(kindText)?.let { return it }
        return when (sourceType.trim()) {
            "1" -> MediaKind.AUDIO
            "2" -> MediaKind.IMAGES
            "3" -> MediaKind.DOWNLOAD
            "4" -> MediaKind.VIDEO
            "0" -> MediaKind.TEXT
            else -> MediaKind.UNKNOWN
        }
    }

    /** kind/分类文案里的媒体词；只认明确词，不凭书名猜。题材词不判型（互审）。 */
    fun kindFromText(text: String): MediaKind? {
        val t = text.trim()
        if (t.isEmpty()) return null
        if (listOf("原著", "同人", "题材").any { it in t }) return null
        return when {
            listOf("漫画", "漫剧", "图集", "画册").any { it in t } -> MediaKind.IMAGES
            listOf("短剧", "视频", "影视", "电影", "电视剧", "动漫").any { it in t } -> MediaKind.VIDEO
            listOf("听书", "有声", "音频", "广播剧", "音乐").any { it in t } -> MediaKind.AUDIO
            listOf("小说", "文字", "书籍").any { it in t } -> MediaKind.TEXT
            else -> null
        }
    }

    data class Group<T>(val kind: MediaKind, val label: String, val items: List<T>)

    /**
     * 混合列表分组：只在当前页数据内分组（不跨页重排、不丢原始序号与分页游标），
     * 保持组内原序，组序按首次出现；只有一种类型时返回单组
     * （label 为空，UI 不画分组头），多类并存才逐组标注。
     * 章节列表不分组：异构章节按原序逐章分派（chapterTarget）。
     */
    fun <T> groupMixed(items: List<T>, kindOf: (T) -> MediaKind): List<Group<T>> {
        if (items.isEmpty()) return emptyList()
        val buckets = LinkedHashMap<MediaKind, MutableList<T>>()
        for (item in items) buckets.getOrPut(kindOf(item)) { ArrayList() } += item
        if (buckets.size == 1) {
            val (kind, rows) = buckets.entries.single()
            return listOf(Group(kind, "", rows))
        }
        return buckets.map { (kind, rows) -> Group(kind, label(kind), rows) }
    }

    fun label(kind: MediaKind): String = when (kind) {
        MediaKind.TEXT -> "小说"
        MediaKind.IMAGES -> "漫画"
        MediaKind.AUDIO -> "音频"
        MediaKind.VIDEO -> "视频"
        MediaKind.DOWNLOAD -> "下载"
        MediaKind.UNKNOWN -> "其他"
    }

    /** 章节级判定直接复用分发规则：聚合源每章独立判，不继承条目/源标签。 */
    fun chapterKind(url: String, declared: String = "", format: String = ""): MediaKind =
        MediaDispatchRules.classifyChapter(url, declared, format)

    fun chapterTarget(url: String, declared: String = "", format: String = ""): MediaTarget =
        MediaDispatchRules.target(chapterKind(url, declared, format))
}
