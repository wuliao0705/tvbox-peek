package dev.yingzhou.app.reader

/**
 * 多源搜索续页纯规则：每个源独立记「已成功页 / 重复页连击 / 是否搜完」，
 * 继续搜时只对没搜完的源请求其下一页。失败不推进页码，下次继续重试
 * 同一页；空页或源声明无下一页即搜完；整页都是已见书（重复页）连击
 * 两次也搜完，防止源站无限重复同一页。与单源发现分页同一口径
 * （ReadingHubViewModel.MAX_STALL_PAGES=2）。
 */
internal object SearchContinueRules {
    const val MAX_STALL_PAGES = 2

    data class SourceCursor(
        val lastPage: Int = 0,
        val stallPages: Int = 0,
        val exhausted: Boolean = false,
    ) {
        /** 下一次应请求的页码；已搜完返回 null。 */
        fun nextPage(): Int? = if (exhausted || lastPage == Int.MAX_VALUE) null else lastPage + 1
    }

    /** 一页成功返回后推进游标。[growth] 为该源本页新增（未见过）的书数。 */
    fun afterPage(cursor: SourceCursor, requestedPage: Int, listEmpty: Boolean,
        sourceHasNext: Boolean, growth: Int): SourceCursor {
        // 只接受游标当前指向的那一页：重复回调/旧页/跳页/已搜完后的回调一律不推进。
        if (cursor.exhausted || requestedPage != cursor.nextPage()) return cursor
        val stall = if (growth > 0) 0 else cursor.stallPages + 1
        return SourceCursor(
            lastPage = maxOf(cursor.lastPage, requestedPage),
            stallPages = stall,
            exhausted = listEmpty || !sourceHasNext || stall >= MAX_STALL_PAGES,
        )
    }

    /** 还有源可继续搜吗。 */
    fun canContinue(cursors: Collection<SourceCursor>): Boolean =
        cursors.any { !it.exhausted }

    fun remaining(cursors: Collection<SourceCursor>): Int =
        cursors.count { !it.exhausted }
}
