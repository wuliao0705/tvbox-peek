package dev.yingzhou.app.player

import android.content.Context

// 作者：无聊
// 弹幕聚合偏好与 danmu_api 服务地址持久化。

class DanmakuPrefsStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("yingzhou_danmaku", Context.MODE_PRIVATE)

    fun read(): DanmakuPrefs = DanmakuPrefs(
        enabled = prefs.getBoolean("enabled", true),
        density = prefs.getFloat("density", 1f),
        speed = prefs.getFloat("speed", 1f),
        opacity = prefs.getFloat("opacity", 1f),
        fontScale = prefs.getFloat("fontScale", 1f),
        offsetSec = prefs.getInt("offsetSec", 0),
    ).normalized()

    fun write(value: DanmakuPrefs) {
        val p = value.normalized()
        prefs.edit().putBoolean("enabled", p.enabled).putFloat("density", p.density)
            .putFloat("speed", p.speed).putFloat("opacity", p.opacity)
            .putFloat("fontScale", p.fontScale).putInt("offsetSec", p.offsetSec).apply()
    }

    var serviceBase: String
        get() = prefs.getString("serviceBase", "").orEmpty()
        set(value) = prefs.edit().putString("serviceBase", DanmuApi.normalizeBase(value)).apply()
}
