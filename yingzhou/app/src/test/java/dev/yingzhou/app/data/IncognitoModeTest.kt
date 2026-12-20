package dev.yingzhou.app.data

import android.content.SharedPreferences
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.reader.ReaderProgressStore
import java.lang.reflect.Proxy
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 无痕模式开关逻辑：会话级内存态（不持久化、重启自动关靠进程重建，
 * 单测里以显式复位模拟新会话起点），开启时写入点判定为不记录，
 * 关闭后恢复记录且不涉及清除已有历史。
 */
class IncognitoModeTest {
    @Before fun resetSession() = IncognitoMode.setEnabled(false)
    @After fun leaveOff() = IncognitoMode.setEnabled(false)

    @Test fun `默认关闭且允许记录`() {
        assertFalse(IncognitoMode.isEnabled)
        assertFalse(IncognitoMode.enabled.value)
        assertTrue(IncognitoMode.shouldRecord)
    }

    @Test fun `开启后不记录关闭后恢复记录`() {
        IncognitoMode.setEnabled(true)
        assertTrue(IncognitoMode.isEnabled)
        assertTrue(IncognitoMode.enabled.value)
        assertFalse(IncognitoMode.shouldRecord)

        IncognitoMode.setEnabled(false)
        assertFalse(IncognitoMode.isEnabled)
        assertTrue(IncognitoMode.shouldRecord)
    }

    @Test fun `toggle往返且重复设置幂等`() {
        assertTrue(IncognitoMode.toggle())
        assertFalse(IncognitoMode.shouldRecord)
        IncognitoMode.setEnabled(true)
        assertTrue(IncognitoMode.isEnabled)
        assertFalse(IncognitoMode.toggle())
        assertTrue(IncognitoMode.shouldRecord)
    }

    @Test fun `无痕开启时阅读进度保存不触碰存储`() {
        // 任何 prefs 访问都报错：save 能无异常返回即证明写入被整段跳过，
        // 已有进度也不会被改动或清除。
        val prefs = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, _ -> error("无痕模式不应访问存储: ${method.name}") }
            as SharedPreferences
        val item = PlaybackItem("Book", "Chapter", PlayerData(), "source",
            "book-1", 0, 0, "token", 0L, Vod(), emptyList(), "extend")
        IncognitoMode.setEnabled(true)
        ReaderProgressStore(prefs).save(item, ReaderProgressStore.Position(3, 120))
        assertTrue(IncognitoMode.isEnabled)
    }
}
