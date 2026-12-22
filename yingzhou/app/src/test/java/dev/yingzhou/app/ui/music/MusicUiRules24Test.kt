package dev.yingzhou.app.ui.music

import org.junit.Assert.assertEquals
import org.junit.Test

// 作者：无聊
// 优化24 音乐界面纯文案规则：播放量/音质只显真数据，无数据不编。
// 本地无 Java 工具链，未运行，随攒版打包跑全量。
class MusicUiRules24Test {

    @Test fun playCountLabelHidesMissingData() {
        assertEquals("", musicPlayCountLabel(0))
        assertEquals("", musicPlayCountLabel(-5))
        assertEquals("9999次播放", musicPlayCountLabel(9999))
        assertEquals("1万次播放", musicPlayCountLabel(10_000))
        assertEquals("1.5万次播放", musicPlayCountLabel(15_000))
        assertEquals("123万次播放", musicPlayCountLabel(1_234_567))
        assertEquals("1亿次播放", musicPlayCountLabel(100_000_000))
        assertEquals("1.2亿次播放", musicPlayCountLabel(123_000_000))
    }

    @Test fun qualityLabelMapsKnownTiers() {
        assertEquals("音质", musicQualityLabel(""))
        assertEquals("320K", musicQualityLabel("320k"))
        assertEquals("FLAC", musicQualityLabel("flac"))
        assertEquals("24bit", musicQualityLabel("flac24bit"))
        assertEquals("24bit", musicQualityLabel("24bit"))
        assertEquals("Hi-Res", musicQualityLabel("hires"))
    }

    @Test fun topQualityOnlyFromDeclared() {
        assertEquals("", musicTopQualityLabel(emptyList()))
        assertEquals("", musicTopQualityLabel(listOf("unknown")))
        assertEquals("FLAC",
            musicTopQualityLabel(listOf("128k", "flac", "320k")))
        assertEquals("24bit",
            musicTopQualityLabel(listOf("320k", "24bit")))
    }
}
