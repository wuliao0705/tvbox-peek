package dev.yingzhou.app.ui.live

import android.content.Context
import dev.yingzhou.app.data.getBooleanSafe
import dev.yingzhou.app.data.getStringSafe

// 作者：无聊
// 直播专区偏好持久化：布局/排序/合并线路/只看节目单/搜索范围/默认源，
// 以及夜航回望记忆（上次/上一个频道）与按频道记的上次线路。
// 默认源 = 进专区先打开的源（源管理里「设为默认」），源被删后自动失效回退首源。
// 频道记忆里的 vodId 是流地址，只存本机私有 prefs（与播放历史同级），不外发不打日志。

class LivePrefs(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("yingzhou_live", Context.MODE_PRIVATE)

    var layout: LiveLayout
        get() = enumOf(prefs.getStringSafe(KEY_LAYOUT, null), LiveLayout.GRID)
        set(value) { prefs.edit().putString(KEY_LAYOUT, value.name).apply() }

    var sort: LiveSort
        get() = enumOf(prefs.getStringSafe(KEY_SORT, null), LiveSort.SOURCE)
        set(value) { prefs.edit().putString(KEY_SORT, value.name).apply() }

    var mergeLines: Boolean
        get() = prefs.getBooleanSafe(KEY_MERGE, true)
        set(value) { prefs.edit().putBoolean(KEY_MERGE, value).apply() }

    var onlyProgramme: Boolean
        get() = prefs.getBooleanSafe(KEY_ONLY_EPG, false)
        set(value) { prefs.edit().putBoolean(KEY_ONLY_EPG, value).apply() }

    var searchScope: LiveSearchScope
        get() = enumOf(prefs.getStringSafe(KEY_SCOPE, null), LiveSearchScope.CURRENT)
        set(value) { prefs.edit().putString(KEY_SCOPE, value.name).apply() }

    /** 用户单独添加的 EPG 节目单地址：源未声明 x-tvg-url 时作备用节目单。 */
    var customEpgUrl: String
        get() = prefs.getStringSafe(KEY_CUSTOM_EPG, "").orEmpty()
        set(value) { prefs.edit().putString(KEY_CUSTOM_EPG, value).apply() }

    var defaultSourceId: String
        get() = prefs.getStringSafe(KEY_DEFAULT_SOURCE, "").orEmpty()
        set(value) { prefs.edit().putString(KEY_DEFAULT_SOURCE, value).apply() }

    /** 源测速结果缓存（源管理页重进不丢）：siteId -> 展示文案。 */
    fun sourceStat(siteId: String): String =
        prefs.getStringSafe(KEY_STAT_PREFIX + siteId, "").orEmpty()

    fun putSourceStat(siteId: String, text: String) {
        prefs.edit().putString(KEY_STAT_PREFIX + siteId, text).apply()
    }

    /** 夜航回望：上次播放的频道（无记录/坏数据为 null）。 */
    val lastChannel: LiveChannelMemory?
        get() = LiveRules.decodeMemory(prefs.getStringSafe(KEY_LAST_CHANNEL, null))

    /** 夜航回望：上一个频道，切回入口的目标。 */
    val previousChannel: LiveChannelMemory?
        get() = LiveRules.decodeMemory(prefs.getStringSafe(KEY_PREV_CHANNEL, null))

    /** 该频道上次用的线路 vodId（未记过为空串，调用方回退首条）。 */
    fun lastLineVodId(siteId: String, channelName: String): String =
        LiveRules.decodeLineEntry(prefs.getStringSafe(
            KEY_LINE_PREFIX + LiveRules.channelKey(siteId, channelName), null)).second

    /**
     * 记录一次直播播放：轮转上次/上一个频道；recordLine 时同时记住该频道
     * 本次线路（下次合并行直点优先播它）。节目单入口等「非主动选线」的播放
     * 传 recordLine=false，避免把用户选好的线路冲成默认首条。
     * 返回轮转后的 (上次, 上一个) 供 UI 即时刷新回望条。
     */
    fun recordPlayed(
        played: LiveChannelMemory, recordLine: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): Pair<LiveChannelMemory, LiveChannelMemory?> {
        val (last, previous) = LiveRules.rotateMemory(
            lastChannel, previousChannel, played)
        val editor = prefs.edit()
            .putString(KEY_LAST_CHANNEL, LiveRules.encodeMemory(last))
        if (previous == null) editor.remove(KEY_PREV_CHANNEL)
        else editor.putString(KEY_PREV_CHANNEL, LiveRules.encodeMemory(previous))
        if (recordLine) {
            val key = KEY_LINE_PREFIX +
                LiveRules.channelKey(played.siteId, played.name)
            editor.putString(key, LiveRules.encodeLineEntry(nowMs, played.vodId))
            // 线路记忆封顶：把全部条目时间戳读出来，超限删最旧（新条目最新不误删）。
            val entries = prefs.all.entries
                .filter { it.key.startsWith(KEY_LINE_PREFIX) }
                .associate { it.key to
                    LiveRules.decodeLineEntry(it.value as? String).first }
                .toMutableMap()
            entries[key] = nowMs
            LiveRules.lineKeysToPrune(entries).forEach { editor.remove(it) }
        }
        editor.apply()
        return last to previous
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
        const val KEY_LAST_CHANNEL = "last_channel"
        const val KEY_PREV_CHANNEL = "previous_channel"
        const val KEY_LINE_PREFIX = "line_"
    }
}
