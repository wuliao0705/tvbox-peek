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
 *   "disabledVersionCodes": [60,61], // 按版本关停名单：命中即停用面板不可进入
 *   "forceMessage": "请更新…",      // 强制更新面板文案（空=默认文案）
 *   "downloadUrl": "https://github.com/…/yingzhou.apk", // 下载直达（空=用 latest.apkUrl）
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
    /** 安装包大小（字节，0=未知）：只作展示与下载校验预期，不进 checksum 规范串。 */
    val sizeBytes: Long = 0,
    /** 发布时间（秒，0=未知）：只作展示。 */
    val publishedAt: Long = 0,
)

data class RemoteConfig(
    val configVersion: Long,
    val issuedAt: Long,
    val expiresAt: Long,
    val enabled: Boolean,
    val killMessage: String,
    val minVersionCode: Int,
    val latest: LatestRelease?,
    val disabledVersionCodes: Set<Int> = emptySet(),
    val forceMessage: String = "",
    val downloadUrl: String = "",
) {
    fun isExpired(nowSec: Long): Boolean = expiresAt > 0 && nowSec > expiresAt

    /** 是否应拉闸：总开关停用且未过期。过期配置失效，避免忘恢复导致永久停用。 */
    fun shouldKill(nowSec: Long): Boolean = !enabled && !isExpired(nowSec)

    /** 当前版本是否被按版本关停（未过期才生效，防忘恢复永久停用）。 */
    fun isVersionDisabled(currentVersionCode: Int, nowSec: Long): Boolean =
        !isExpired(nowSec) && currentVersionCode > 0 && currentVersionCode in disabledVersionCodes

    /** 下载直达：downloadUrl 优先，空则 latest.apkUrl。 */
    val effectiveDownloadUrl: String get() = downloadUrl.ifBlank { latest?.apkUrl ?: "" }
}

object RemoteConfigParser {
    /** 只接受 GitHub 官方域名，防止配置被指向任意下载源。 */
    private val allowedHosts = setOf(
        "github.com", "raw.githubusercontent.com",
        "objects.githubusercontent.com", "release-assets.githubusercontent.com",
    )

