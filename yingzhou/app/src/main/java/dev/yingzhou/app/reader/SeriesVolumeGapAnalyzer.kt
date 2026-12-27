package dev.yingzhou.app.reader

/**
 * 系列卷册完整性分析纯逻辑。
 * 思路参考 moritzfrey95-beep/audiobook-wizarrd（GPL-3.0，有声书系列缺卷追踪），
 * 只借鉴口径，不复制代码。只产出本地分析，不自动寻找或下载内容。
 */
object SeriesVolumeGapAnalyzer {

    enum class Kind { MAIN, SPECIAL, COLLECTION, UNKNOWN }

    data class Volume(
        val number: Int?,
        val kind: Kind = Kind.MAIN,
        val editionKey: String = "",
    )

    data class Result(
        val confirmedMissing: List<Int>,
        val possibleMissing: List<Int>,
        val presentMain: List<Int>,
        val unknownCount: Int,
    )

    /**
     * 规则：卷序只认显式编号，编号缺失/非正记为未知不猜序；
     * 特典与合集不污染主系列；同卷多版本只算一卷；
     * 有明确预期卷集时才报确定缺卷；无预期时仅在已收主卷
     * 内部出现空洞才报可能缺卷，首尾之外不推断。
     */
    fun analyze(volumes: List<Volume>, expected: Set<Int>? = null): Result {
        val present = volumes
            .filter { it.kind == Kind.MAIN && it.number != null && it.number > 0 }
            .mapNotNull { it.number }
            .toSortedSet()
        val unknown = volumes.count {
            it.kind == Kind.UNKNOWN || (it.kind == Kind.MAIN &&
                (it.number == null || it.number <= 0))
        }
        val validExpected = expected?.filter { it > 0 }?.toSortedSet()
        val confirmed = if (validExpected.isNullOrEmpty()) {
            emptyList()
        } else {
            validExpected.filter { it !in present }
        }
        val possible = if (!validExpected.isNullOrEmpty() || present.size < 2) {
            emptyList()
        } else {
            (present.first()..present.last()).filter { it !in present }
        }
        return Result(
            confirmedMissing = confirmed,
            possibleMissing = possible,
            presentMain = present.toList(),
            unknownCount = unknown,
        )
    }
}
