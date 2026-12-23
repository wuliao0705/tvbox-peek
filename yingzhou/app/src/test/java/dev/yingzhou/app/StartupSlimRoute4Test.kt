package dev.yingzhou.app

import dev.yingzhou.app.convenience.AppShortcuts
import dev.yingzhou.app.python.PythonBridge
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 路4 包体积与启动（2026-12-23）纯规则锁定：
 * 桌面快捷去重、网关预热延后。真机/构建验证见施工报告，
 * 本地无 Java 工具链时本测试未运行，出包前随全量单测跑。
 */
class StartupSlimRoute4Test {

    @Test fun shortcutPublishDedup() {
        // 从未发布过：发（含空标题撤动态项，与系统侧对齐一次）
        assertTrue(AppShortcuts.shouldPublish(null, "某剧"))
        assertTrue(AppShortcuts.shouldPublish(null, ""))
        // 标题没变：跳过 IPC
        assertFalse(AppShortcuts.shouldPublish("某剧", "某剧"))
        assertFalse(AppShortcuts.shouldPublish("", ""))
        // 标题变化（含变空撤项、空变有）：发
        assertTrue(AppShortcuts.shouldPublish("某剧", "另一部"))
        assertTrue(AppShortcuts.shouldPublish("某剧", ""))
        assertTrue(AppShortcuts.shouldPublish("", "某剧"))
    }

    @Test fun gatewayPrewarmDeferredPastFirstFrame() {
        // 网关预热必须延后到首帧之后，不回退到冷启动即建；
        // 上限防延后过久导致 py/jar 首播等同步兜底建网关。
        assertTrue(PythonBridge.GATEWAY_PREWARM_DELAY_MS >= 1_000L)
        assertTrue(PythonBridge.GATEWAY_PREWARM_DELAY_MS <= 5_000L)
    }
}