    fun isAllowedUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.length > 2048) return false
        if (trimmed.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return false
        if (!trimmed.startsWith("https://", ignoreCase = true)) return false
        val authority = trimmed.substring(8).substringBefore('/')
        if ('@' in authority || '%' in authority) return false
        val host = authority.substringBefore(':').lowercase().trimEnd('.')
        // 只允许默认 443：github.com:8443 之类非标端口一律拒绝。
        val port = authority.substringAfter(':', "")
        if (port.isNotEmpty() && port != "443") return false
        if (host !in allowedHosts) return false
        // 下载地址必须是 .apk 文件本身，不接受跳转页/目录。
        val path = trimmed.substring(8).substringAfter('/', "").substringBefore('?').substringBefore('#')
        return path.lowercase().endsWith(".apk")
    }

    /** 展示文本净化：去控制字符、限长；notes/killMessage 不在 checksum 内，靠此兜底。 */
    fun sanitizeDisplay(text: String, max: Int): String =
        text.filter { !it.isISOControl() || it == '\n' }.trim().take(max)

    /** 规范串：字段固定顺序拼接，checksum 对它计算。签名工具须用同一规则。 */
    fun canonical(
        configVersion: Long, issuedAt: Long, expiresAt: Long,
        enabled: Boolean, killMessage: String, minVersionCode: Int,
        latest: LatestRelease?,
        disabledVersionCodes: Collection<Int> = emptyList(),
        forceMessage: String = "",
        downloadUrl: String = "",
    ): String {
        val base = listOf(
        "yz-update-v1", configVersion.toString(), issuedAt.toString(),
        expiresAt.toString(), enabled.toString(), killMessage,
        minVersionCode.toString(),
        latest?.versionCode?.toString() ?: "",
        latest?.versionName ?: "", latest?.apkUrl ?: "",
        latest?.sha256 ?: "", latest?.force?.toString() ?: "",
        )
        // 新字段全空时与旧版规范串一致，旧配置 checksum 不失效；
        // 任一非空则追加段参与校验，防篡改关停名单/下载地址。
        val disabled = disabledVersionCodes.filter { it > 0 }.distinct().sorted()
        if (disabled.isEmpty() && forceMessage.isEmpty() && downloadUrl.isEmpty())
            return base.joinToString("|")
        return (base + listOf(
            "v2", disabled.joinToString(","), forceMessage, downloadUrl,
        )).joinToString("|")
    }

    fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /**
     * 解析并校验。任一校验失败返回 null（调用方按“无配置”处理，绝不拉闸）。
     * [lastSeenConfigVersion] 本地已见最大版本，小于它视为回滚重放，拒绝。
     */
    fun parse(jsonText: String, lastSeenConfigVersion: Long, nowSec: Long = 0): RemoteConfig? {
        if (jsonText.length > 1024 * 1024) return null
        val root = runCatching { JSONObject(jsonText) }.getOrNull() ?: return null
        // 类型必须严格：optBoolean 会把字符串 "yes" 读成 false，足以误拉闸。
        if (root.opt("schema") !is Number || root.optInt("schema", -1) != 1) return null
        if (root.opt("configVersion") !is Number) return null
        val configVersion = root.optLong("configVersion", -1)
        if (configVersion < 0 || configVersion < lastSeenConfigVersion) return null
        if (root.has("issuedAt") && root.opt("issuedAt") !is Number) return null
        if (root.has("expiresAt") && root.opt("expiresAt") !is Number) return null
        val issuedAt = root.optLong("issuedAt", 0)
        val expiresAt = root.optLong("expiresAt", 0)
        if (issuedAt < 0 || expiresAt < 0) return null
        // 签发时间远在未来（时钟/伪造）或有效期倒挂/超长，一律拒绝不拉闸。
        if (nowSec > 0 && issuedAt > nowSec + 7 * 24 * 3600) return null
        if (expiresAt in 1..issuedAt) return null
        if (issuedAt > 0 && expiresAt > issuedAt + 400L * 24 * 3600) return null
        if (root.opt("enabled") !is Boolean) return null
        val enabled = root.optBoolean("enabled", true)
        val rawKillMessage = root.optString("killMessage", "")
        val killMessage = sanitizeDisplay(rawKillMessage, 500)
        if (root.has("minVersionCode") && root.opt("minVersionCode") !is Number) return null
        val minVersionCode = root.optInt("minVersionCode", 0)
        if (minVersionCode < 0) return null
        // 按版本关停名单：类型严格，任一元素非正整数即整份配置拒绝（不误杀）。
        val disabledVersionCodes: Set<Int> = if (!root.has("disabledVersionCodes")) emptySet() else {
            val arr = root.optJSONArray("disabledVersionCodes") ?: return null
            if (arr.length() > 200) return null
            val set = mutableSetOf<Int>()
            for (i in 0 until arr.length()) {
                val v = arr.opt(i)
                if (v !is Number || v.toDouble() != v.toInt().toDouble() || v.toInt() <= 0) return null
                set += v.toInt()
            }
            set
        }
        if (root.has("forceMessage") && root.opt("forceMessage") !is String) return null
        val rawForceMessage = root.optString("forceMessage", "")
        val forceMessage = sanitizeDisplay(rawForceMessage, 500)
        if (root.has("downloadUrl") && root.opt("downloadUrl") !is String) return null
        val downloadUrl = root.optString("downloadUrl", "").trim()
        if (downloadUrl.isNotEmpty() && !isAllowedUrl(downloadUrl)) return null
        val latest = root.optJSONObject("latest")?.let { o ->
            val apkUrl = o.optString("apkUrl", "")
            if (!isAllowedUrl(apkUrl)) return null
            if (o.optInt("versionCode", 0) <= 0) return null
            val sha = o.optString("sha256", "")
            if (sha.isNotBlank() && !Regex("[0-9a-fA-F]{64}").matches(sha)) return null
            if (o.has("force") && o.opt("force") !is Boolean) return null
            val versionName = o.optString("versionName", "").trim()
            if (!Regex("[0-9]+(\\.[0-9]+){1,3}([-+][0-9A-Za-z.-]+)?").matches(versionName)) return null
            LatestRelease(
                versionCode = o.optInt("versionCode", 0),
                versionName = versionName,
                apkUrl = apkUrl,
                sha256 = sha,
                notes = sanitizeDisplay(o.optString("notes", ""), 2000),
                force = o.optBoolean("force", false),
                sizeBytes = o.optLong("sizeBytes", 0).coerceAtLeast(0),
                publishedAt = o.optLong("publishedAt", 0).coerceAtLeast(0),
            )
        }
        // minVersionCode 高于最新版会造成强制更新死循环（更完仍低于门槛）。
        if (latest != null && minVersionCode > latest.versionCode) return null
        val checksum = root.optString("checksum", "")
        if (checksum.isBlank()) return null
        val expect = sha256Hex(
            canonical(configVersion, issuedAt, expiresAt, enabled, rawKillMessage, minVersionCode, latest,
                disabledVersionCodes, rawForceMessage, downloadUrl)
        )
        if (!checksum.equals(expect, ignoreCase = true)) return null
        return RemoteConfig(configVersion, issuedAt, expiresAt, enabled, killMessage, minVersionCode, latest,
            disabledVersionCodes, forceMessage, downloadUrl)
    }
}

