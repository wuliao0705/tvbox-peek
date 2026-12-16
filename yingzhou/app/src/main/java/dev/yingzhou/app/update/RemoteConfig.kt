package dev.yingzhou.app.update

import org.json.JSONObject
import java.security.MessageDigest

/**
 * 远程配置（更新 + 拉闸）数据模型与校验。
 *
 * 配置文件 update.json 托管在 GitHub 仓库（raw 直达），结构：
 * {
 *   "schema": 1,
 *   "configVersion": 3,              // 单调递增，防回滚重放旧配置
 *   "issuedAt": 1797400000,          // 秒
 *   "expiresAt": 1798000000,         // 秒；过期配置只用于更新提示，不再拉闸
 *   "enabled": true,                 // false = 拉闸停用
 *   "killMessage": "维护中…",         // 拉闸时展示原因
 *   "minVersionCode": 24,            // 低于此版本强制更新（不等于拉闸）
 *   "latest": {
 *     "versionCode": 25, "versionName": "0.16.0",
 *     "apkUrl": "https://github.com/.../releases/download/v0.16.0/yingzhou.apk",
 *     "sha256": "…", "notes": "更新说明", "force": false
 *   },
 *   "checksum": "…"                  // 上述字段规范串的 SHA-256，防损坏/篡改传输
 * }
 *
 * 防误拉闸原则：
 *  - 拉取失败 / 解析失败 / 校验失败 → 一律不拉闸，沿用本地缓存或默认放行。
 *  - 只有 enabled=false 且配置未过期、configVersion 不回滚、checksum 正确时才拉闸。
 *  - 拉闸只遮罩界面提示，不删任何用户数据；改回 enabled=true 下次拉取自动恢复。
 */
data class LatestRelease(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val notes: String,
    val force: Boolean,
)

data class RemoteConfig(
    val configVersion: Long,
    val issuedAt: Long,
    val expiresAt: Long,
    val enabled: Boolean,
    val killMessage: String,
    val minVersionCode: Int,
    val latest: LatestRelease?,
) {
    fun isExpired(nowSec: Long): Boolean = expiresAt > 0 && nowSec > expiresAt

    /** 是否应拉闸：停用且未过期。过期配置失效，避免忘恢复导致永久停用。 */
    fun shouldKill(nowSec: Long): Boolean = !enabled && !isExpired(nowSec)
}

object RemoteConfigParser {
    /** 只接受 GitHub 官方域名，防止配置被指向任意下载源。 */
    private val allowedHosts = setOf(
        "github.com", "raw.githubusercontent.com",
        "objects.githubusercontent.com", "release-assets.githubusercontent.com",
    )

    fun isAllowedUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.any { it.isWhitespace() || it.isISOControl() }) return false
        if (!trimmed.startsWith("https://", ignoreCase = true)) return false
        val authority = trimmed.substring(8).substringBefore('/')
        if ('@' in authority) return false
        val host = authority.substringBefore(':').lowercase().trimEnd('.')
        return host in allowedHosts
    }

    /** 规范串：字段固定顺序拼接，checksum 对它计算。签名工具须用同一规则。 */
    fun canonical(
        configVersion: Long, issuedAt: Long, expiresAt: Long,
        enabled: Boolean, killMessage: String, minVersionCode: Int,
        latest: LatestRelease?,
    ): String = listOf(
        "yz-update-v1", configVersion.toString(), issuedAt.toString(),
        expiresAt.toString(), enabled.toString(), killMessage,
        minVersionCode.toString(),
        latest?.versionCode?.toString() ?: "",
        latest?.versionName ?: "", latest?.apkUrl ?: "",
        latest?.sha256 ?: "", latest?.force?.toString() ?: "",
    ).joinToString("|")

    fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /**
     * 解析并校验。任一校验失败返回 null（调用方按“无配置”处理，绝不拉闸）。
     * [lastSeenConfigVersion] 本地已见最大版本，小于它视为回滚重放，拒绝。
     */
    fun parse(jsonText: String, lastSeenConfigVersion: Long): RemoteConfig? {
        val root = runCatching { JSONObject(jsonText) }.getOrNull() ?: return null
        if (root.optInt("schema", -1) != 1) return null
        val configVersion = root.optLong("configVersion", -1)
        if (configVersion < 0 || configVersion < lastSeenConfigVersion) return null
        val issuedAt = root.optLong("issuedAt", 0)
        val expiresAt = root.optLong("expiresAt", 0)
        if (!root.has("enabled")) return null
        val enabled = root.optBoolean("enabled", true)
        val killMessage = root.optString("killMessage", "")
        val minVersionCode = root.optInt("minVersionCode", 0)
        val latest = root.optJSONObject("latest")?.let { o ->
            val apkUrl = o.optString("apkUrl", "")
            if (!isAllowedUrl(apkUrl)) return null
            if (o.optInt("versionCode", 0) <= 0) return null
            val sha = o.optString("sha256", "")
            if (sha.isNotBlank() && !Regex("[0-9a-fA-F]{64}").matches(sha)) return null
            LatestRelease(
                versionCode = o.optInt("versionCode", 0),
                versionName = o.optString("versionName", ""),
                apkUrl = apkUrl,
                sha256 = o.optString("sha256", ""),
                notes = o.optString("notes", ""),
                force = o.optBoolean("force", false),
            )
        }
        val checksum = root.optString("checksum", "")
        if (checksum.isBlank()) return null
        val expect = sha256Hex(
            canonical(configVersion, issuedAt, expiresAt, enabled, killMessage, minVersionCode, latest)
        )
        if (!checksum.equals(expect, ignoreCase = true)) return null
        return RemoteConfig(configVersion, issuedAt, expiresAt, enabled, killMessage, minVersionCode, latest)
    }
}

/** 当前版本相对远程配置的判定结果。 */
sealed interface UpdateDecision {
    data object Ok : UpdateDecision
    data class Killed(val message: String) : UpdateDecision
    data class UpdateAvailable(val latest: LatestRelease, val forced: Boolean) : UpdateDecision
}

object UpdateDecider {
    fun decide(config: RemoteConfig?, currentVersionCode: Int, nowSec: Long): UpdateDecision {
        if (config == null || config.isExpired(nowSec)) return UpdateDecision.Ok
        if (config.shouldKill(nowSec)) {
            return UpdateDecision.Killed(
                config.killMessage.ifBlank { "映舟暂时停用维护，请稍后再试。" }
            )
        }
        val latest = config.latest ?: return UpdateDecision.Ok
        if (latest.versionCode <= currentVersionCode) return UpdateDecision.Ok
        val forced = latest.force || currentVersionCode < config.minVersionCode
        return UpdateDecision.UpdateAvailable(latest, forced)
    }
}
