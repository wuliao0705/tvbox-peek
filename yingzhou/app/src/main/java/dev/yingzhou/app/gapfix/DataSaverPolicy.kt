package dev.yingzhou.app.gapfix

/**
 * 省流/省电策略（纯逻辑）。
 *
 * 背景：全 App 无 ConnectivityManager 计量网络判断、无省电模式判断。
 * 移动流量下预加载海报/下一集/弹幕、后台刷 EPG/TG 都会偷跑流量与电量。
 * 调用方把系统状态读出来传入，本对象统一回答各区块该收敛到什么程度，
 * 避免每个区块自己发明一套阈值。
 */
object DataSaverPolicy {

    data class Env(
        val metered: Boolean,          // 计量网络（移动数据/热点）
        val roaming: Boolean = false,  // 漫游
        val batterySaver: Boolean = false,
        val batteryPercent: Int = 100, // 0–100，未知传 100
        val charging: Boolean = false,
        val userDataSaver: Boolean = false, // App 内手动省流开关
    )

    enum class Level { FULL, SAVER, STRICT }

    data class Decisions(
        val level: Level,
        val prefetchPosters: Boolean,   // 预加载海报/封面
        val prefetchNextEpisode: Boolean,
        val prefetchChapters: Boolean,  // 阅读预取后续章
        val autoplayDrama: Boolean,     // 短剧自动连播预载
        val backgroundRefresh: Boolean, // EPG/TG/订阅后台刷新
        val imageQuality: ImageQuality,
        val danmaku: Boolean,
    )

    enum class ImageQuality { ORIGINAL, REDUCED, THUMB_ONLY }

    fun level(env: Env): Level = when {
        env.roaming -> Level.STRICT
        env.userDataSaver && env.metered -> Level.STRICT
        env.metered || env.userDataSaver -> Level.SAVER
        env.batterySaver && !env.charging -> Level.SAVER
        env.batteryPercent in 0..15 && !env.charging -> Level.SAVER
        else -> Level.FULL
    }

    fun decide(env: Env): Decisions = when (level(env)) {
        Level.FULL -> Decisions(
            Level.FULL, prefetchPosters = true, prefetchNextEpisode = true,
            prefetchChapters = true, autoplayDrama = true, backgroundRefresh = true,
            imageQuality = ImageQuality.ORIGINAL, danmaku = true,
        )
        Level.SAVER -> Decisions(
            Level.SAVER, prefetchPosters = false, prefetchNextEpisode = false,
            prefetchChapters = true, // 章节文本小，保留阅读流畅
            autoplayDrama = false, backgroundRefresh = false,
            imageQuality = ImageQuality.REDUCED, danmaku = true,
        )
        Level.STRICT -> Decisions(
            Level.STRICT, prefetchPosters = false, prefetchNextEpisode = false,
            prefetchChapters = false, autoplayDrama = false, backgroundRefresh = false,
            imageQuality = ImageQuality.THUMB_ONLY, danmaku = false,
        )
    }
}
