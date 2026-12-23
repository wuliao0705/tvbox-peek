package io.legado.app.ui.main.my

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 路C阅读设置瘦身防回潮：目录只留映舟一页心智入口，已删 Archive 低频项不得回来。 */
class MySettingsCatalogTest {

    @Test
    fun catalog_hasFourMentalSectionsAndThirteenRows() {
        assertEquals(
            listOf("我的书", "样子", "数据", "更多"),
            MySettingsCatalog.sections.map { it.first }
        )
        assertEquals(13, MySettingsCatalog.rowKeys.size)
    }

    @Test
    fun catalog_rowKeysAreUnique() {
        assertEquals(
            MySettingsCatalog.rowKeys.size,
            MySettingsCatalog.rowKeys.toSet().size
        )
    }

    @Test
    fun catalog_removedKeysStayRemoved() {
        assertTrue(
            MySettingsCatalog.rowKeys.none { it in MySettingsCatalog.removedKeys }
        )
    }

    @Test
    fun catalog_keepsCoreReadingEntries() {
        val keys = MySettingsCatalog.rowKeys.toSet()
        assertTrue(
            keys.containsAll(
                setOf(
                    "bookSourceManage", "replaceManage", "bookmark", "readRecord",
                    "themeMode", "web_dav_setting", "cacheManage", "setting", "about"
                )
            )
        )
    }
}
