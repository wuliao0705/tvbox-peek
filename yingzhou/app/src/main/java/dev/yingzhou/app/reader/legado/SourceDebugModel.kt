package dev.yingzhou.app.reader.legado

import kotlin.coroutines.cancellation.CancellationException

/**
 * Pure model for the book-source debug chain and the manager's sort/batch
 * rules. The chain walks 校验 → 搜索 → 详情 → 目录 → 正文 exactly like a
 * reader would, recording one timed step per stage; the first empty or
 * failed stage stops the walk and later stages are reported as skipped
 * instead of failing noisily. Stage work is injected so the sequencing is
 * unit-testable without network or the rule runtime.
 */
internal enum class DebugStage(val label: String) {
    VALIDATE("校验"), SEARCH("搜索"), DETAIL("详情"), TOC("目录"), CONTENT("正文")
}

internal enum class DebugStatus(val label: String) {
    OK("通过"), EMPTY("无结果"), FAILED("失败"), SKIPPED("跳过")
}

internal data class DebugStep(
    val stage: DebugStage,
    val status: DebugStatus,
    val elapsedMs: Long,
    val summary: String,
    val lines: List<String> = emptyList(),
)

/**
 * One stage's result. [next] is the opaque handle the following stage
 * consumes (first book id, chapter list payload, first chapter token);
 * null or [empty] ends the chain after this step.
 */
internal data class DebugOutcome(
    val summary: String,
    val lines: List<String> = emptyList(),
    val next: String? = null,
    val empty: Boolean = false,
)

internal suspend fun runDebugChain(
    clock: () -> Long,
    validate: suspend () -> DebugOutcome,
    search: suspend () -> DebugOutcome,
    detail: suspend (String) -> DebugOutcome,
    toc: (String) -> DebugOutcome,
    content: suspend (String) -> DebugOutcome,
    onStep: (DebugStep) -> Unit = {},
): List<DebugStep> {
    val steps = mutableListOf<DebugStep>()
    fun record(step: DebugStep) { steps += step; onStep(step) }
    fun skipFrom(stage: DebugStage, reason: String) {
        for (rest in DebugStage.entries.drop(stage.ordinal))
            record(DebugStep(rest, DebugStatus.SKIPPED, 0, reason))
    }
    suspend fun stage(stage: DebugStage, block: suspend () -> DebugOutcome): DebugOutcome? {
        val started = clock()
        return try {
            val outcome = block()
            val status = if (outcome.empty || outcome.next == null) DebugStatus.EMPTY else DebugStatus.OK
            record(DebugStep(stage, status, (clock() - started).coerceAtLeast(0),
                outcome.summary, outcome.lines))
            outcome
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            record(DebugStep(stage, DebugStatus.FAILED, (clock() - started).coerceAtLeast(0),
                e.message?.take(300)?.ifBlank { null } ?: "执行失败，请检查规则或登录状态"))
            null
        }
    }

    // 校验 reuses the editor's static validation; a hard error stops the
    // chain before any network call, warnings ride along as detail lines.
    val checked = stage(DebugStage.VALIDATE) { validate() } ?: run {
        skipFrom(DebugStage.SEARCH, "校验未通过，未继续"); return steps
    }
    if (checked.next == null) { skipFrom(DebugStage.SEARCH, "校验未通过，未继续"); return steps }

    val found = stage(DebugStage.SEARCH) { search() } ?: run {
        skipFrom(DebugStage.DETAIL, "搜索失败，未继续"); return steps
    }
    val bookId = found.next ?: run {
        skipFrom(DebugStage.DETAIL, "搜索无结果，未继续"); return steps
    }
    val opened = stage(DebugStage.DETAIL) { detail(bookId) } ?: run {
        skipFrom(DebugStage.TOC, "详情失败，未继续"); return steps
    }
    val tocPayload = opened.next ?: run {
        skipFrom(DebugStage.TOC, "详情无目录数据，未继续"); return steps
    }
    val chapters = stage(DebugStage.TOC) { toc(tocPayload) } ?: run {
        skipFrom(DebugStage.CONTENT, "目录解析失败，未继续"); return steps
    }
    val token = chapters.next ?: run {
        skipFrom(DebugStage.CONTENT, "目录为空，未继续"); return steps
    }
    stage(DebugStage.CONTENT) { content(token) }
    return steps
}

/**
 * Chapter entries from a detail payload's play-url field: `标题$token`
 * entries joined by '#'. Titles are sanitized of '$'/'#' by the runtime,
 * so the first '$' is the separator and the token stays opaque.
 */
internal fun parseChapterEntries(playUrl: String): List<Pair<String, String>> =
    playUrl.split('#').mapNotNull { entry ->
        val cut = entry.indexOf('$')
        if (cut <= 0 || cut == entry.lastIndex) null
        else entry.substring(0, cut).trim() to entry.substring(cut + 1)
    }.filter { it.first.isNotEmpty() && it.second.isNotBlank() }

/** Manager sort modes; MANUAL is the persisted drag order. */
internal enum class SourceSortMode(val label: String) {
    MANUAL("手动顺序"), NAME("名称"), RESPOND_TIME("响应时间"), WEIGHT("权重")
}

/** Direction a mode starts in when first picked: fastest / heaviest first. */
internal fun defaultAscending(mode: SourceSortMode): Boolean = mode != SourceSortMode.WEIGHT

internal data class SourceSortKey(
    val name: String,
    val respondTimeMs: Int?,
    val weight: Int,
    val manualRank: Int,
)

/**
 * Pure ordering for the manager list. Ties always fall back to manual rank
 * then name (stable, direction-independent), and sources without a measured
 * respond time stay last in both directions instead of jumping to the top
 * when reversed.
 */
internal fun <T> sortedByMode(
    rows: List<T>, mode: SourceSortMode, ascending: Boolean, key: (T) -> SourceSortKey,
): List<T> {
    if (mode == SourceSortMode.MANUAL && ascending) return rows
    val dir = if (ascending) 1 else -1
    return rows.sortedWith { a, b ->
        val ka = key(a); val kb = key(b)
        val primary = when (mode) {
            SourceSortMode.MANUAL -> ka.manualRank.compareTo(kb.manualRank) * dir
            SourceSortMode.NAME -> ka.name.compareTo(kb.name, ignoreCase = true) * dir
            SourceSortMode.WEIGHT -> ka.weight.compareTo(kb.weight) * dir
            SourceSortMode.RESPOND_TIME -> when {
                ka.respondTimeMs == null && kb.respondTimeMs == null -> 0
                ka.respondTimeMs == null -> 1
                kb.respondTimeMs == null -> -1
                else -> ka.respondTimeMs.compareTo(kb.respondTimeMs) * dir
            }
        }
        if (primary != 0) primary
        else ka.manualRank.compareTo(kb.manualRank)
            .takeIf { it != 0 } ?: ka.name.compareTo(kb.name, ignoreCase = true)
    }
}

/** Batch pin: selected ids move to the top/bottom edge, relative order kept. */
internal fun pinToEdge(order: List<String>, selected: Set<String>, top: Boolean): List<String> {
    val picked = order.filter { it in selected }
    val rest = order.filter { it !in selected }
    return if (top) picked + rest else rest + picked
}

/** Group names split on the separators sources actually use. */
internal fun parseGroups(raw: String): List<String> =
    raw.split(',', '，', ';', '；').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

/** Add/remove groups on one source's group field, preserving existing order. */
internal fun editGroups(current: String, add: List<String>, remove: List<String>): String {
    val kept = parseGroups(current).filter { it !in remove }
    return (kept + add.filter { it !in kept && it !in remove }).joinToString(",")
}
