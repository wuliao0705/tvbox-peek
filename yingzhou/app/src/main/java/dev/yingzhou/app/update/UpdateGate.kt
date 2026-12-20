package dev.yingzhou.app.update

import dev.yingzhou.app.data.stringBounded

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit
import dev.yingzhou.app.data.getIntSafe
import dev.yingzhou.app.data.getLongSafe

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
    // 公开仓 wuliao0705/wuliao 的 yingzhou/ 目录（只放 update.json 与 APK Release；源码仓私有，raw 未登录 404 拉不到）。
    // 发布新版时：把 APK 传 GitHub Releases，更新 update.json 的 latest.apkUrl 直达地址。
    private val configUrls = listOf(
        "https://raw.githubusercontent.com/wuliao0705/wuliao/main/yingzhou/update.json",
        "https://github.com/wuliao0705/wuliao/releases/latest/download/update.json",
    )

    private const val CACHE_FILE = "remote_update_config.json"
    private const val PREFS = "update_gate"
    private const val KEY_CONFIG_VERSION = "config_version"
    private const val KEY_LAST_CHECK = "last_check_ms"
    private const val KEY_DISMISSED = "dismissed_version_code"
    private const val KEY_SNOOZE_UNTIL = "snooze_until_ms"
    private const val KEY_SNOOZE_VERSION = "snooze_version_code"

    /** 自动检查节流：30 分钟一次（启动/回前台触发，关停尽快生效），避免每次启动都打网络。 */
    private const val CHECK_INTERVAL_MS = 30 * 60 * 1000L

    private val client: OkHttpClient by lazy {
        dev.yingzhou.app.net.SharedHttp.builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    fun currentVersionCode(context: Context): Int = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
            else @Suppress("DEPRECATION") info.versionCode.toLong()
        raw.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
    }.getOrDefault(0)

    fun currentVersionName(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
    }.getOrDefault("")

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // 偏好类型损坏（恢复数据/旧版）时 getLong/getInt 会抛 ClassCast，启动路径不能崩。
    private fun safeLong(context: Context, key: String): Long =
        runCatching { prefs(context).getLongSafe(key, 0) }.getOrDefault(0)
    private fun safeInt(context: Context, key: String): Int =
        runCatching { prefs(context).getIntSafe(key, 0) }.getOrDefault(0)

    fun lastCheckMs(context: Context): Long = safeLong(context, KEY_LAST_CHECK)
    fun seenConfigVersion(context: Context): Long = safeLong(context, KEY_CONFIG_VERSION)

    // 启动预载的缓存配置快照：UpdateGateHost 首帧组合里调 cachedConfig，
    // 此前在主线程读文件+解析 JSON。Application 阶段后台 preloadCached
    // 先读好，首帧只做一次 stat 校验（mtime+长度）即命中内存；
    // refresh 写盘后 mtime 变化，下次调用自动重读，不会吃到旧配置。
    private class Preloaded(val modified: Long, val length: Long, val config: RemoteConfig?)
    @Volatile private var preloaded: Preloaded? = null

    /** 后台预载本地缓存配置（Application 启动线程调用，只读不写）。 */
    fun preloadCached(context: Context) {
        runCatching { cachedConfig(context) }
    }

    /** 本地缓存配置（可能为 null）。缓存损坏同样返回 null，不拉闸。 */
    fun cachedConfig(context: Context): RemoteConfig? {
        val file = File(context.filesDir, CACHE_FILE)
        if (!file.exists()) {
            preloaded = null
            return null
        }
        val modified = file.lastModified()
        val length = file.length()
        preloaded?.let { if (it.modified == modified && it.length == length) return it.config }
        val text = runCatching { if (length > 1024 * 1024) null else file.readText() }.getOrNull()
        // 缓存同样防回滚：低于已见 configVersion 的旧缓存不生效。
        val config = text?.let {
            RemoteConfigParser.parse(it, seenConfigVersion(context),
                System.currentTimeMillis() / 1000)
        }
        preloaded = Preloaded(modified, length, config)
        return config
    }

    /**
     * 拉取最新配置。成功则写缓存并推进已见版本号；失败返回缓存。
     * [force] 手动检查时跳过节流。
     */
    /** 刷新结果区分联网成功/节流缓存/联网失败回缓存，手动检查不把缓存误报「已是最新」。 */
    sealed interface RefreshResult {
        val config: RemoteConfig?
        data class Network(override val config: RemoteConfig) : RefreshResult
        data class ThrottledCache(override val config: RemoteConfig?) : RefreshResult
        data class NetworkFailedCache(override val config: RemoteConfig?) : RefreshResult
    }

    private val refreshMutex = Mutex()

    suspend fun refresh(context: Context, force: Boolean = false): RemoteConfig? =
        refreshDetailed(context, force).config

    suspend fun refreshDetailed(context: Context, force: Boolean = false): RefreshResult =
        // 进程级互斥：并发刷新串行提交，旧结果不覆盖新结果。
        refreshMutex.withLock {
            withContext(Dispatchers.IO) {
                val p = prefs(context)
                val now = System.currentTimeMillis()
                val lastCheck = safeLong(context, KEY_LAST_CHECK)
                // 系统时钟被拨回未来时 lastCheck>now，旧逻辑会永久节流；视为到期。
                if (!force && lastCheck in 1..now && now - lastCheck < CHECK_INTERVAL_MS) {
                    return@withContext RefreshResult.ThrottledCache(cachedConfig(context))
                }
                val lastSeen = safeLong(context, KEY_CONFIG_VERSION)
                for (url in configUrls) {
                    val text = runCatching {
                        client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                            if (!resp.isSuccessful) null else resp.body.stringBounded(1024 * 1024)
                        }
                    }.getOrNull() ?: continue
                    val config = RemoteConfigParser.parse(text, lastSeen, now / 1000) ?: continue
                    // AtomicFile 原子提交缓存；写成功后才推进已见版本，失败保留旧文件与旧版本。
                    val written = runCatching {
                        val atomic = android.util.AtomicFile(File(context.filesDir, CACHE_FILE))
                        val out = atomic.startWrite()
                        try { out.write(text.toByteArray(Charsets.UTF_8)); atomic.finishWrite(out) }
                        catch (e: Exception) { atomic.failWrite(out); throw e }
                    }.isSuccess
                    if (written) p.edit()
                        .putLong(KEY_CONFIG_VERSION, config.configVersion)
                        .putLong(KEY_LAST_CHECK, now).apply()
                    else p.edit().putLong(KEY_LAST_CHECK, now).apply()
                    return@withContext RefreshResult.Network(config)
                }
                // 联网失败只退避 10 分钟再自动重试，不把一次断网变成 6 小时不查
                // （拉闸恢复/新版提示都会被拖住）。
                p.edit().putLong(KEY_LAST_CHECK,
                    now - CHECK_INTERVAL_MS + 10 * 60 * 1000L).apply()
                RefreshResult.NetworkFailedCache(cachedConfig(context))
            }
        }

    /** 可选更新被用户忽略的版本（强制更新不走此路）。 */
    fun dismissedVersionCode(context: Context): Int = safeInt(context, KEY_DISMISSED)

    fun dismiss(context: Context, versionCode: Int) {
        if (versionCode <= 0) return
        // 只进不退：忽略新版后不被旧值覆盖而重复弹窗。
        if (versionCode > dismissedVersionCode(context))
            prefs(context).edit().putInt(KEY_DISMISSED, versionCode).apply()
    }

    /** 「以后再说」= 24 小时内不再弹同一版本，区别于永久跳过。 */
    fun snooze(context: Context, versionCode: Int) {
        if (versionCode <= 0) return
        prefs(context).edit()
            .putInt(KEY_SNOOZE_VERSION, versionCode)
            .putLong(KEY_SNOOZE_UNTIL, System.currentTimeMillis() + 24 * 60 * 60 * 1000L)
            .apply()
    }

    fun isSnoozed(context: Context, versionCode: Int): Boolean =
        safeInt(context, KEY_SNOOZE_VERSION) == versionCode &&
            System.currentTimeMillis() < safeLong(context, KEY_SNOOZE_UNTIL)

    /** 判定：拉闸 > 强制更新 > 可选更新（已忽略则不再弹）。 */
    fun decide(context: Context, config: RemoteConfig?): UpdateDecision {
        val decision = UpdateDecider.decide(
            config, currentVersionCode(context), System.currentTimeMillis() / 1000
        )
        if (decision is UpdateDecision.UpdateAvailable && !decision.forced &&
            (decision.latest.versionCode <= dismissedVersionCode(context) ||
                isSnoozed(context, decision.latest.versionCode))
        ) return UpdateDecision.Ok
        return decision
    }
}
