package dev.yingzhou.app.reader.legado.account

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Build
import android.webkit.WebView
import java.io.File

/** Called before any WebView/CookieManager access in the dedicated process. */
object ReaderLoginProcess {
    const val SUFFIX = "reader_login"
    var preparationError: String? = null
        private set
    private var claimed = false
    fun isLoginProcess(app: Application): Boolean {
        val name = if (Build.VERSION.SDK_INT >= 28) Application.getProcessName() else
            (app.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.runningAppProcesses
                ?.firstOrNull { it.pid == android.os.Process.myPid() }?.processName
        return name == "${app.packageName}:reader_login"
    }
    fun prepare(app: Application) {
        if (Build.VERSION.SDK_INT < 28) {
            preparationError = "独立网页登录需要 Android 9 或更高版本；请在系统浏览器访问书源原站。"
            return
        }
        try {
            // A new dedicated process owns one login. Drop DOM storage/service workers/cache too.
            listOf(app.getDir("webview_$SUFFIX", Context.MODE_PRIVATE), File(app.cacheDir, "WebView_$SUFFIX"))
                .forEach { directory -> check(!directory.exists() || directory.deleteRecursively()) { "独立登录页面清理失败，请重试" } }
            WebView.setDataDirectorySuffix(SUFFIX)
        } catch (_: Exception) { preparationError = "独立网页登录初始化失败；请检查系统版本后重试" }
    }
    @Synchronized fun claim(): Boolean {
        if (claimed) return false
        claimed = true
        return true
    }
}
