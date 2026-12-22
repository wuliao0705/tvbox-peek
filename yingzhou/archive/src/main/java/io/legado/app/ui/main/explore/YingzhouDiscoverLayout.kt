package io.legado.app.ui.main.explore

/**
 * 映舟发现货架骨架（2026-12-23）：首屏 = 今日货架大卡（第一本真实结果）
 * + 「为你发现」分节头 + 其余结果；大卡从下方去重。
 * 结果太少（<4）不做大卡，避免货架被抽空。纯逻辑可单测。
 */
object YingzhouDiscoverLayout {

    const val MIN_BOOKS_FOR_HERO = 4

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
