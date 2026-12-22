package dev.yingzhou.app.ui.telegram

/** TG 频道纯逻辑（大升级骨架）：频道墙本地搜索，标题/@用户名包含匹配，不发请求。 */
internal fun <T> filterTgChannels(
    channels: List<T>,
    query: String,
    titleOf: (T) -> String,
    usernameOf: (T) -> String,
): List<T> {
    val q = query.trim().removePrefix("@")
    if (q.isEmpty()) return channels
    return channels.filter {
        titleOf(it).contains(q, ignoreCase = true) ||
            usernameOf(it).contains(q, ignoreCase = true)
    }
}
