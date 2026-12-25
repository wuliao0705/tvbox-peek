package dev.yingzhou.app.themes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BuiltinThemeRetirementTest {
    @Test fun allNineBundledThemesRetired() {
        val nine = listOf(
            "yingzhou.mist-white" to "雾白",
            "yingzhou.disc-shelf" to "影碟架",
            "yingzhou.midnight" to "午夜场",
            "yingzhou.celadon-study" to "青瓷书房",
            "yingzhou.neon-market" to "霓虹夜市",
            "yingzhou.paper-cinema" to "纸上影院",
            "yingzhou.deepsea-radio" to "深海电台",
            "yingzhou.crimson-premiere" to "红幕首映",
            "yingzhou.peach-mist" to "桃雾",
        )
        nine.forEach { (id, name) -> assertTrue(id, BuiltinThemeRetirement.isRetired(id, name)) }
        assertEquals(17, BuiltinThemeRetirement.retiredIds.size)
    }

    @Test fun legacyStudioAndNamedBatchesRetired() {
        assertTrue(BuiltinThemeRetirement.isRetired("studio.mist", "雾"))
        assertTrue(BuiltinThemeRetirement.isRetired("whatever.id", "八号放映厅"))
    }

    @Test fun userImportedThemesKeptEvenInYingzhouNamespace() {
        // 哥哥导入的蓝天白云 / 轮播三列不是内置，绝不能被清理误删。
        assertFalse(BuiltinThemeRetirement.isRetired("yingzhou.blue-sky-clouds", "蓝天白云"))
        assertFalse(BuiltinThemeRetirement.isRetired("yingzhou.carousel-three", "轮播三列"))
        assertFalse(BuiltinThemeRetirement.isRetired("my.yingzhou.theme", "我的映舟主题"))
        assertFalse(BuiltinThemeRetirement.isRetired("user.custom", "自制主题"))
    }
}
