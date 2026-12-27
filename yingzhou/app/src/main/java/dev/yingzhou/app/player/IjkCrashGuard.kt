package dev.yingzhou.app.player

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Process
import dev.yingzhou.app.BuildConfig
import java.util.UUID

/**
 * 原生内核崩溃隔离（真机 0.16.43：IJK 播放交接后 reason=5 原生崩溃）。
 *
 * IJK / MPV 都是进程内 native（FFmpeg/libmpv），SIGSEGV/SIGBUS 时
 * Java try/catch、onError、看门狗都接不住；能做的是崩溃前同步落
 * 一个「该核正在跑」标记，下次进程启动时结合系统退出记录判定：
 * 上次确因原生崩溃死在该核播放中，就降档隔离——硬解崩过先强制
 * 软解，软解也崩过则整核隔离走其他内核，不让用户每次点同一集
 * 都闪退。两核各用独立 prefs 互不串账；隔离随版本更新解除，
 * 或 7 天后自动过期重试；用户主动杀进程/系统低内存回收不误判
 * （有退出记录时）。Exo 走系统 MediaCodec，不套本隔离。
 */
object NativeCrashGuardRules {
    const val LEVEL_NONE = 0
    /** 硬解崩过：IJK 仍可用，但强制关 MediaCodec 走软解。 */
    const val LEVEL_HARDWARE_QUARANTINE = 1
    /** 软解也崩过：整核隔离，回退链/自动选核不再选 IJK。 */
    const val LEVEL_KERNEL_QUARANTINE = 2

    const val QUARANTINE_TTL_MS = 7L * 24 * 60 * 60 * 1000

    // ApplicationExitInfo reason/status 口径（数值写死保持纯逻辑可单测）。
    const val EXIT_REASON_SIGNALED = 2
    const val EXIT_REASON_CRASH_NATIVE = 5
    private val FATAL_SIGNALS = setOf(4, 6, 7, 8, 11) // SIGILL/SIGABRT/SIGBUS/SIGFPE/SIGSEGV

    /** 系统退出记录是否确证原生崩溃；无记录（null）时由调用方保守处置。 */
    fun isNativeCrashExit(reason: Int?, status: Int?): Boolean = when (reason) {
        EXIT_REASON_CRASH_NATIVE -> true
        EXIT_REASON_SIGNALED -> status in FATAL_SIGNALS
        else -> false
    }

    /** 上次死在 IJK 播放中应升到的隔离等级：硬解崩降软解，软解崩整核隔离。 */
    fun promotedLevel(currentLevel: Int, crashedHardwareDecoding: Boolean): Int =
        maxOf(currentLevel,
            if (crashedHardwareDecoding) LEVEL_HARDWARE_QUARANTINE
            else LEVEL_KERNEL_QUARANTINE)

    /** 当前生效等级：换版本或过期自动解除，不把旧版的锅带到新版。 */
    fun effectiveLevel(level: Int, quarantineVersion: Int, quarantineAtMs: Long,
        currentVersion: Int, nowMs: Long): Int = when {
        level <= LEVEL_NONE -> LEVEL_NONE
        quarantineVersion != currentVersion -> LEVEL_NONE
        quarantineAtMs > 0 && nowMs - quarantineAtMs > QUARANTINE_TTL_MS -> LEVEL_NONE
        else -> level.coerceAtMost(LEVEL_KERNEL_QUARANTINE)
    }

    fun allowsHardware(level: Int): Boolean = level < LEVEL_HARDWARE_QUARANTINE
    fun kernelQuarantined(level: Int): Boolean = level >= LEVEL_KERNEL_QUARANTINE
}

/** 旧名别名：IJK 侧既有调用/单测不改名，规则单源在 NativeCrashGuardRules。 */
typealias IjkCrashGuardRules = NativeCrashGuardRules

/**
 * 标记存储。beginAttempt 必须在 prepareAsync 之前同步 commit：
 * 原生崩溃没有 Java 回调，异步落盘来不及。clearAttempt 只清
 * 自己那次 attempt 的标记——换核回滚时旧实例 release 发生在
 * 新实例已 begin 之后，误清会把新集的崩溃证据抹掉。
 */
