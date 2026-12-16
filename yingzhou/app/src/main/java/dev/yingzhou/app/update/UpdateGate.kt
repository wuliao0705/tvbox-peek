package dev.yingzhou.app.update

import dev.yingzhou.app.data.stringBounded

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 更新/拉闸配置拉取与本地缓存。
 *
 * 拉取源（按序尝试，任一成功即用）：
 *  1. GitHub 仓库 update.json raw 直达（主源，改配置即推送仓库文件）
 *  2. GitHub Releases latest 的 update.json 资产（备用）
 *
 * 兜底链：网络失败 → 本地缓存（上次成功配置）→ 无配置默认放行。
 * 缓存只存配置 JSON 本身，不动任何用户数据。
 */
object UpdateGate {
    // 仓库：wuliao0705/tvbox-peek 的 yingzhou-build 分支 yingzhou/ 目录。
    // 发布新版时：把 APK 传 GitHub Releases，更新 update.json 的 latest.apkUrl 直达地址。
    private val configUrls = listOf(
        "https://raw.githubusercontent.com/wuliao0705/tvbox-peek/yingzhou-build/yingzhou/update.json",
        "https://github.com/wuliao0705/tvbox-peek/releases/latest/download/update.json",
    )

    private const val CACHE_FILE = "remote_update_config.json"
    private const val PREFS = "update_gate"
    private const val KEY_CONFIG_VERSION = "config_version"
    private const val KEY_LAST_CHECK = "last_check_ms"
    private const val KEY_DISMISSED = "dismissed_version_code"

    /** 自动检查节流：6 小时一次，避免每次启动都打网络。 */
    private const val CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L

    private val client: OkHttpClient by lazy {
        dev.yingzhou.app.net.SharedHttp.builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    fun currentVersionCode(context: Context): Int = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode.toInt()
        else @Suppress("DEPRECATION") info.versionCode
    }.getOrDefault(0)

    fun currentVersionName(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
    }.getOrDefault("")

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 本地缓存配置（可能为 null）。缓存损坏同样返回 null，不拉闸。 */
    fun cachedConfig(context: Context): RemoteConfig? {
        val file = File(context.filesDir, CACHE_FILE)
        if (!file.exists()) return null
        val text = runCatching { if (file.length() > 1024 * 1024) null else file.readText() }.getOrNull() ?: return null
        return RemoteConfigParser.parse(text, 0)
    }

    /**
     * 拉取最新配置。成功则写缓存并推进已见版本号；失败返回缓存。
     * [force] 手动检查时跳过节流。
     */
    suspend fun refresh(context: Context, force: Boolean = false): RemoteConfig? =
        withContext(Dispatchers.IO) {
            val p = prefs(context)
            val now = System.currentTimeMillis()
            if (!force && now - p.getLong(KEY_LAST_CHECK, 0) < CHECK_INTERVAL_MS) {
                return@withContext cachedConfig(context)
            }
            val lastSeen = p.getLong(KEY_CONFIG_VERSION, 0)
            for (url in configUrls) {
                val text = runCatching {
                    client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                        if (!resp.isSuccessful) null else resp.body.stringBounded(1024 * 1024)
                    }
                }.getOrNull() ?: continue
                val config = RemoteConfigParser.parse(text, lastSeen) ?: continue
                runCatching { File(context.filesDir, CACHE_FILE).writeText(text) }
                p.edit()
                    .putLong(KEY_CONFIG_VERSION, config.configVersion)
                    .putLong(KEY_LAST_CHECK, now)
                    .apply()
                return@withContext config
            }
            // 全部失败：记录尝试时间避免频繁重试，沿用缓存（不拉闸、不清数据）。
            p.edit().putLong(KEY_LAST_CHECK, now).apply()
            cachedConfig(context)
        }

    /** 可选更新被用户忽略的版本（强制更新不走此路）。 */
    fun dismissedVersionCode(context: Context): Int =
        prefs(context).getInt(KEY_DISMISSED, 0)

    fun dismiss(context: Context, versionCode: Int) {
        prefs(context).edit().putInt(KEY_DISMISSED, versionCode).apply()
    }

    /** 判定：拉闸 > 强制更新 > 可选更新（已忽略则不再弹）。 */
    fun decide(context: Context, config: RemoteConfig?): UpdateDecision {
        val decision = UpdateDecider.decide(
            config, currentVersionCode(context), System.currentTimeMillis() / 1000
        )
        if (decision is UpdateDecision.UpdateAvailable && !decision.forced &&
            decision.latest.versionCode <= dismissedVersionCode(context)
        ) return UpdateDecision.Ok
        return decision
    }
}
