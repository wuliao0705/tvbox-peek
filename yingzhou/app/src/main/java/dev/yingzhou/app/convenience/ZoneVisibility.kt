package dev.yingzhou.app.convenience

import android.content.Context

/** 专区入口显隐（旧存储）：根区块以 NavTabs.hiddenNav 为准，设置页双写同步到这里，
 * 保证首页直播入口/更多区块等旧读取点一致；TG/网盘只存这里。默认全部显示。 */
object Zones {
    const val LIVE = "live"
    const val MUSIC = "music"
    const val TELEGRAM = "telegram"
    const val CLOUD_PAN = "cloudpan"
    const val HTML = "html"
    val ALL = listOf(
        LIVE to "直播专区",
        MUSIC to "音乐专区",
        HTML to "HTML 专区",
        TELEGRAM to "TG 频道",
        CLOUD_PAN to "网盘一键登录",
    )
}

class ZoneVisibilityStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("zone_visibility_v1", Context.MODE_PRIVATE)

    fun visible(zone: String): Boolean = prefs.getBoolean("zone:$zone", true)

    fun setVisible(zone: String, visible: Boolean) {
        prefs.edit().putBoolean("zone:$zone", visible).apply()
    }
}