open class NativeCrashGuard(context: Context, private val prefsName: String) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    /** 当前生效隔离等级（首次读取时结算上次进程的残留标记）。 */
    fun level(): Int = synchronized(lock) {
        val now0 = System.currentTimeMillis()
        cachedLevels[prefsName]?.let { (level, atMs) ->
            if (now0 - atMs < 60_000) return level
        }
        resolvePreviousAttemptLocked()
        val now = System.currentTimeMillis()
        val stored = prefs.getInt(KEY_LEVEL, NativeCrashGuardRules.LEVEL_NONE)
        val effective = NativeCrashGuardRules.effectiveLevel(
            stored,
            prefs.getInt(KEY_LEVEL_VERSION, -1),
            prefs.getLong(KEY_LEVEL_AT, 0L),
            BuildConfig.VERSION_CODE,
            now,
        )
        if (effective != stored) {
            prefs.edit().remove(KEY_LEVEL).remove(KEY_LEVEL_VERSION)
                .remove(KEY_LEVEL_AT).commit()
        }
        cachedLevels[prefsName] = effective to now
        effective
    }

    fun allowsHardware(): Boolean = NativeCrashGuardRules.allowsHardware(level())
    fun kernelQuarantined(): Boolean = NativeCrashGuardRules.kernelQuarantined(level())

    /**
     * 记录一次 IJK 播放尝试（prepare 前调用）。整核隔离时返回 null，
     * 调用方不得再碰 native，直接转内核类错误进回退链。
     */
    fun beginAttempt(hardwareDecoding: Boolean): String? = synchronized(lock) {
        if (kernelQuarantined()) return null
        val attemptId = UUID.randomUUID().toString()
        prefs.edit()
            .putString(KEY_ACTIVE_TOKEN, processToken)
            .putString(KEY_ACTIVE_ATTEMPT, attemptId)
            .putBoolean(KEY_ACTIVE_HARDWARE, hardwareDecoding)
            .putInt(KEY_ACTIVE_VERSION, BuildConfig.VERSION_CODE)
            .putInt(KEY_ACTIVE_PID, Process.myPid())
            .putLong(KEY_ACTIVE_STARTED, System.currentTimeMillis())
            .commit()
        attemptId
    }

    /**
     * 构造期标记（loadLibrary/构造 native 实例之前调用）：构造崩溃
     * 此前无标记，整核隔离也拦不住设置页/回退链反复探测加载，
     * 每次点开都闪退。同进程已有活跃尝试时返回 null 不覆盖
     * （旧实例还在播，它的标记继续作证）；整核隔离同样返回 null，
     * 调用方先查 kernelQuarantined 区分。构造成功后 clearAttempt。
     */
    fun beginAttemptIfIdle(hardwareDecoding: Boolean): String? = synchronized(lock) {
        if (kernelQuarantined()) return null
        if (prefs.getString(KEY_ACTIVE_TOKEN, null) == processToken) return null
        beginAttempt(hardwareDecoding)
    }

    /** 干净收尾（stop/release/reset/播完）后清自己的标记。 */
    fun clearAttempt(attemptId: String?) {
        if (attemptId.isNullOrBlank()) return
        synchronized(lock) {
            if (prefs.getString(KEY_ACTIVE_ATTEMPT, null) != attemptId) return
            prefs.edit()
                .remove(KEY_ACTIVE_TOKEN).remove(KEY_ACTIVE_ATTEMPT)
                .remove(KEY_ACTIVE_HARDWARE).remove(KEY_ACTIVE_VERSION)
                .remove(KEY_ACTIVE_PID).remove(KEY_ACTIVE_STARTED)
                .commit()
        }
    }

    /**
     * 结算上次进程残留的 active 标记：同进程标记是正在跑的尝试，
     * 不动；异进程标记说明上次进程死在 IJK 播放中，结合系统退出
     * 记录判定是否原生崩溃。无退出记录（低版本系统/记录被清）时
     * 保守按崩溃处置——降档代价远小于反复闪退。
     */
    private fun resolvePreviousAttemptLocked() {
        val token = prefs.getString(KEY_ACTIVE_TOKEN, null) ?: return
        if (token == processToken) return
        val version = prefs.getInt(KEY_ACTIVE_VERSION, -1)
        val hardware = prefs.getBoolean(KEY_ACTIVE_HARDWARE, true)
        val pid = prefs.getInt(KEY_ACTIVE_PID, 0)
        // 标记属于仍活着的兄弟进程（主进程播放中，:catnode/阅读
        // 子进程读到 level）：那是正在跑的尝试，不是上次崩溃，
        // 结算会误隔离并抹掉主进程的崩溃证据。
        if (pid > 0 && pid != Process.myPid() && isOwnProcessAlive(pid)) return
        val started = prefs.getLong(KEY_ACTIVE_STARTED, 0L)
        val editor = prefs.edit()
            .remove(KEY_ACTIVE_TOKEN).remove(KEY_ACTIVE_ATTEMPT)
            .remove(KEY_ACTIVE_HARDWARE).remove(KEY_ACTIVE_VERSION)
            .remove(KEY_ACTIVE_PID).remove(KEY_ACTIVE_STARTED)
        if (version == BuildConfig.VERSION_CODE) {
            val exit = previousExit(pid, started)
            val nativeCrash = exit == null ||
                NativeCrashGuardRules.isNativeCrashExit(exit.first, exit.second)
            if (nativeCrash) {
                val now = System.currentTimeMillis()
                val current = NativeCrashGuardRules.effectiveLevel(
                    prefs.getInt(KEY_LEVEL, NativeCrashGuardRules.LEVEL_NONE),
                    prefs.getInt(KEY_LEVEL_VERSION, -1),
                    prefs.getLong(KEY_LEVEL_AT, 0L),
                    BuildConfig.VERSION_CODE, now)
                val promoted = NativeCrashGuardRules.promotedLevel(current, hardware)
                editor.putInt(KEY_LEVEL, promoted)
                    .putInt(KEY_LEVEL_VERSION, BuildConfig.VERSION_CODE)
                    .putLong(KEY_LEVEL_AT, now)
            }
        }
        editor.commit()
    }

    private fun isOwnProcessAlive(pid: Int): Boolean = runCatching {
        val manager = appContext.getSystemService(ActivityManager::class.java)
        manager.runningAppProcesses?.any { it.pid == pid } == true
    }.getOrDefault(false)

    /** 上次进程的系统退出 (reason, status)；查不到返回 null。 */
    private fun previousExit(pid: Int, startedMs: Long): Pair<Int, Int>? {
        if (Build.VERSION.SDK_INT < 30 || pid <= 0) return null
        return runCatching {
            val manager = appContext.getSystemService(ActivityManager::class.java)
            manager.getHistoricalProcessExitReasons(appContext.packageName, pid, 10)
                .filter { it.processName == appContext.packageName && it.pid == pid &&
                    it.timestamp >= startedMs - 1_000 }
                .minByOrNull { it.timestamp }
                ?.let { it.reason to it.status }
        }.getOrNull()
    }

    private companion object {
        const val KEY_LEVEL = "level"
        const val KEY_LEVEL_VERSION = "level-version"
        const val KEY_LEVEL_AT = "level-at"
        const val KEY_ACTIVE_TOKEN = "active-token"
        const val KEY_ACTIVE_ATTEMPT = "active-attempt"
        const val KEY_ACTIVE_HARDWARE = "active-hardware"
        const val KEY_ACTIVE_VERSION = "active-version"
        const val KEY_ACTIVE_PID = "active-pid"
        const val KEY_ACTIVE_STARTED = "active-started"

        /** 本进程令牌：标记令牌与之不同即上次进程残留。 */
        val processToken: String = UUID.randomUUID().toString()
        val lock = Any()
        /** 按 prefs 分开缓存：IJK/MPV 等级不同，共享缓存会串账。 */
        private val cachedLevels = mutableMapOf<String, Pair<Int, Long>>()
    }
}

/** IJK 崩溃隔离（prefs 名与历史落盘一致，升级不丢隔离状态）。 */
class IjkCrashGuard(context: Context) : NativeCrashGuard(context, "ijk-crash-guard")

/** MPV 崩溃隔离：硬解（mediacodec-copy）崩过强制软解，软解崩过整核隔离。 */
class MpvCrashGuard(context: Context) : NativeCrashGuard(context, "mpv-crash-guard")
