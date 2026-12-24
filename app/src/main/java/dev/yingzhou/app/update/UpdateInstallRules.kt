package dev.yingzhou.app.update

import android.content.Context
import dev.yingzhou.app.data.getBooleanSafe
import dev.yingzhou.app.data.getStringSafe

/**
 * 应用更新（2026-12-24 预览核对补齐）纯逻辑 + 偏好：
 * 只显示更新（无通道/版本字样区分），软件内检测 → 下载安装包 →
 * 校验签名与大小 → 覆盖安装，历史收藏配置保留。
 */
object UpdateInstallRules {
    /** 下载前准入：可信 https + 严格更新 + sha 形态合法（复用既有策略）。 */
    fun admitDownload(currentVersionCode: Int, candidateVersionCode: Int,
        apkUrl: String, sha256: String): Boolean =
        UpdateArtifactPolicy.admit(currentVersionCode, candidateVersionCode, apkUrl, sha256)

    /**
     * 下载后校验：大小与预期一致（预期未知则只要求非空）、
     * sha256 与预期一致（预期为空走系统签名校验兜底，不假装已验）。
     * 返回 null=通过，否则人读失败原因，校验不过不安装。
     */
    fun verifyDownload(actualBytes: Long, expectedBytes: Long,
        actualSha256: String, expectedSha256: String): String? = when {
        actualBytes <= 0 -> "安装包为空，已取消安装"
        expectedBytes > 0 && actualBytes != expectedBytes ->
            "安装包大小对不上（预期 $expectedBytes，实际 $actualBytes），已取消安装"
        expectedSha256.isNotBlank() &&
            !actualSha256.equals(expectedSha256.trim(), ignoreCase = true) ->
            "安装包校验码对不上，已取消安装"
        else -> null
    }

    /** 包大小人读文案；未知不编数字。 */
    fun sizeLabel(bytes: Long): String = when {
        bytes <= 0 -> "大小未知"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> String.format(java.util.Locale.ROOT, "%.1f MB", bytes / 1048576.0)
    }

    /** 自动检查频率：每天 / 每周 / 手动。 */
    enum class CheckFrequency(val title: String, val intervalMs: Long) {
        DAILY("每天", 24 * 60 * 60 * 1000L),
        WEEKLY("每周", 7 * 24 * 60 * 60 * 1000L),
        MANUAL("手动", Long.MAX_VALUE);

        companion object {
            fun of(name: String?): CheckFrequency =
                entries.firstOrNull { it.name == name } ?: DAILY
        }
    }

    /** 是否该自动检查：开关开、非手动、距上次达到频率间隔。 */
    fun shouldAutoCheck(enabled: Boolean, frequency: CheckFrequency,
        lastCheckMs: Long, nowMs: Long): Boolean {
        if (!enabled || frequency == CheckFrequency.MANUAL) return false
        if (lastCheckMs <= 0) return true
        return nowMs - lastCheckMs >= frequency.intervalMs
    }

    /** 是否允许自动下载：仅 Wi-Fi 开时移动网络只提醒不下载。 */
    fun mayAutoDownload(wifiOnly: Boolean, onWifi: Boolean): Boolean =
        !wifiOnly || onWifi
}

data class UpdatePrefs(
    val autoCheck: Boolean = true,
    val frequency: UpdateInstallRules.CheckFrequency =
        UpdateInstallRules.CheckFrequency.DAILY,
    val wifiOnly: Boolean = true,
    val backgroundDownload: Boolean = true,
)

class UpdatePrefsStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("update_prefs", Context.MODE_PRIVATE)

    fun read(): UpdatePrefs = UpdatePrefs(
        autoCheck = prefs.getBooleanSafe("autoCheck", true),
        frequency = UpdateInstallRules.CheckFrequency.of(
            prefs.getStringSafe("frequency", null)),
        wifiOnly = prefs.getBooleanSafe("wifiOnly", true),
        backgroundDownload = prefs.getBooleanSafe("backgroundDownload", true),
    )

    fun write(value: UpdatePrefs) {
        prefs.edit()
            .putBoolean("autoCheck", value.autoCheck)
            .putString("frequency", value.frequency.name)
            .putBoolean("wifiOnly", value.wifiOnly)
            .putBoolean("backgroundDownload", value.backgroundDownload).apply()
    }
}
