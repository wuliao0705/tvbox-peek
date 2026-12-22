package dev.yingzhou.app.ui.settings

import dev.yingzhou.app.data.DataBackup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 优化26-B：通知权限判定 + 备份导出时间透传（恢复预览用）。 */
class NotificationPermissionRulesTest {

    @Test fun `Android13起未授权才需运行时申请`() {
        assertFalse(NotificationPermissionRules.needsRuntimeRequest(32, granted = false))
        assertTrue(NotificationPermissionRules.needsRuntimeRequest(33, granted = false))
        assertFalse(NotificationPermissionRules.needsRuntimeRequest(35, granted = true))
    }

    @Test fun `状态文案区分已允许未申请与永久拒绝`() {
        assertTrue(NotificationPermissionRules.statusText(35, true, false).startsWith("已允许"))
        assertTrue(NotificationPermissionRules.statusText(32, false, false).startsWith("已允许"))
        assertTrue(NotificationPermissionRules.statusText(35, false, false).contains("点按申请"))
        assertTrue(NotificationPermissionRules.statusText(35, false, true).contains("系统设置"))
    }

    @Test fun `备份导出时间往返透传旧档为零`() {
        val exportedAt = System.currentTimeMillis() - 60_000
        val bundle = DataBackup.parse(
            DataBackup.export(emptyList(), emptyList(), emptyList(), exportedAt))!!
        assertEquals(exportedAt, bundle.exportedAt)
        val legacy = DataBackup.parse(
            """{"app":"yingzhou","backupVersion":2,"history":[],"favorites":[]}""")!!
        assertEquals(0L, legacy.exportedAt)
    }
}
