package dev.yingzhou.app.data

/**
 * 恢复差异预览 + 迁移包清单（自主想法 08+09 可做部分，纯逻辑可单测）。
 *
 * 自动备份本体已由 data/AutoBackup 落地（私有目录/24h/保留3份）；
 * 本文件补恢复确认框缺的一块：以当前本机数据为基准，算这份备份
 * 将新增/重叠各几条，用户确认前看清影响，不再只报备份内总数。
 * 清单明示含什么/排除什么：主题包、插件与自定义源文件本体、凭据
 * 类一律不进包，不冒充「全量」。
 */
object BackupDiff {

    data class Diff(
        val historyNew: Int, val historyOverlap: Int,
        val favoritesNew: Int, val favoritesOverlap: Int,
        val followsNew: Int, val followsOverlap: Int,
        val interfacesNew: Int, val interfacesOverlap: Int,
        val hasSettings: Boolean,
    ) {
        fun describe(): String = buildString {
            append("历史新增 $historyNew · 已有 $historyOverlap")
            append("；收藏新增 $favoritesNew · 已有 $favoritesOverlap")
            append("；追剧新增 $followsNew · 已有 $followsOverlap")
            append("；接口新增 $interfacesNew · 已有 $interfacesOverlap")
            if (hasSettings) append("；含一份设置（将覆盖当前外观/播放开关）")
            append("。已有记录按合并规则取较新进度，不会清空现有数据")
        }
    }

    fun diff(
        bundle: DataBackup.Bundle,
        currentHistory: List<LibraryStore.HistoryEntry>,
        currentFavorites: List<LibraryStore.FavoriteEntry>,
        currentFollowKeys: Set<String>,
        currentInterfaceUrls: Set<String>,
    ): Diff {
        val historyKeys = currentHistory.map { it.sourceId to it.vodId }.toSet()
        val favoriteKeys = currentFavorites.map { it.sourceId to it.vodId }.toSet()
        val interfaceUrls = currentInterfaceUrls.map { it.trim() }.toSet()
        return Diff(
            historyNew = bundle.history.count { (it.sourceId to it.vodId) !in historyKeys },
            historyOverlap = bundle.history.count { (it.sourceId to it.vodId) in historyKeys },
            favoritesNew = bundle.favorites.count { (it.sourceId to it.vodId) !in favoriteKeys },
            favoritesOverlap = bundle.favorites.count { (it.sourceId to it.vodId) in favoriteKeys },
            followsNew = bundle.follows.count { it.key !in currentFollowKeys },
            followsOverlap = bundle.follows.count { it.key in currentFollowKeys },
            interfacesNew = bundle.interfaces.count { it.url.trim() !in interfaceUrls },
            interfacesOverlap = bundle.interfaces.count { it.url.trim() in interfaceUrls },
            hasSettings = bundle.settings != null,
        )
    }

    fun manifest(): String =
        "包含：观看历史、收藏、追剧、接口名称与链接、外观/播放/搜索词白名单设置。" +
            "明确排除：登录凭据、Cookie、网盘/书源/TG 账号、本地 py/js 文件、" +
            "主题包与插件文件本体、壁纸。接口链接本身可能带 token，备份请勿公开分享。" +
            "自动备份只存本机私有目录，卸载即删；换机请用导出文件。"
}
