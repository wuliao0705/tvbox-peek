package dev.yingzhou.app.ui.settings

/**
 * 接口列表纯逻辑（大升级骨架）：当前接口升横幅、异常置顶、其余紧凑行。
 * 排序稳定：异常组内与正常组内都保持传入的最近使用序，不二次打乱。
 */
internal fun <T> orderInterfaces(
    configs: List<T>,
    isError: (T) -> Boolean,
    isCurrent: (T) -> Boolean,
): List<T> = configs.sortedBy { config ->
    when {
        isError(config) -> 0
        isCurrent(config) -> 1
        else -> 2
    }
}

/** 横幅「切换」键：按列表序切到下一个接口，末尾回绕；不足 2 个返回 null（键隐藏）。 */
internal fun nextInterfaceId(ids: List<String>, currentId: String?): String? {
    if (ids.size < 2) return null
    val index = ids.indexOf(currentId)
    return ids[(index + 1).mod(ids.size)]
}
