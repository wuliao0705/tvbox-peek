package dev.yingzhou.app.ui.live

import android.content.Context

// 作者：无聊
// 直播专区偏好持久化：布局/排序/合并线路/只看节目单/搜索范围/默认源。
// 默认源 = 进专区先打开的源（源管理里「设为默认」），源被删后自动失效回退首源。

class LivePrefs(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("yingzhou_live", Context.MODE_PRIVATE)

    var layout: LiveLayout
        get() = enumOf(prefs.getString(KEY_LAYOUT, null), LiveLayout.GRID)
        set(value) { prefs.edit().putString(KEY_LAYOUT, value.name).apply() }

    var sort: LiveSort
        get() = enumOf(prefs.getString(KEY_SORT, null), LiveSort.SOURCE)
        set(value) { prefs.edit().putString(KEY_SORT, value.name).apply() }

    var mergeLines: Boolean
        get() = prefs.getBoolean(KEY_MERGE, true)
        set(value) { prefs.edit().putBoolean(KEY_MERGE, value).apply() }

    var onlyProgramme: Boolean
        get() = prefs.getBoolean(KEY_ONLY_EPG, false)
        set(value) { prefs.edit().putBoolean(KEY_ONLY_EPG, value).apply() }

    var searchScope: LiveSearchScope
        get() = enumOf(prefs.getString(KEY_SCOPE, null), LiveSearchScope.CURRENT)
        set(value) { prefs.edit().putString(KEY_SCOPE, value.name).apply() }

    /** 用户单独添加的 EPG 节目单地址：源未声明 x-tvg-url 时作备用节目单。 */
    var customEpgUrl: String
        get() = prefs.getString(KEY_CUSTOM_EPG, "").orEmpty()
        set(value) { prefs.edit().putString(KEY_CUSTOM_EPG, value).apply() }

    var defaultSourceId: String
        get() = prefs.getString(KEY_DEFAULT_SOURCE, "").orEmpty()
        set(value) { prefs.edit().putString(KEY_DEFAULT_SOURCE, value).apply() }

    /** 源测速结果缓存（源管理页重进不丢）：siteId -> 展示文案。 */
    fun sourceStat(siteId: String): String =
        prefs.getString(KEY_STAT_PREFIX + siteId, "").orEmpty()

    fun putSourceStat(siteId: String, text: String) {
        prefs.edit().putString(KEY_STAT_PREFIX + siteId, text).apply()
    }

    private inline fun <reified T : Enum<T>> enumOf(name: String?, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: fallback

    private companion object {
        const val KEY_LAYOUT = "layout"
        const val KEY_SORT = "sort"
        const val KEY_MERGE = "merge_lines"
        const val KEY_ONLY_EPG = "only_programme"
        const val KEY_SCOPE = "search_scope"
        const val KEY_DEFAULT_SOURCE = "default_source"
        const val KEY_CUSTOM_EPG = "custom_epg_url"
        const val KEY_STAT_PREFIX = "stat_"
    }
}
