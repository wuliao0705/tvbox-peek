package dev.yingzhou.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 顶部黑带守卫（0.16.41 真机）：包里 Theme.Yingzhou 只剩
 * values-night 一份，系统浅色时样式解析不到，窗口回退系统
 * 默认主题长出带「映舟」标题的 ActionBar，压住全 App 顶部。
 * 默认与夜间两份都必须在、且显式无标题；MainActivity 还要在
 * setContent 前兜底要无标题窗口。构建覆盖层若再丢默认主题，
 * 这条单测先红，不等真机开盲盒。
 */
class TopBandGuardTest {
    private fun sourceFile(relative: String): File {
        // 单测工作目录可能是 app 模块或仓库根，向上找都认。
        var dir: File? = File("").absoluteFile
        repeat(4) {
            val direct = File(dir, relative)
            if (direct.isFile) return direct
            val nested = File(dir, "app/$relative")
            if (nested.isFile) return nested
            dir = dir?.parentFile
        }
        error("找不到源文件 $relative（工作目录 ${File("").absolutePath}）")
    }

    @Test fun themeExistsInDefaultAndNightWithoutTitleBar() {
        for (path in listOf(
            "src/main/res/values/themes.xml",
            "src/main/res/values-night/themes.xml",
        )) {
            val xml = sourceFile(path).readText()
            assertTrue("$path 缺 Theme.Yingzhou", xml.contains("name=\"Theme.Yingzhou\""))
            assertTrue("$path 父主题须 NoActionBar", xml.contains("NoActionBar"))
            assertTrue(
                "$path 须显式 windowActionBar=false",
                xml.contains("android:windowActionBar\">false"),
            )
            assertTrue(
                "$path 须显式 windowNoTitle=true",
                xml.contains("android:windowNoTitle\">true"),
            )
        }
    }

    @Test fun mainActivityRequestsNoTitleBeforeContent() {
        val kt = sourceFile(
            "src/main/java/dev/yingzhou/app/MainActivity.kt",
        ).readText()
        val guard = kt.indexOf("FEATURE_NO_TITLE")
        val content = kt.indexOf("setContent {")
        assertTrue("MainActivity 缺无标题窗口兜底", guard >= 0)
        assertTrue("无标题兜底必须在 setContent 之前", content > guard)
        assertTrue("须藏掉已生成的 ActionBar", kt.contains("actionBar?.hide()"))
    }
}
