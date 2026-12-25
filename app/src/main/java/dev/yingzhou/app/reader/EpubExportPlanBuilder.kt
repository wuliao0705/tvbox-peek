package dev.yingzhou.app.reader

/**
 * EPUB 导出计划纯逻辑。
 * 思路参考 dmzz-yyhyy/LightNovelReader（Apache-2.0，轻小说 EPUB 导出），只借鉴口径，不复制代码。
 * 只对已解析书籍结构做可导出性判定与章节计划，不写 ZIP、不联网、不处理 DRM。
 */
object EpubExportPlanBuilder {

    enum class Rights { USER_OWNED, PUBLIC_DOMAIN, LICENSED, UNKNOWN, DRM_PROTECTED }

    data class Chapter(val id: String, val order: Int, val title: String,
                       val resourceIds: List<String> = emptyList(),
                       val hasUnrepresentableContent: Boolean = false)

    data class Book(val title: String, val rights: Rights,
                    val chapters: List<Chapter>,
                    val localResourceIds: Set<String> = emptySet(),
                    val coverResourceId: String? = null)

    data class Plan(val allowed: Boolean, val spineChapterIds: List<String>,
                    val includedResourceIds: List<String>,
                    val blockers: List<String>, val warnings: List<String>)

    /**
     * 规则：权利不明或 DRM 直接阻断；章节 ID 重复/空白、顺序重复或负数阻断；
     * 只纳入本地已存在资源，外链/缺失资源不静默丢弃而记警告且不纳入；
     * 不可表达内容记警告（上层决定是否显式部分导出）；可选封面缺失只警告。
     */
    fun build(book: Book): Plan {
        val blockers = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        if (book.rights == Rights.UNKNOWN) blockers += "rights_unknown"
        if (book.rights == Rights.DRM_PROTECTED) blockers += "drm_protected"
        if (book.title.isBlank()) blockers += "title_blank"
        if (book.chapters.isEmpty()) blockers += "no_chapters"
        val ids = book.chapters.map { it.id }
        if (ids.any { it.isBlank() }) blockers += "chapter_id_blank"
        if (ids.size != ids.toSet().size) blockers += "chapter_id_duplicate"
        val orders = book.chapters.map { it.order }
        if (orders.any { it < 0 }) blockers += "chapter_order_negative"
        if (orders.size != orders.toSet().size) blockers += "chapter_order_duplicate"
        if (blockers.isNotEmpty()) {
            return Plan(false, emptyList(), emptyList(), blockers, warnings)
        }
        val sorted = book.chapters.sortedBy { it.order }
        val included = linkedSetOf<String>()
        for (ch in sorted) {
            if (ch.hasUnrepresentableContent) warnings += "unrepresentable:" + ch.id
            for (rid in ch.resourceIds) {
                if (rid in book.localResourceIds) included += rid
                else warnings += "resource_not_local:" + rid
            }
        }
        val cover = book.coverResourceId
        if (cover == null) warnings += "cover_missing"
        else if (cover in book.localResourceIds) included += cover
        else warnings += "cover_not_local:" + cover
        return Plan(true, sorted.map { it.id }, included.toList(), emptyList(), warnings)
    }
}
