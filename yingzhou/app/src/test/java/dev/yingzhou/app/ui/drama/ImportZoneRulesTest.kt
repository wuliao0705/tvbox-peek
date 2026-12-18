package dev.yingzhou.app.ui.drama

import org.junit.Assert.assertEquals
import org.junit.Test

class ImportZoneRulesTest {
    @Test fun genericMoviePyNotCalledDrama() {
        val id = ImportZoneRules.classify("樱花电影", DramaRules.GENERIC, listOf("电影", "动作"))
        assertEquals("电影", id.kind); assertEquals("樱花电影", id.title)
    }
    @Test fun animeCategoriesAdaptive() {
        val id = ImportZoneRules.classify("某源", DramaRules.GENERIC, listOf("番剧", "国漫"))
        assertEquals("动漫", id.kind); assertEquals("动漫 · 某源", id.title)
    }
    @Test fun markedHongguoStillDrama() {
        assertEquals("短剧", ImportZoneRules.classify("红果", DramaRules.RED, emptyList()).kind)
    }
    @Test fun unknownFallsBackToImportZone() {
        val id = ImportZoneRules.classify("custom_12345678-1234-1234-1234-123456789abc", DramaRules.GENERIC, listOf("精选"))
        assertEquals("影视", id.kind); assertEquals("导入源", id.title)
    }
}
