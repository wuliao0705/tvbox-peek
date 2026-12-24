package dev.yingzhou.app.player

import android.content.Context
import dev.yingzhou.app.data.getBooleanSafe
import dev.yingzhou.app.data.getFloatSafe
import dev.yingzhou.app.data.getIntSafe
import dev.yingzhou.app.data.getLongSafe
import dev.yingzhou.app.data.getStringSafe

// 作者：无聊
// 弹幕聚合偏好与 danmu_api 服务地址持久化。

class DanmakuPrefsStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("yingzhou_danmaku", Context.MODE_PRIVATE)

    fun read(): DanmakuPrefs = DanmakuPrefs(
        enabled = prefs.getBooleanSafe("enabled", true),
        density = prefs.getFloatSafe("density", 1f),
        speed = prefs.getFloatSafe("speed", 1f),
        opacity = prefs.getFloatSafe("opacity", 1f),
        fontScale = prefs.getFloatSafe("fontScale", 1f),
        offsetSec = prefs.getIntSafe("offsetSec", 0),
        filter = DanmakuFilterRules.Rules(
            blockedKeywords = lines("filterBlocked"),
            blockedPatterns = lines("filterPatterns"),
            allowedKeywords = lines("filterAllowed"),
            blockedModes = prefs.getStringSafe("filterModes", "").orEmpty()
                .split(',').mapNotNull { it.trim().toIntOrNull() }.toSet(),
            maxLength = prefs.getIntSafe("filterMaxLength", 0),
            // 优化22：重复合并默认开（3 秒窗口）。此前无任何 UI 写过此键，
            // 默认 0 等于功能不存在；用户可在弹幕页关，关后写入 0 不再被默认覆盖。
            dedupeWindowMs = prefs.getLongSafe("filterDedupeMs", 3_000L),
        ),
        customApiTemplate = prefs.getStringSafe("customApiTemplate", "").orEmpty(),
    ).normalized()

    private fun lines(key: String): List<String> =
        prefs.getStringSafe(key, "").orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }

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
            .putLong("filterDedupeMs", p.filter.dedupeWindowMs)
            .putString("customApiTemplate", p.customApiTemplate.trim()).apply()
    }

    var serviceBase: String
        get() = prefs.getStringSafe("serviceBase", "").orEmpty()
        set(value) = prefs.edit().putString("serviceBase", DanmuApi.normalizeServiceInput(value)).apply()
}
