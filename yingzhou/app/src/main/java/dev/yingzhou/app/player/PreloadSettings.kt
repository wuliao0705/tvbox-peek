package dev.yingzhou.app.player

import android.content.Context
import dev.yingzhou.app.data.getBooleanSafe
import dev.yingzhou.app.data.getStringSafe

/**
 * 预载三层开关与流量策略（独立 prefs，不碰全局 SettingsStore，
 * 避免与设置页并行施工冲突；设置页只需读写 [PreloadSettingsStore]）。
 *
 * 三层：
 *  - 详情页预载：详情打开后，后台预取当前选中集的取链 + 媒体头部，
 *    点播放直接起播。
 *  - 下一集预载：播放中（避开首帧窗口）预取下一集地址 + 首分片。
 *  - 全局预载：空闲时预热历史/收藏的海报与详情、常用源详情缓存。
 *
 * 默认全开但计量网络一律不预载（WIFI_ONLY）：预载是优化项，
 * 绝不能偷用户移动流量；用户显式改策略才放宽。
 */
data class PreloadSettings(
    val master: Boolean = true,
    val detailLayer: Boolean = true,
    val nextEpisodeLayer: Boolean = true,
    val globalLayer: Boolean = true,
    val meteredPolicy: MeteredPolicy = MeteredPolicy.WIFI_ONLY,
) {
    enum class MeteredPolicy(val title: String, val detail: String) {
        WIFI_ONLY("仅 Wi-Fi 预载", "移动流量下不预载任何内容"),
        METERED_SMALL("移动流量小配额", "移动流量下只预载详情层与下一集的小头部，全局层仍只走 Wi-Fi"),
        ANY("任意网络预载", "移动流量也按 Wi-Fi 配额预载（耗流量）"),
    }

    /** 该层开关（含总开关）是否打开。 */
    fun layerEnabled(layer: PreloadLayer): Boolean = master && when (layer) {
        PreloadLayer.DETAIL -> detailLayer
        PreloadLayer.NEXT_EPISODE -> nextEpisodeLayer
        PreloadLayer.GLOBAL -> globalLayer
    }

    companion object {
        /** 纯解析：prefs 原始值 -> 设置，损坏/未知值回默认（单测覆盖）。 */
        fun parse(
            master: Boolean?, detail: Boolean?, next: Boolean?, global: Boolean?,
            meteredPolicyName: String?,
        ): PreloadSettings = PreloadSettings(
            master = master ?: true,
            detailLayer = detail ?: true,
            nextEpisodeLayer = next ?: true,
            globalLayer = global ?: true,
            meteredPolicy = MeteredPolicy.entries.firstOrNull { it.name == meteredPolicyName }
                ?: MeteredPolicy.WIFI_ONLY,
        )
    }
}

enum class PreloadLayer { DETAIL, NEXT_EPISODE, GLOBAL }

class PreloadSettingsStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("preload-options", Context.MODE_PRIVATE)

    fun read(): PreloadSettings = PreloadSettings.parse(
        master = runCatching { prefs.getBooleanSafe(KEY_MASTER, true) }.getOrNull(),
        detail = runCatching { prefs.getBooleanSafe(KEY_DETAIL, true) }.getOrNull(),
        next = runCatching { prefs.getBooleanSafe(KEY_NEXT, true) }.getOrNull(),
        global = runCatching { prefs.getBooleanSafe(KEY_GLOBAL, true) }.getOrNull(),
        meteredPolicyName = runCatching { prefs.getStringSafe(KEY_METERED, null) }.getOrNull(),
    )

    fun write(value: PreloadSettings) {
        prefs.edit()
            .putBoolean(KEY_MASTER, value.master)
            .putBoolean(KEY_DETAIL, value.detailLayer)
            .putBoolean(KEY_NEXT, value.nextEpisodeLayer)
            .putBoolean(KEY_GLOBAL, value.globalLayer)
            .putString(KEY_METERED, value.meteredPolicy.name)
            .apply()
    }

    private companion object {
        const val KEY_MASTER = "master"
        const val KEY_DETAIL = "detail-layer"
        const val KEY_NEXT = "next-episode-layer"
        const val KEY_GLOBAL = "global-layer"
        const val KEY_METERED = "metered-policy"
    }
}
