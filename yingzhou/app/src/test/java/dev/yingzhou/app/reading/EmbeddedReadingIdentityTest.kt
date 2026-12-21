package dev.yingzhou.app.reading

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 阅读真内嵌身份断言：桌面名映舟、Archive 无 LAUNCHER、首启不弹密码/更新。 */
class EmbeddedReadingIdentityTest {
    private fun repoFile(path: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val f = File(dir, path)
            if (f.exists()) return f
            val f2 = File(dir, "yingzhou/$path")
            if (f2.exists()) return f2
            dir = dir.parentFile
        }
        error("not found: $path")
    }

    @Test
    fun appNameIsYingzhouInAllLocalesAndDebug() {
        listOf(
            "app/src/main/res/values/strings.xml",
            "app/src/main/res/values-zh/strings.xml",
            "app/src/debug/res/values-zh/strings.xml",
            "archive/src/debug/res/values-zh/strings.xml",
        ).forEach { path ->
            val text = repoFile(path).readText()
            assertTrue(path, text.contains("<string name=\"app_name\">映舟</string>"))
            assertFalse(path, text.contains("阅读·D"))
        }
    }

    @Test
    fun archiveHasNoLauncherEntry() {
        val manifest = repoFile("archive/src/main/AndroidManifest.xml").readText()
        assertFalse(manifest.contains("android.intent.category.LAUNCHER"))
        val appManifest = repoFile("app/src/main/AndroidManifest.xml").readText()
        assertTrue(appManifest.contains("android.intent.category.LAUNCHER"))
        assertTrue(appManifest.contains("tools:replace"))
    }

    @Test
    fun firstOpenPopupsSilenced() {
        val main = repoFile(
            "archive/src/main/java/io/legado/app/ui/main/MainActivity.kt"
        ).readText()
        assertTrue(main.contains("映舟内嵌：首进阅读不强制弹设置本地密码"))
        assertTrue(main.contains("映舟内嵌：不弹 Archive 更新日志"))
        // 静默靠实际逻辑而非标记字符串：隐私协议直接置已同意、
        // 本地密码默认空串，均不弹窗。
        assertTrue(main.contains("LocalConfig.privacyPolicyOk = true"))
        assertTrue(main.contains("LocalConfig.password = \"\""))
    }
}
