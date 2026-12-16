package dev.yingzhou.app.convenience

import android.content.Context

/** 专区入口显隐：直播/音乐/TG/网盘等专区可在设置里隐藏或打开，默认全部显示。 */
object Zones {
    const val LIVE = "live"
    const val MUSIC = "music"
    const val TELEGRAM = "telegram"
    const val CLOUD_PAN = "cloudpan"
    val ALL = listOf(
        LIVE to "直播专区",
        MUSIC to "音乐专区",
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
