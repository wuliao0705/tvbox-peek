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
        filter = DanmakuFilterRules.Rules(
            blockedKeywords = lines("filterBlocked"),
            blockedPatterns = lines("filterPatterns"),
            allowedKeywords = lines("filterAllowed"),
            blockedModes = prefs.getString("filterModes", "").orEmpty()
                .split(',').mapNotNull { it.trim().toIntOrNull() }.toSet(),
            maxLength = prefs.getInt("filterMaxLength", 0),
            dedupeWindowMs = prefs.getLong("filterDedupeMs", 0L),
        ),
    ).normalized()

    private fun lines(key: String): List<String> =
        prefs.getString(key, "").orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }

    fun write(value: DanmakuPrefs) {
        val p = value.normalized()
        prefs.edit().putBoolean("enabled", p.enabled).putFloat("density", p.density)
            .putFloat("speed", p.speed).putFloat("opacity", p.opacity)
            .putFloat("fontScale", p.fontScale).putInt("offsetSec", p.offsetSec)
            .putString("filterBlocked", p.filter.blockedKeywords.joinToString("\n"))
            .putString("filterPatterns", p.filter.blockedPatterns.joinToString("\n"))
            .putString("filterAllowed", p.filter.allowedKeywords.joinToString("\n"))
            .putString("filterModes", p.filter.blockedModes.joinToString(","))
            .putInt("filterMaxLength", p.filter.maxLength)
            .putLong("filterDedupeMs", p.filter.dedupeWindowMs).apply()
    }

    var serviceBase: String
        get() = prefs.getString("serviceBase", "").orEmpty()
        set(value) = prefs.edit().putString("serviceBase", DanmuApi.normalizeBase(value)).apply()
}
