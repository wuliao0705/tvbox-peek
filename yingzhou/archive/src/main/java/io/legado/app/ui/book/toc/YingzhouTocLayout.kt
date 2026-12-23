package io.legado.app.ui.book.toc

/**
 * 映舟目录骨架（2026-12-23 阅读大改造路B）：
 * 顶栏一行 = 返回 + 目录/书签分段 + 更多（删与页签重复的标题行）；
 * 第二行 = 搜索 + 真实计数；底栏 = 当前章定位胶囊（真实进度%）+ 回顶/回底。
 * 章节行带真实序号，当前章可一眼定位。纯逻辑可单测，不编造计数。
 */
object YingzhouTocLayout {

    /**
     * 搜索行右侧计数文案；数据未知（<=0 且非搜索）返回 null 不占位。
     * 搜索中显示真实命中数（0 也显示，让用户知道没搜到）。
     */
    fun headerMeta(
        isBookmarks: Boolean,
        chapterCount: Int,
        bookmarkCount: Int,
        searchQuery: String,
        resultCount: Int
    ): String? {
        val searching = searchQuery.isNotBlank()
        return if (isBookmarks) {
            when {
                searching -> "找到 $resultCount 条"
                bookmarkCount > 0 -> "共 $bookmarkCount 条"
                else -> null
            }
        } else {
            when {
                searching -> "找到 $resultCount 章"
                chapterCount > 0 -> "共 $chapterCount 章"
                else -> null
            }
        }
    }

    /** 真实章节进度百分比；总章数未知（<=1）返回 null。 */
    fun progressPercent(durChapterIndex: Int, totalChapterNum: Int): Int? {
        if (totalChapterNum <= 1) return null
        val fraction = (durChapterIndex.toFloat() / (totalChapterNum - 1).toFloat())
            .coerceIn(0f, 1f)
        return (fraction * 100f).toInt()
    }

    /** 章节行序号（1 起）；卷标题不编号。 */
    fun chapterIndexLabel(chapterIndex: Int, isVolume: Boolean): String? =
        if (isVolume || chapterIndex < 0) null else "${chapterIndex + 1}"
}
