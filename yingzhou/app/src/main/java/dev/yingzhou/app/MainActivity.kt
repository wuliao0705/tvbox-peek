package dev.yingzhou.app

import android.os.Bundle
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
    private val importModel: PythonImportViewModel by viewModels()
    private val importSessionsKey = "python_import_sessions"
    private val importRoot: File get() = File(filesDir, "python_import_sessions")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppGraph.init(this)
        importModel.restore(importRoot, savedInstanceState?.getStringArrayList(importSessionsKey).orEmpty())
        // Temporary provider grants are read immediately, independently of theme recovery.
        if (PythonImportIntents.isDelivery(intent)) {
            val fromHistory = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
            if (!fromHistory && !PythonImportIntents.wasConsumed(intent)) receiveImport(intent)
        } else PlaybackNavigation.handleIntent(intent)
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

    override fun onStart() {
        super.onStart()
        dev.yingzhou.app.diagnostics.SessionDiagnostics.lifecycle("进入前台")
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
        else PlaybackNavigation.handleIntent(intent)
    }

    private fun receiveImport(delivery: Intent) {
        val registered = importModel.capture(importRoot,
            runCatching { PythonImportIntents.attachments(applicationContext, delivery) }.getOrDefault(emptyList()))
        if (registered) PythonImportIntents.markConsumed(delivery)
    }
}
