package dev.yingzhou.app.data

/** Resolved novel/pics protocols take priority over this optional declared type. */
enum class ContentKind { VIDEO, TEXT, IMAGES }

/** 统一媒体模型：字段名与 CMS / TVBox 的 vod_* 保持一致，便于两端共用 UI。 */
data class Vod(
    val vodId: String = "",
    val vodName: String = "",
    val vodPic: String = "",
    val vodRemarks: String = "",
    val vodYear: String = "",
    val vodArea: String = "",
    val typeName: String = "",
    val vodContent: String = "",
    val vodPlayFrom: String = "",
    val vodPlayUrl: String = "",
    val contentType: String = "",
    val author: String = "", val latest: String = "", val wordCount: String = "",
    val actions: String = "", val detailHtml: String = "",
    // 详情页字段（站点 vod_* 原样保留，缺失为空串，UI 据此隐藏分区）：
    val vodActor: String = "", val vodDirector: String = "",
    val vodScore: String = "", val vodDoubanScore: String = "",
    /** 横版大图（vod_pic_slide 等）；无则详情页用海报模糊兜底。 */
    val vodBackdrop: String = "",
    val vodLang: String = "", val vodDuration: String = "", val vodClass: String = "",
    /** 封面请求头 JSON（源站 Referer/UA 或规则 @headers）；空则图片层按域名推导。 */
    val vodPicHeaders: String = "",
    /** 直播频道 tvg-id（EPG 对齐用）；非直播为空。 */
    val tvgId: String = "",
    /** 源声明的更新时间（ruleSearch/ruleExplore/ruleBookInfo.updateTime）；无此规则为空。放末尾保位置参数兼容。 */
    val updateTime: String = "",
    /**
     * TVBox 条目标记（vod_tag）：「folder」表示这张卡是文件夹（主播/播单/合集等），
     * 点开应拿 vodId 当 tid 再调 categoryContent 铺列表，而不是进详情选集。
     * 空串为普通条目。末尾字段保位置参数兼容。
     */
    val vodTag: String = "",
) {
    val subtitle: String
        get() = listOf(vodRemarks, vodYear, vodArea).filter { it.isNotBlank() }.joinToString(" · ")

    /** 是否文件夹型条目（只认协议 vod_tag=folder，不猜 id 前缀/源名）。 */
    val isFolder: Boolean get() = FolderRules.isFolderTag(vodTag)
}

data class VodClass(val typeId: String, val typeName: String,
    val section: String = "", val channel: String = "", val block: String = "",
    /** 分类海报样式（TVBox class style）：land 横版 / rect 竖版矩形，空为默认竖版。末尾字段保位置参数兼容。 */
    val styleType: String = "", val ratio: Float = 0f,
    /**
     * 分类级 TVBox 标记（class 的 vod_tag）：「folder」表示该分类下条目默认是
     * 文件夹（如主播/播单分类），条目自身显式 vod_tag 优先。末尾字段保兼容。
     */
    val tag: String = "") {
    val isFolderClass: Boolean get() = FolderRules.isFolderTag(tag)
}

/** 筛选下拉的单个可选项（TVBox filter value 项：n=显示名, v=提交值）。 */
data class FilterOption(val name: String = "", val value: String = "")

/** 分类筛选的一个维度（如「地区」「年代」「排序」）。 */
data class VodFilter(
    val key: String = "",
    val name: String = "",
    val values: List<FilterOption> = emptyList(),
    /** 源声明的默认选中值（TVBox filter init）；空为不预选。末尾字段保位置参数兼容。 */
    val init: String = "",
)

data class HomeData(
    val classes: List<VodClass> = emptyList(),
    val list: List<Vod> = emptyList(),
    /** typeId -> 该分类的筛选维度列表。CMS 源恒为空。 */
    val filters: Map<String, List<VodFilter>> = emptyMap(),
    /** Source-owned discover widgets; never executed by the JSON decoder. */
    val exploreItems: String = "",
)

data class PageData(
    val list: List<Vod> = emptyList(),
    val page: Int = 1,
    val pageCount: Int = 0,
    val total: Int = 0,
    val limit: Int = 0,
    /** null: source omitted dimensions; empty: source explicitly cleared them. */
    val filters: List<VodFilter>? = null,
    val diagnostic: String = "",
) {
    /**
     * 是否还有下一页。[requestedPage] 是调用方实际请求的页码：源回显的
     * [page] 不可信（常恒回 1 或回总数），拿它比 pageCount 会提前停页
     * 或跳页，分页游标一律以请求页为准。优先 pageCount，其次 limit
     * （本页满即可能还有），否则列表非空即视为还有。
     */
    fun hasNext(requestedPage: Int): Boolean = when {
        pageCount > 0 -> requestedPage.coerceAtLeast(1) < pageCount
        limit > 0 -> list.size >= limit
        else -> list.isNotEmpty()
    }

    /** 无请求页上下文时的兼容口径（回显页）；有游标的调用方用带参版。 */
    fun hasNext(): Boolean = hasNext(page)
}

/** 播放地址解析结果：playerContent 的返回值。 */
data class PlayerData(
    val url: String = "",
    val parse: Int = 0,
    val header: Map<String, String> = emptyMap(),
    val format: String = "",
    val subtitle: String = "",
    val danmaku: String = "",
    val contentType: String = "",
    val html: String = "", val actions: String = "",
)

data class Episode(val name: String, val url: String)

/** 一个播放线路（vod_play_from 的一个分组）及其剧集。 */
data class PlayGroup(val name: String, val episodes: List<Episode>)

/** 加载状态：UI 只用这一套，避免各页面各写一份。 */
sealed interface LoadState<out T> {
    data object Idle : LoadState<Nothing>
    data object Loading : LoadState<Nothing>
    data class Success<T>(val data: T) : LoadState<T>
    data class Failure(val message: String, val detail: String = "") : LoadState<Nothing>
}

/** 可预期的业务错误：message 给用户看，detail 给「查看详情」看。 */
class YingzhouException(message: String, val detail: String = "") : Exception(message)