/** 当前版本相对远程配置的判定结果。 */
sealed interface UpdateDecision {
    data object Ok : UpdateDecision
    data class Killed(val message: String, val downloadUrl: String = "") : UpdateDecision
    data class UpdateAvailable(
        val latest: LatestRelease, val forced: Boolean,
        val forceMessage: String = "", val downloadUrl: String = "",
    ) : UpdateDecision
    /** 低于最低版但无 latest 可下：强制面板不可跳过，downloadUrl 可能为空。 */
    data class ForcedUpdate(val message: String, val downloadUrl: String) : UpdateDecision
}

object UpdateDecider {
    fun decide(config: RemoteConfig?, currentVersionCode: Int, nowSec: Long): UpdateDecision {
        if (config == null) return UpdateDecision.Ok
        // 过期配置不再拉闸、也不再强制，但仍可提示可选更新（与类注释一致）。
        val expired = config.isExpired(nowSec)
        if (!expired && config.shouldKill(nowSec)) {
            return UpdateDecision.Killed(
                config.killMessage.ifBlank { "映舟暂时停用维护，请稍后再试。" },
                config.effectiveDownloadUrl,
            )
        }
        if (config.isVersionDisabled(currentVersionCode, nowSec)) {
            return UpdateDecision.Killed(
                config.killMessage.ifBlank { "当前版本已停用，请更新到最新版本后继续使用。" },
                config.effectiveDownloadUrl,
            )
        }
        if (currentVersionCode <= 0) return UpdateDecision.Ok // 版本读不到时不误判
        val latest = config.latest
        if (latest == null || latest.versionCode <= currentVersionCode) {
            // 低于最低支持版但没有可下载的新版信息：仍弹强制面板，不放行旧版。
            if (!expired && config.minVersionCode > 0 && currentVersionCode < config.minVersionCode) {
                return UpdateDecision.ForcedUpdate(
                    config.forceMessage.ifBlank { "当前版本已停止支持，请更新后继续使用。" },
                    config.effectiveDownloadUrl,
                )
            }
            return UpdateDecision.Ok
        }
        val forced = !expired && (latest.force || currentVersionCode < config.minVersionCode)
        return UpdateDecision.UpdateAvailable(
            latest, forced,
            forceMessage = if (forced) config.forceMessage else "",
            downloadUrl = config.effectiveDownloadUrl,
        )
    }
}
