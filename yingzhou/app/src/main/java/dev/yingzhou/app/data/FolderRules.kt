package dev.yingzhou.app.data

/**
 * TVBox 文件夹型条目（vod_tag=folder）纯规则。
 *
 * 协议口径：源在分类（class）或条目（list 项）上声明 `"vod_tag": "folder"`，
 * 表示该卡不是一部可播的片，而是一个文件夹（主播/播单/合集/作者/频道等）；
 * 点开应拿条目 vod_id 当 tid 再调 categoryContent 铺一页新列表，列表里的
 * 普通条目再进详情播放。只认协议标记，不猜 id 前缀、不认源名。
 */
object FolderRules {

    /** 标记值是否为 folder（大小写/首尾空白不敏感；其余值一律不是）。 */
    fun isFolderTag(tag: String?): Boolean =
        tag?.trim().equals("folder", ignoreCase = true)

    /**
     * 分类级 folder 继承：分类本身标了 folder 时，其下未显式声明 vod_tag 的
     * 条目默认按文件夹；条目显式声明（folder 或其它值）优先，不覆盖。
     * 分类不是 folder 时原样返回（同一列表实例，调用方无需判等）。
     */
    fun inheritClassTag(items: List<Vod>, classTag: String?): List<Vod> {
        if (!isFolderTag(classTag)) return items
        if (items.none { it.vodTag.isBlank() }) return items
        return items.map { if (it.vodTag.isBlank()) it.copy(vodTag = "folder") else it }
    }

    /** 点击分发：文件夹进列表页，普通条目进详情。全部入口共用这一处判断。 */
    enum class OpenTarget { FOLDER, DETAIL }

    fun openTarget(vod: Vod): OpenTarget =
        if (vod.isFolder && vod.vodId.isNotBlank()) OpenTarget.FOLDER else OpenTarget.DETAIL
}
