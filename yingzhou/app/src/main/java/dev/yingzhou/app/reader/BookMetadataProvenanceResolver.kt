package dev.yingzhou.app.reader

/**
 * 书籍元数据来源裁决纯逻辑。
 * 思路参考 Aryan-Raj3112/episteme（AGPL-3.0，多平台电子书阅读器），只借鉴概念，不复制代码。
 * 按字段在用户固定/嵌入元数据/文件名推断等来源间裁决，不读文件、不联网。
 */
object BookMetadataProvenanceResolver {
    enum class Source(val priority: Int) {
        USER_PINNED(0), EMBEDDED(1), CATALOG(2), FILENAME(3), UNKNOWN(99)
    }
    data class Candidate(val field: String, val value: String, val source: Source)
    data class Resolution(val field: String, val value: String?, val source: Source?,
                          val needsConfirmation: Boolean, val candidates: List<Candidate>,
                          val diagnostics: List<String>)

    private fun norm(v: String) = v.trim().replace(Regex("\\s+"), " ").lowercase()

    /**
     * 规则：用户固定值优先；同优先级出现不同归一化值时待确认、不任意覆盖；
     * 空值/未知来源不覆盖有效值并记诊断；展示保留原文，归一化只用于比较。
     */
    fun resolve(field: String, candidates: List<Candidate>): Resolution {
        val diagnostics = mutableListOf<String>()
        val usable = candidates.filter { c ->
            when {
                c.field != field -> { diagnostics += "field_mismatch:${c.field}"; false }
                c.value.isBlank() -> { diagnostics += "blank_value:${c.source}"; false }
                c.source == Source.UNKNOWN -> { diagnostics += "unknown_source"; false }
                else -> true
            }
        }
        if (usable.isEmpty())
            return Resolution(field, null, null, false, candidates, diagnostics + "no_usable_candidate")
        val bestPriority = usable.minOf { it.source.priority }
        val best = usable.filter { it.source.priority == bestPriority }
        val distinct = best.distinctBy { norm(it.value) }
        return if (distinct.size > 1) {
            Resolution(field, null, null, true, candidates,
                diagnostics + "same_priority_conflict:${best.first().source}")
        } else {
            Resolution(field, best.first().value, best.first().source, false, candidates, diagnostics)
        }
    }

    fun resolveAll(candidates: List<Candidate>): Map<String, Resolution> =
        candidates.map { it.field }.distinct().associateWith { resolve(it, candidates) }
}
