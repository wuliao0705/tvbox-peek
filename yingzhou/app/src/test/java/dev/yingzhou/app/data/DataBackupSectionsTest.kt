package dev.yingzhou.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 优化27-C：备份接口/设置分区往返与校验明示。本地无 Java 未运行。 */
class DataBackupSectionsTest {

    @Test fun interfacesAndSettingsRoundTrip() {
        val text = DataBackup.export(
            emptyList(), emptyList(), emptyList(), 1000,
            interfaces = listOf(
                DataBackup.InterfaceRef("甲接口", "https://example.com/a.json"),
                DataBackup.InterfaceRef("重复", "https://example.com/a.json"),
                DataBackup.InterfaceRef("本地文件", "file:///data/x.json"),
            ),
            settings = DataBackup.SettingsSnapshot(
                themeMode = "dark", fontScale = 1.1f,
                hiddenNav = listOf("live"), searchHistory = listOf("云初令")),
        )
        // 敏感项不进备份：无凭据类字段名。
        assertTrue(!text.contains("cookie", ignoreCase = true))
        assertTrue(!text.contains("password", ignoreCase = true))
        val bundle = DataBackup.parse(text)!!
        assertEquals(1, bundle.interfaces.size)
        assertEquals("甲接口", bundle.interfaces.single().label)
        assertEquals("dark", bundle.settings?.themeMode)
        assertEquals(listOf("live"), bundle.settings?.hiddenNav)
        assertEquals(listOf("云初令"), bundle.settings?.searchHistory)
        assertTrue(bundle.warnings.isEmpty())
    }

    @Test fun badEntriesWarnAndBadSectionRejects() {
        val text = """{"app":"yingzhou","backupVersion":2,"history":[],
            "interfaces":[{"label":"坏","url":"ftp://x"},
                          {"label":"好","url":"https://example.com/b.json"}],
            "settings":{"themeMode":"neon","fontScale":9}}"""
        val bundle = DataBackup.parse(text)!!
        assertEquals(1, bundle.interfaces.size)
        assertEquals("system", bundle.settings?.themeMode)
        assertEquals(1.30f, bundle.settings?.fontScale)
        assertEquals(2, bundle.warnings.size)
        // 分区类型错误整档拒绝，不当空分区误报成功。
        assertNull(DataBackup.parse(
            """{"app":"yingzhou","backupVersion":2,"history":[],"settings":"x"}"""))
        assertNull(DataBackup.parse(
            """{"app":"yingzhou","backupVersion":2,"history":[],"interfaces":{}}"""))
        // 旧备份（无新分区）照常解析。
        val old = DataBackup.parse(DataBackup.export(emptyList(), emptyList(), 1000))!!
        assertTrue(old.interfaces.isEmpty())
        assertNull(old.settings)
        assertTrue(old.isEmpty)
    }
}
