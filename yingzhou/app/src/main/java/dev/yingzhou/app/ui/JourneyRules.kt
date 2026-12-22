package dev.yingzhou.app.ui

/**
 * 优化27-A 用户旅程小摩擦纯规则（无 Android 依赖，可单测）。
 *
 * 首次使用：一个接口/站源都没配时，首页空态与失败态的主行动必须是
 * 「添加接口」，不能只给「刷新」——没源刷新多少次都是空，用户会以为
 * App 坏了。只要有任一可用入口（网络接口配置、本地 py/js 源、CMS
 * 地址、已选站源），空态才回到刷新/换分类口径。
 */
object JourneyRules {

    enum class HomeEmptyAction { ADD_INTERFACE, REFRESH, NONE }

    fun homeEmptyAction(
        configCount: Int,
        localSourceCount: Int,
        hasCms: Boolean,
        hasActiveSource: Boolean,
        preview: Boolean,
    ): HomeEmptyAction = when {
        preview -> HomeEmptyAction.NONE
        configCount <= 0 && localSourceCount <= 0 && !hasCms && !hasActiveSource ->
            HomeEmptyAction.ADD_INTERFACE
        else -> HomeEmptyAction.REFRESH
    }

    /** 搜索来源目录为空时的下一步文案：分清「没配接口」与「目录没刷出来」。 */
    fun searchCatalogEmptyHint(hasAnyInterface: Boolean): String =
        if (hasAnyInterface) "来源列表暂时为空，可尝试刷新来源。"
        else "还没有可搜索的来源：先添加接口，导入后就能多源搜片。"
}
