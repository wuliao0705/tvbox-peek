package dev.yingzhou.app.music

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow

/**
 * 均衡器预设纯逻辑：频段增益钳制、不同频段数之间重采样、前级余量防削波。
 * 思路参考 PixelPlayer / aurora 的公开预设概念，只借鉴口径，不复制代码。
 * 实际 DSP 仍归播放内核，这里只产出可下发的增益表。
 */
object EqualizerPresetPolicy {

    const val MIN_GAIN_DB = -12.0
    const val MAX_GAIN_DB = 12.0
    /** 前级余量上限，避免整体过衰减。 */
    const val MAX_PREAMP_CUT_DB = -12.0

    data class Preset(
        val name: String,
        /** 频段中心频率 Hz，升序。 */
        val centerFreqsHz: List<Double>,
        val gainsDb: List<Double>,
    )

    data class Applied(
        val gainsDb: List<Double>,
        /** 应下发的前级增益（<=0），抵消正增益峰值防削波。 */
        val preampDb: Double,
    )

    fun clampGain(db: Double): Double =
        if (db.isNaN() || db.isInfinite()) 0.0 else db.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)

    /** 规范化：频率与增益长度对齐、频率去重升序、增益钳制；空预设返回平直。 */
    fun normalize(p: Preset): Preset {
        val pairs = p.centerFreqsHz.zip(p.gainsDb)
            .filter { it.first > 0 && it.first.isFinite() }
            .sortedBy { it.first }
            .distinctBy { it.first }
        if (pairs.isEmpty()) return Preset(p.name, emptyList(), emptyList())
        return Preset(p.name, pairs.map { it.first }, pairs.map { clampGain(it.second) })
    }

    /**
     * 把预设映射到设备实际频段：按对数频率线性插值，端点外取端点值。
     * 设备频段为空或预设为空时返回等长 0 增益（平直），不报错。
     */
    fun resample(presetRaw: Preset, deviceFreqsHz: List<Double>): List<Double> {
        if (deviceFreqsHz.isEmpty()) return emptyList()
        val preset = normalize(presetRaw)
        if (preset.centerFreqsHz.isEmpty()) return List(deviceFreqsHz.size) { 0.0 }
        return deviceFreqsHz.map { f ->
            when {
                !f.isFinite() || f <= preset.centerFreqsHz.first() -> preset.gainsDb.first()
                f >= preset.centerFreqsHz.last() -> preset.gainsDb.last()
                else -> {
                    val i = preset.centerFreqsHz.indexOfFirst { it >= f }
                    val f0 = preset.centerFreqsHz[i - 1]; val f1 = preset.centerFreqsHz[i]
                    val g0 = preset.gainsDb[i - 1]; val g1 = preset.gainsDb[i]
                    val t = (log10(f) - log10(f0)) / (log10(f1) - log10(f0))
                    clampGain(g0 + (g1 - g0) * t)
                }
            }
        }
    }

    /** 下发前计算前级余量：最大正增益多少就衰减多少（封顶），全负增益不衰减。 */
    fun apply(preset: Preset, deviceFreqsHz: List<Double>): Applied {
        val gains = resample(preset, deviceFreqsHz)
        val peak = gains.maxOrNull() ?: 0.0
        val preamp = if (peak > 0) (-peak).coerceAtLeast(MAX_PREAMP_CUT_DB) else 0.0
        return Applied(gains, preamp)
    }

    /** 用户微调单段后是否仍算该预设（容差内算，超差视为自定义）。 */
    fun isStillPreset(preset: Preset, deviceFreqsHz: List<Double>, currentDb: List<Double>): Boolean {
        val expected = resample(preset, deviceFreqsHz)
        if (expected.size != currentDb.size) return false
        return expected.zip(currentDb).all { (e, c) -> abs(e - clampGain(c)) <= 0.5 }
    }

    /** dB 转线性倍数，供内核不支持 dB 时换算。 */
    fun dbToLinear(db: Double): Double = 10.0.pow(clampGain(db) / 20.0)

    // ---- 预设目录（学 Auxio/Gramophone/OuterTune 的常用档位口径，
    // 增益为独立拟定的温和曲线，峰值 <=6dB，前级余量自动抵消防削波）。
    // 中心频率取 Android 系统均衡器常见五段，设备段数不同靠 resample
    // 按对数频率插值映射，不要求设备恰好五段。 ----
    private val BANDS_HZ = listOf(60.0, 230.0, 910.0, 3600.0, 14000.0)

    const val DEFAULT_NAME = "平直"

    val PRESETS: List<Preset> = listOf(
        Preset(DEFAULT_NAME, BANDS_HZ, listOf(0.0, 0.0, 0.0, 0.0, 0.0)),
        Preset("低音", BANDS_HZ, listOf(6.0, 4.0, 1.0, 0.0, 0.0)),
        Preset("人声", BANDS_HZ, listOf(-2.0, 0.0, 4.0, 4.0, 1.0)),
        Preset("高音", BANDS_HZ, listOf(0.0, 0.0, 1.0, 4.0, 6.0)),
        Preset("流行", BANDS_HZ, listOf(-1.0, 2.0, 4.0, 2.0, -1.0)),
        Preset("摇滚", BANDS_HZ, listOf(5.0, 3.0, -1.0, 2.0, 5.0)),
        Preset("爵士", BANDS_HZ, listOf(4.0, 2.0, -2.0, 2.0, 4.0)),
        Preset("古典", BANDS_HZ, listOf(4.0, 2.0, -1.0, 2.0, 3.0)),
        Preset("电子", BANDS_HZ, listOf(6.0, 4.0, 0.0, 2.0, 5.0)),
        Preset("原声", BANDS_HZ, listOf(3.0, 2.0, 1.0, 2.0, 3.0)),
    )

    /** 按名取预设；未知/空名返回 null，调用方回退平直不报错。 */
    fun byName(name: String?): Preset? =
        PRESETS.firstOrNull { it.name == name?.trim() }

    fun isFlat(preset: Preset): Boolean =
        normalize(preset).gainsDb.all { it == 0.0 }
}
