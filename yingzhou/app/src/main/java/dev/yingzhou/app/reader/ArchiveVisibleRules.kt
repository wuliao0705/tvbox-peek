package dev.yingzhou.app.reader

/**
 * Archive 式阅读可见层纯规则：书源状态点文案、榜单序号、继续阅读候选。
 * 只做判定与文案，Compose 层按结果渲染；JVM 单测直接覆盖。
 */

/** 书源管理行状态（状态点 + 文案成对出现，不再只有一颗无字小点）。 */
enum class SourceStatus(val label: String) {
    ENABLED_EXPLORE_ON("已启用 · 发现开"),
    ENABLED_EXPLORE_OFF("已启用 · 发现关"),
    ENABLED_NO_EXPLORE("已启用 · 无发现"),
    DISABLED("已停用"),
}

fun sourceStatus(
    sourceEnabled: Boolean, exploreDeclared: Boolean, exploreEnabled: Boolean,
): SourceStatus = when {
    !sourceEnabled -> SourceStatus.DISABLED
    !exploreDeclared -> SourceStatus.ENABLED_NO_EXPLORE
    exploreEnabled -> SourceStatus.ENABLED_EXPLORE_ON
    else -> SourceStatus.ENABLED_EXPLORE_OFF
}

/** 状态点是否亮（绿/主色）：启用且发现可用才亮，停用/发现关为警示色，无发现为灰。 */
enum class SourceDotTone { ON, WARN, MUTED }

fun sourceDotTone(status: SourceStatus): SourceDotTone = when (status) {
    SourceStatus.ENABLED_EXPLORE_ON -> SourceDotTone.ON
    SourceStatus.ENABLED_EXPLORE_OFF, SourceStatus.DISABLED -> SourceDotTone.WARN
    SourceStatus.ENABLED_NO_EXPLORE -> SourceDotTone.MUTED
}

/** 榜单大卡序号徽章：列表真实顺序（1 起），超过 99 显示 99+，不编造名次。 */
fun rankBadgeLabel(index: Int): String = when {
    index < 0 -> ""
    index + 1 > 99 -> "99+"
    else -> (index + 1).toString()
}

/**
 * 书架「继续阅读」候选：有阅读记录（lastReadAt>0）里最近读的一本；
 * 全没读过返回 null（不拿刚加入的书冒充继续阅读）。
 */
fun <T> continueReadingCandidate(items: List<T>, lastReadAt: (T) -> Long): T? =
    items.filter { lastReadAt(it) > 0 }.maxByOrNull { lastReadAt(it) }

/** 发现大卡封面尺寸（Archive 榜单大卡 96×128）；大字号时略放大保信息层级。 */
fun discoveryCoverSizeDp(fontScale: Float): Pair<Int, Int> =
    if (fontScale >= 1.4f) 84 to 112 else 96 to 128
