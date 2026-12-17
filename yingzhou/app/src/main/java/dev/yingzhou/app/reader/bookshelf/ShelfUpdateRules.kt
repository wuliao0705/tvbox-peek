package dev.yingzhou.app.reader.bookshelf

import dev.yingzhou.app.data.PlayUrlParser
import dev.yingzhou.app.data.Vod

/**
 * 书架更新检测纯规则：拿详情新数据与在架记录比，判「有更新」。
 * 口径保守，宁可漏报不误报：
 * - 首次检测（无已知章数且无已知最新章节）只建基线，不报更新；
 * - 章数变多（任一线路的最大集数）报更新；章数变少（源站截断/换线路）
 *   不报、已知章数不回退；
 * - 章数拿不到时退到最新章节名变化（两边都非空且不同）；
 * - 详情为空/无目录无最新章节时不判、不动基线。
 */
internal object ShelfUpdateRules {

    data class Verdict(
        val hasUpdate: Boolean,
        /** 检测后应保存的已知章数（不回退）。 */
        val knownChapters: Int,
        /** 检测后应保存的最新章节名（新值为空保留旧值）。 */
        val latest: String,
    )

    /** 目录章数：各线路集数的最大值；无目录返回 0。 */
    fun chapterCount(vod: Vod): Int =
        PlayUrlParser.parse(vod.vodPlayFrom, vod.vodPlayUrl)
            .maxOfOrNull { it.episodes.size } ?: 0

    fun judge(knownChapters: Int, knownLatest: String, fresh: Vod): Verdict {
        val freshCount = chapterCount(fresh)
        val freshLatest = fresh.latest.trim()
        val oldLatest = knownLatest.trim()
        val hasBaseline = knownChapters > 0 || oldLatest.isNotEmpty()
        val byCount = knownChapters > 0 && freshCount > knownChapters
        val byLatest = freshCount == 0 && oldLatest.isNotEmpty() &&
            freshLatest.isNotEmpty() && freshLatest != oldLatest
        return Verdict(
            hasUpdate = hasBaseline && (byCount || byLatest),
            knownChapters = maxOf(knownChapters, freshCount),
            latest = freshLatest.ifEmpty { oldLatest },
        )
    }
}
