package dev.yingzhou.app.reader

/**
 * OPDS 目录分页归约纯逻辑。
 * 思路参考 zakjholt/lecturn（OPDS 目录阅读）与 chmouel/liseur（远程书库），
 * 只借鉴口径，不复制代码。不发请求、不解析 XML/JSON，只归约分页状态。
 */
object OpdsPageReducer {

    data class Entry(
        val id: String?,
        val resourceUrl: String?,
        val title: String,
    )

    enum class PageError {
        NONE,
        PARSE_FAILED,
        AUTH_FAILED,
        NETWORK_FAILED,
    }

    data class State(
        val entries: List<Entry> = emptyList(),
        val nextUrl: String? = null,
        val visitedUrls: Set<String> = emptySet(),
        val error: PageError = PageError.NONE,
        val exhausted: Boolean = false,
    ) {
        /** 还能不能继续翻下一页：有下一页链接、未访问过、无错误、未到底。 */
        val canLoadMore: Boolean
            get() = !exhausted && error == PageError.NONE &&
                !nextUrl.isNullOrBlank() && nextUrl !in visitedUrls
    }

    private fun identityOf(entry: Entry): String? {
        val id = entry.id?.trim().orEmpty()
        if (id.isNotEmpty()) return "id:$id"
        val url = entry.resourceUrl?.trim().orEmpty()
        if (url.isNotEmpty()) return "url:" + url.trimEnd('/')
        return null
    }

    /**
     * 合并一页结果。规则：条目按稳定标识去重（无标识用规范化资源 URL，
     * 两者皆无的条目丢弃不臆造身份）；下一页链接指向已访问地址视为循环、
     * 终止翻页；解析/鉴权/网络失败保留已有条目并分开标记，
     * 鉴权失败不误判为目录已读完；无下一页链接即到底。
     */
    fun reduce(
        state: State,
        pageUrl: String,
        pageEntries: List<Entry>,
        nextUrl: String?,
        error: PageError = PageError.NONE,
    ): State {
        val visited = state.visitedUrls + pageUrl.trim()
        if (error != PageError.NONE) {
            return state.copy(visitedUrls = visited, error = error)
        }
        val seen = state.entries.mapNotNull { identityOf(it) }.toMutableSet()
        val merged = state.entries.toMutableList()
        for (entry in pageEntries) {
            val key = identityOf(entry) ?: continue
            if (seen.add(key)) merged.add(entry)
        }
        val next = nextUrl?.trim()?.takeIf { it.isNotEmpty() }
        val looped = next != null && next in visited
        return State(
            entries = merged,
            nextUrl = if (looped) null else next,
            visitedUrls = visited,
            error = PageError.NONE,
            exhausted = next == null || looped,
        )
    }
}
