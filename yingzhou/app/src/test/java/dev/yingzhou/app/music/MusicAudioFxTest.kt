package dev.yingzhou.app.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 均衡器预设目录/下发换算 + 倍速档位 + 音量合成（纯逻辑）。 */
class MusicAudioFxTest {

    @Test fun presetCatalogHasFlatDefaultAndUniqueNames() {
        val names = EqualizerPresetPolicy.PRESETS.map { it.name }
        assertEquals(names.size, names.distinct().size)
        assertEquals(EqualizerPresetPolicy.DEFAULT_NAME, names.first())
        assertTrue(EqualizerPresetPolicy.isFlat(
            EqualizerPresetPolicy.byName(EqualizerPresetPolicy.DEFAULT_NAME)!!))
        // 峰值温和：任一预设正增益不超过 6dB，前级衰减不至于太闷。
        EqualizerPresetPolicy.PRESETS.forEach { preset ->
            assertTrue(preset.gainsDb.all { it in -12.0..6.0 })
            assertEquals(preset.centerFreqsHz.size, preset.gainsDb.size)
        }
    }

    @Test fun byNameRejectsUnknown() {
        assertNull(EqualizerPresetPolicy.byName(null))
        assertNull(EqualizerPresetPolicy.byName(""))
        assertNull(EqualizerPresetPolicy.byName("不存在的预设"))
        assertEquals("低音", EqualizerPresetPolicy.byName(" 低音 ")?.name)
    }

    @Test fun presetMapsOntoDeviceBandsWithPreamp() {
        val bass = EqualizerPresetPolicy.byName("低音")!!
        // 设备恰好五段（系统常见 60/230/910/3600/14000Hz）。
        val five = EqualizerPresetPolicy.apply(
            bass, listOf(60.0, 230.0, 910.0, 3600.0, 14000.0))
        assertEquals(listOf(6.0, 4.0, 1.0, 0.0, 0.0), five.gainsDb)
        // 前级抵消峰值 6dB 防削波。
        assertEquals(-6.0, five.preampDb, 0.001)
        // 设备十段：插值后长度跟随设备，低频端仍为峰值附近。
        val ten = EqualizerPresetPolicy.apply(bass,
            listOf(31.0, 62.0, 125.0, 250.0, 500.0, 1000.0,
                2000.0, 4000.0, 8000.0, 16000.0))
        assertEquals(10, ten.gainsDb.size)
        assertEquals(6.0, ten.gainsDb.first(), 0.001)
        assertTrue(ten.gainsDb.last() <= 0.5)
        assertEquals(-ten.gainsDb.max(), ten.preampDb, 0.001)
        // 平直预设不衰减前级。
        val flat = EqualizerPresetPolicy.apply(
            EqualizerPresetPolicy.PRESETS.first(), listOf(60.0, 1000.0))
        assertEquals(0.0, flat.preampDb, 0.001)
    }

    @Test fun millibelConversionClampsToDeviceRange() {
        assertEquals(600, MusicAudioFxRules
            .gainDbToMillibel(6.0, -1500, 1500).toInt())
        assertEquals(-200, MusicAudioFxRules
            .gainDbToMillibel(-2.0, -1500, 1500).toInt())
        // 设备范围更窄时钳进范围，不下发越界值。
        assertEquals(1000, MusicAudioFxRules
            .gainDbToMillibel(12.0, -1000, 1000).toInt())
        assertEquals(-1000, MusicAudioFxRules
            .gainDbToMillibel(-12.0, -1000, 1000).toInt())
        // 范围异常宁可平直。
        assertEquals(0, MusicAudioFxRules
            .gainDbToMillibel(6.0, 1500, -1500).toInt())
        // NaN 增益按 0。
        assertEquals(0, MusicAudioFxRules
            .gainDbToMillibel(Double.NaN, -1500, 1500).toInt())
    }

    @Test fun centerFreqConversionAndUsability() {
        assertEquals(listOf(60.0, 910.0, 14000.0),
            MusicAudioFxRules.centerFreqsHz(listOf(60_000, 910_000, 14_000_000)))
        assertTrue(MusicAudioFxRules.freqsUsable(listOf(60_000, 910_000)))
        assertFalse(MusicAudioFxRules.freqsUsable(emptyList()))
        assertFalse(MusicAudioFxRules.freqsUsable(listOf(60_000, 0)))
        assertFalse(MusicAudioFxRules.freqsUsable(listOf(-1)))
    }

    @Test fun volumeComposeMultipliesPreampAndSleep() {
        // 都满：满音量。
        assertEquals(1f, MusicAudioFxRules.composeVolume(0.0, 1f), 0.001f)
        // 只有睡眠渐弱一半：0.5，不被前级覆盖回满。
        assertEquals(0.5f, MusicAudioFxRules.composeVolume(0.0, 0.5f), 0.001f)
        // 只有前级 -6dB：约 0.501，不被睡眠满值覆盖。
        assertEquals(0.501f, MusicAudioFxRules.composeVolume(-6.0, 1f), 0.001f)
        // 两者叠加乘法：-6dB x 0.5 ≈ 0.251。
        assertEquals(0.251f, MusicAudioFxRules.composeVolume(-6.0, 0.5f), 0.001f)
        // 睡眠到期 0：静音，前级多大都一样。
        assertEquals(0f, MusicAudioFxRules.composeVolume(-6.0, 0f), 0.001f)
        // 前级为正不放大；脏值不静音误伤。
        assertEquals(1f, MusicAudioFxRules.composeVolume(6.0, 1f), 0.001f)
        assertEquals(1f, MusicAudioFxRules
            .composeVolume(Double.NaN, Float.NaN), 0.001f)
        assertEquals(1f, MusicAudioFxRules.composeVolume(0.0, 2f), 0.001f)
    }

    @Test fun speedStepsNormalizeAndLabel() {
        assertEquals(listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f),
            MusicSpeedRules.SPEEDS)
        MusicSpeedRules.SPEEDS.forEach {
            assertEquals(it, MusicSpeedRules.normalize(it), 0.001f)
            assertTrue(MusicSpeedRules.isStep(it))
        }
        // 脏值/档外吸附最近档，非法回 1.0。
        assertEquals(1.25f, MusicSpeedRules.normalize(1.3f), 0.001f)
        assertEquals(0.75f, MusicSpeedRules.normalize(0.5f), 0.001f)
        assertEquals(2.0f, MusicSpeedRules.normalize(3.0f), 0.001f)
        assertEquals(1.0f, MusicSpeedRules.normalize(Float.NaN), 0.001f)
        assertEquals(1.0f, MusicSpeedRules.normalize(0f), 0.001f)
        assertEquals(1.0f, MusicSpeedRules.normalize(-1f), 0.001f)
        assertFalse(MusicSpeedRules.isStep(1.3f))
        assertEquals("0.75×", MusicSpeedRules.label(0.75f))
        assertEquals("1×", MusicSpeedRules.label(1.0f))
        assertEquals("1.25×", MusicSpeedRules.label(1.25f))
        assertEquals("1.5×", MusicSpeedRules.label(1.5f))
        assertEquals("2×", MusicSpeedRules.label(2.0f))
    }
}
