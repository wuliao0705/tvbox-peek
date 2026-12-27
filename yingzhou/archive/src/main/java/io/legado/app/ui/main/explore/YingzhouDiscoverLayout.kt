package io.legado.app.ui.main.explore

/**
 * 映舟发现货架骨架（2026-12-23）：首屏 = 今日货架大卡（第一本真实结果）
 * + 「为你发现」分节头 + 其余结果；大卡从下方去重。
 * 结果太少（<4）不做大卡，避免货架被抽空。纯逻辑可单测。
 */
object YingzhouDiscoverLayout {

    const val MIN_BOOKS_FOR_HERO = 4

    /** 阅读发现布局模式（哥哥 2026-12-26）：1=列表，2=两卡一行，3=三卡一行。 */
    const val MODE_LIST = 1
    const val MODE_TWO_CARDS = 2
    const val MODE_THREE_CARDS = 3
    val MODES = listOf(MODE_LIST, MODE_TWO_CARDS, MODE_THREE_CARDS)

    fun normalizeMode(mode: Int): Int = if (mode in MODES) mode else MODE_LIST

    /** 网格列数；列表模式返回 1。 */
    fun columnsForMode(mode: Int): Int = when (normalizeMode(mode)) {
        MODE_TWO_CARDS -> 2
        MODE_THREE_CARDS -> 3
        else -> 1
    }

    /** 两卡宽卡带简介，三卡只书名+作者保清晰不挤。 */
    fun showIntroInGrid(mode: Int): Boolean = normalizeMode(mode) == MODE_TWO_CARDS

    data class Partition<T>(
        val hero: T?,
        val rest: List<T>,
        val total: Int
    )

    fun <T> partition(books: List<T>): Partition<T> {
        if (books.size < MIN_BOOKS_FOR_HERO) {
            return Partition(hero = null, rest = books, total = books.size)
        }
        return Partition(hero = books.first(), rest = books.drop(1), total = books.size)
    }
}
