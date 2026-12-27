package dev.yingzhou.app

import android.os.Bundle
import android.content.res.Configuration
import android.content.Intent
import androidx.activity.viewModels
import dev.yingzhou.app.importing.PythonImportIntents
import dev.yingzhou.app.importing.PythonImportOverlay
import dev.yingzhou.app.importing.PythonImportViewModel
import java.io.File
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import dev.yingzhou.app.player.PlaybackNavigation
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import dev.yingzhou.app.ui.YingzhouTheme

/**
 * 单 Activity + 手写导航（ui.RefinedNavHost）：不引 navigation-compose，
 * 页面少，手写路由更少依赖、更容易验证返回栈与系统返回行为。
 */
class MainActivity : ComponentActivity() {
    private var volumeKeyConsumed = false
    private var volumeKeyLastTurnMs = 0L
    private val importModel: PythonImportViewModel by viewModels()
    private val importSessionsKey = "python_import_sessions"
    private val importRoot: File get() = File(filesDir, "python_import_sessions")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 顶部黑带兜底（0.16.41 真机）：主题样式在当前系统配置下
        // 解析不到时，窗口会回退系统默认主题并长出带标题的
        // ActionBar，压住首页/播放页顶部。setContent 前显式要
        // 无标题窗口并藏掉已生成的 ActionBar；主题正常时是空操作。
        runCatching { window.requestFeature(android.view.Window.FEATURE_NO_TITLE) }
        runCatching { actionBar?.hide() }
        // 17 评审 P1-1：进程级 inPip 状态流以真实模式校准，防关闭小窗后残留 true。
        dev.yingzhou.app.player.PictureInPictureSupport.onModeChanged(
            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
                isInPictureInPictureMode)
        AppGraph.init(this)
        importModel.restore(importRoot, savedInstanceState?.getStringArrayList(importSessionsKey).orEmpty())
        // Temporary provider grants are read immediately, independently of theme recovery.
        if (PythonImportIntents.isDelivery(intent)) {
            val fromHistory = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
            if (!fromHistory && !PythonImportIntents.wasConsumed(intent)) receiveImport(intent)
        } else { PlaybackNavigation.handleIntent(intent); handleEntryLink(intent) }
        enableEdgeToEdge()
        setContent {
            dev.yingzhou.app.ui.ThemeStartupGate {
                YingzhouTheme {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background,
                    ) {
                        dev.yingzhou.app.ui.update.UpdateGateHost {
                            dev.yingzhou.app.ui.RefinedNavHost()
                        }
                        dev.yingzhou.app.ui.reader.ReadingActionHost()
                        PythonImportOverlay(importModel, onConfirm = {
                            importModel.confirm { file, sourceName, key ->
                                AppGraph.content.local.importSharedPython({ file.inputStream() }, sourceName, key)
                            }
                        })
                    }
                }
            }
        }
    }

    // 17 小窗修复：PiP 进出只通知状态流，不重建、不清导航；
    // 播放页（内联/独立）据此切换小窗布局，回前台恢复原页。
    // 音量键翻页（py 阅读）：阅读页注册处理器才拦截，其余页面照常调音量。
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val direction = when (event.keyCode) {
            android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> 1
            android.view.KeyEvent.KEYCODE_VOLUME_UP -> -1
            else -> 0
        }
        if (direction != 0) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN) {
                // 长按连续翻页（节流 220ms），不再只翻一页就吞掉重复事件。
                if (dev.yingzhou.app.reader.VolumeKeyRepeatRules.shouldTurn(
                        event.repeatCount, event.eventTime, volumeKeyLastTurnMs)) {
                    volumeKeyConsumed =
                        dev.yingzhou.app.reader.VolumeKeyPageBus.dispatch(direction)
                    if (volumeKeyConsumed) volumeKeyLastTurnMs = event.eventTime
                }
                if (volumeKeyConsumed) return true
            } else if (volumeKeyConsumed) {
                // 已消费按下的长按重复/抬起一并吞掉，不让系统音量条闪现。
                if (event.action == android.view.KeyEvent.ACTION_UP) volumeKeyConsumed = false
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean, newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        dev.yingzhou.app.player.PictureInPictureSupport.onModeChanged(isInPictureInPictureMode)
    }

    override fun onStart() {
        super.onStart()
        dev.yingzhou.app.player.PictureInPictureSupport.onModeChanged(
            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
                isInPictureInPictureMode)
        dev.yingzhou.app.diagnostics.SessionDiagnostics.lifecycle("进入前台")
        // 桌面长按「继续播放」标题跟最近一部真实历史走（优化27-C）。
        // 2026-12-23 路4 启动瘦身：history() 首次调用要全量解析历史
        // JSON（上限 500 条）、publishContinue 是 ShortcutManager
        // IPC，都不该堵 onStart 主线程；移后台线程，标题没变时
        // AppShortcuts 内部去重跳过 IPC。快捷标题晚几百毫秒更新
        // 无感知差别。
        val appContext = applicationContext
        Thread {
            runCatching {
                val latest = AppGraph.library.history()
                    .firstOrNull { !it.isMetadataOnly && it.vodName.isNotBlank() }
                dev.yingzhou.app.convenience.AppShortcuts
                    .publishContinue(appContext, latest?.vodName)
            }
        }.apply { isDaemon = true; name = "shortcut-continue" }.start()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) dev.yingzhou.app.diagnostics.SessionDiagnostics.lifecycle(
            if (isFinishing) "主界面已关闭" else "进入后台")
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putStringArrayList(importSessionsKey, ArrayList(importModel.sessionIds))
        super.onSaveInstanceState(outState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (PythonImportIntents.isDelivery(intent)) receiveImport(intent)
        else { PlaybackNavigation.handleIntent(intent); handleEntryLink(intent) }
    }

    /** 深链/桌面快捷（优化27-C）：解析后投 AppEntry 总线，导航根消费；
     *  动作不认识明示，不静默当普通打开。 */
    private fun handleEntryLink(intent: Intent?) {
        val data = intent?.data ?: return
        val entry = dev.yingzhou.app.convenience.AppEntry
        if (!entry.isDeepLink(data.scheme, data.host)) return
        val request = entry.parseDeepLink(data.scheme, data.host, data.path, data.query)
        if (request != null) entry.request(request)
        else android.widget.Toast.makeText(this,
            "这个映舟链接的动作本版不认识，请升级映舟或检查链接是否完整",
            android.widget.Toast.LENGTH_LONG).show()
    }

    private fun receiveImport(delivery: Intent) {
        val registered = importModel.capture(importRoot,
            runCatching { PythonImportIntents.attachments(applicationContext, delivery) }.getOrDefault(emptyList()))
        if (registered) PythonImportIntents.markConsumed(delivery)
    }
}
