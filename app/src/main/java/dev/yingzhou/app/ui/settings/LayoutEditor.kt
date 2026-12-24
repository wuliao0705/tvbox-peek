package dev.yingzhou.app.ui.settings

import dev.yingzhou.app.ui.home.HomeLayoutSpec
import dev.yingzhou.app.ui.home.detailFields
import kotlin.math.round

internal enum class LayoutSection(val label: String, val anchor: String) {
    PLAN("方案", "top"), HERO("轮播", "top"), CARDS("片目", "cards"), SPACE("间距", "cards"),
    TAGS("分类", "tags"), FILTERS("筛选与站源", "filters"), BADGE("角标", "cards"),
    TYPE("通用", "cards"), INK("配色", "cards");

    val keys: List<String> get() = detailFields.values.filter { f -> when {
        f.color -> this == INK
        f.key.startsWith("hero") || f.key == "indicator" -> this == HERO
        f.key.startsWith("tag") -> this == TAGS
        f.key.startsWith("badge") -> this == BADGE
        f.key.startsWith("filter") || f.key.startsWith("source") -> this == FILTERS
        f.key.startsWith("card") || f.key == "coverRatio" -> this == CARDS
        f.key.startsWith("backdrop") -> this == PLAN
        else -> this == SPACE
    } }.map { it.key }
}

internal fun layoutAnchor(key: String) = when {
    key.startsWith("hero") || key == "indicator" -> "top"
    key.startsWith("tag") || key.startsWith("active") -> "tags"
    key.startsWith("filter") -> "filters"
    key.startsWith("source") -> "source"
    else -> "cards"
}

internal fun snapLayoutValue(value: Float, min: Double, max: Double, step: Double): Double {
    require(min.isFinite() && max.isFinite() && step.isFinite() && min <= max && step > 0.0)
    if (!value.isFinite()) return min
    if (value <= min.toFloat()) return min
    if (value >= max.toFloat()) return max
    return (round(round(value.toDouble() / step) * step * 10000) / 10000).coerceIn(min, max)
}

/** An unfinished drag has no persistence side effects. A gesture produces one undo entry. */
internal data class LayoutEditor(
    val original: HomeLayoutSpec,
    val saved: HomeLayoutSpec = original,
    val draft: HomeLayoutSpec? = null,
    val history: List<HomeLayoutSpec> = emptyList(),
    val comparing: Boolean = false,
    val target: String = "top",
) {
    val current get() = draft ?: saved
    val shown get() = if (comparing) original else current
    fun move(next: HomeLayoutSpec, focus: String) = copy(draft = next.normalized(), comparing = false, target = focus)
    fun commit(next: HomeLayoutSpec = current): LayoutEditor {
        val v = next.normalized()
        val prev = if (v == saved) history else (history + saved).takeLast(32)
        return copy(saved = v, draft = null, history = prev, comparing = false)
    }
    fun undo(): LayoutEditor = if (draft != null || history.isEmpty()) copy(draft = null, comparing = false)
        else copy(saved = history.last(), history = history.dropLast(1), comparing = false)
}
