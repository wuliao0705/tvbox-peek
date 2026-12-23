package dev.yingzhou.app.player

import dev.yingzhou.app.player.kernel.BufferPreset

/**
 * 优化56-路D：三内核缓冲的「字节上限」纯逻辑（可单测，不碰 Android）。
 *
 * 此前三内核都只有时长上限、没有字节上限：
 *  - Exo：DefaultLoadControl 开了 prioritizeTimeOverSizeThresholds，
 *    字节阈值被完全绕过，只按 minMs 时长攒。弱网档 min 20s 遇
 *    25Mbps 高码率源 = 约 62MB 堆内分配器分片（DefaultAllocator 的
 *    byte[] 在 Java 堆上），低堆机型直接 GC 抖动/OOM，表现为播放
 *    中一卡一卡甚至闪退。改双上限：时长（预设 min/max）与字节
 *    （本表 targetBufferBytes）谁先到谁停；起播门槛仍是 startMs
 *    时长（shouldStartPlayback 是「时长够或字节够」二选一，字节
 *    上限不会拖慢首帧）。低码率源字节上限对应的时长远超 maxMs，
 *    弱网攒时长能力不受影响；高码率源在字节上限处停，缓冲时长
 *    仍有十几秒量级（64MB / 25Mbps ≈ 20s）。
 *  - MPV：只设了 cache-secs，demuxer-max-bytes / max-back-bytes
 *    走 mpv 默认 150MiB + 50MiB，native 内存无界感拉满。按预设
 *    封顶到与 Exo 同量级，回退缓冲单独小档。
 *  - IJK：max-buffer-size 固定 15MB 不分预设/直播/低内存机。
 *    弱网档放大到 40MB（低码率弱网真需要攒），直播/低内存收紧。
 *
 * 低内存机（ActivityManager.isLowRamDevice）统一减半，与图片缓存、
 * 播放磁盘缓存的既有降档口径一致。
 */
object BufferMemoryRules {

    private const val MIB = 1024 * 1024

    /** Exo DefaultLoadControl 字节上限（targetBufferBytes）。 */
    fun exoTargetBufferBytes(preset: BufferPreset, live: Boolean, lowRam: Boolean): Int {
        val base = when {
            live -> 24 * MIB
            preset == BufferPreset.QUICK -> 32 * MIB
            preset == BufferPreset.BALANCED -> 48 * MIB
            else -> 64 * MIB // STABLE 弱网优先
        }
        return if (lowRam) base / 2 else base
    }

    /** MPV demuxer 前向缓存字节上限（demuxer-max-bytes），与 Exo 同表。 */
    fun mpvDemuxerMaxBytes(preset: BufferPreset, live: Boolean, lowRam: Boolean): Long =
        exoTargetBufferBytes(preset, live, lowRam).toLong()

    /**
     * MPV 回退缓存字节上限（demuxer-max-back-bytes，mpv 默认 50MiB）。
     * 回退只服务快退一步，8~16MiB 足够；直播追边缘不留回退（4MiB
     * 只兜 demuxer 内部重定位，不攒已播分片占内存）。
     */
    fun mpvDemuxerMaxBackBytes(preset: BufferPreset, live: Boolean, lowRam: Boolean): Long {
        val base = when {
            live -> 4L * MIB
            preset == BufferPreset.QUICK -> 8L * MIB
            preset == BufferPreset.BALANCED -> 12L * MIB
            else -> 16L * MIB
        }
        return if (lowRam) base / 2 else base
    }

    /** MPV demuxer 预读秒数：与 cache-secs 对齐收敛，QUICK 不再预读 10s。 */
    fun mpvReadaheadSecs(preset: BufferPreset, live: Boolean): Int = when {
        live -> 15
        preset == BufferPreset.QUICK -> 5
        preset == BufferPreset.BALANCED -> 10
        else -> 15
    }

    /** IJK packet 队列字节上限（max-buffer-size）。 */
    fun ijkMaxBufferBytes(preset: BufferPreset, live: Boolean, lowRam: Boolean): Int {
        val base = when {
            live -> 10 * MIB
            preset == BufferPreset.QUICK -> 15 * MIB
            preset == BufferPreset.BALANCED -> 25 * MIB
            else -> 40 * MIB
        }
        return if (lowRam) base / 2 else base
    }

    /**
     * 字节上限折算的缓冲时长（毫秒）：验收口径——任何预设在
     * 25Mbps 高码率下字节上限对应的时长不得低于 rebuffer 门槛的
     * 数倍，否则高码率源会反复卡。单测锁定。
     */
    fun bufferedMsAtBitrate(bytes: Long, bitrateBps: Long): Long =
        if (bitrateBps <= 0) 0 else bytes * 8_000L / bitrateBps
}

/**
 * 系统内存紧张通知（onTrimMemory）的回收分级纯逻辑。
 *
 * 此前 YingzhouApp.onTrimMemory 只回收 Coil 海报缓存，阅读图片
 * 内存层（位图 28MB + 原始字节 12MB）、列表/详情短缓存、取址
 * 短缓存、文件夹页缓存全都留着，系统喊紧张时进程仍被杀、回
 * 前台整页重建。分级：
 *  - UI_HIDDEN(20)：只是切后台，不回收（回前台还要用，回收了
 *    反而全量重拉）；Coil 自身的 trimMemory 仍按原口径走。
 *  - RUNNING_LOW(10) 及以上的前台紧张、BACKGROUND(40) 以上：
 *    LIGHT——清可重建的短缓存（列表/详情/取址/文件夹页）。
 *  - RUNNING_CRITICAL(15)、MODERATE(60)、COMPLETE(80)：FULL——
 *    再加阅读图片内存层（只清内存层，磁盘层保留，回阅读页
 *    从磁盘命中不重下）。
 * 等级数值与 ComponentCallbacks2 常量一致，纯逻辑不引 Android。
 */
object MemoryTrimRules {

    enum class Action { NONE, LIGHT, FULL }

    // ComponentCallbacks2 等级值（写死数值保持纯逻辑可单测）。
    const val RUNNING_MODERATE = 5
    const val RUNNING_LOW = 10
    const val RUNNING_CRITICAL = 15
    const val UI_HIDDEN = 20
    const val BACKGROUND = 40
    const val MODERATE = 60
    const val COMPLETE = 80

    fun action(level: Int): Action = when {
        level == UI_HIDDEN -> Action.NONE
        level >= MODERATE || level == RUNNING_CRITICAL -> Action.FULL
        level >= BACKGROUND || level >= RUNNING_LOW -> Action.LIGHT
        else -> Action.NONE // RUNNING_MODERATE 等轻度通知不回收
    }
}
