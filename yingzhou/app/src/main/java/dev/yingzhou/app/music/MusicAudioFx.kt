package dev.yingzhou.app.music

import kotlin.math.abs
import kotlin.math.roundToInt

// 作者：无聊
/**
 * 音乐音效纯逻辑：倍速档位（学 AntennaPod 的常用档）与均衡器下发换算。
 * 真正的 DSP 在 MusicPlayer 持有的系统 Equalizer，这里只产出可下发数值，
 * 全部可单测；设备不支持时 MusicPlayer 降级原声，不挡播放。
 */
object MusicSpeedRules {
    /** 倍速档位：只认这五档，滑杆/持久化脏值一律吸附回最近档。 */
    val SPEEDS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

    const val DEFAULT = 1.0f

    /** 吸附到最近档；NaN/无穷/非正回 1.0。等距取较低档（听感更稳）。 */
    fun normalize(speed: Float): Float {
        if (!speed.isFinite() || speed <= 0f) return DEFAULT
        return SPEEDS.minByOrNull { abs(it - speed) } ?: DEFAULT
    }

    fun isStep(speed: Float): Boolean = SPEEDS.any { it == speed }

    /** 芯片文案：0.75× / 1× / 1.25× / 1.5× / 2×（去尾零）。 */
    fun label(speed: Float): String {
        val s = normalize(speed)
        val text = if (s == s.toInt().toFloat()) s.toInt().toString()
        else s.toString().trimEnd('0').trimEnd('.')
        return "$text×"
    }
}

object MusicAudioFxRules {

    /**
     * 设备频段中心频率：系统 Equalizer.getCenterFreq 返回毫赫兹，
     * 换算成 Hz 喂 EqualizerPresetPolicy.resample；非正值剔除，
     * 但保持与设备段序的对应由调用方按下标处理（剔除只发生在
     * 设备返回异常值时，此时整表不可信，调用方应降级）。
     */
    fun centerFreqsHz(milliHz: List<Int>): List<Double> =
        milliHz.map { it / 1000.0 }

    fun freqsUsable(milliHz: List<Int>): Boolean =
        milliHz.isNotEmpty() && milliHz.all { it > 0 }

    /**
     * 增益 dB -> 系统 Equalizer.setBandLevel 的毫贝尔，并钳进设备
     * bandLevelRange（常见 ±1500mB）。范围异常（min>max）返回 0，
     * 宁可平直也不下发越界值让系统抛错。
     */
    fun gainDbToMillibel(db: Double, minMb: Int, maxMb: Int): Short {
        if (minMb > maxMb) return 0
        val mb = (EqualizerPresetPolicy.clampGain(db) * 100.0).roundToInt()
        return mb.coerceIn(minMb, maxMb).toShort()
    }

    /**
     * 音量合成：均衡器前级余量（<=0dB，防削波衰减）与睡眠渐弱
     * 因子乘法合成，互不覆盖。任一为满值时结果只由另一方决定；
     * 前级为正（不应发生）按 0 处理，绝不靠音量放大增益。
     * 结果钳 0..1，NaN 按满音量兜底（不静音误伤）。
     */
    fun composeVolume(preampDb: Double, sleepFactor: Float): Float {
        val preamp = if (preampDb.isFinite()) {
            EqualizerPresetPolicy.dbToLinear(preampDb.coerceAtMost(0.0))
        } else 1.0
        val sleep = if (sleepFactor.isFinite()) {
            sleepFactor.coerceIn(0f, 1f).toDouble()
        } else 1.0
        return (preamp * sleep).toFloat().coerceIn(0f, 1f)
    }
}
