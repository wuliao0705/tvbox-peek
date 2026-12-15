package dev.yingzhou.app

import android.content.Context
import dev.yingzhou.app.data.CmsRepository
import dev.yingzhou.app.data.ContentRepository
import dev.yingzhou.app.data.LibraryStore
import dev.yingzhou.app.data.SettingsStore
import dev.yingzhou.app.python.PythonBridge
import dev.yingzhou.app.python.PythonSourceRepository
import java.io.File

/**
 * 极简服务定位器。首版不引 Hilt/Dagger：
 * 依赖数量少、生命周期与 Application 一致，手动装配更容易验证。
 */
object AppGraph {

    @Volatile
    private var initialized = false

    lateinit var settings: SettingsStore
        private set

    lateinit var pythonBridge: PythonBridge
        private set

    lateinit var content: ContentRepository
        private set

    lateinit var library: LibraryStore
        private set

    /** Python 源与缓存落在私有目录，SAF 导入的文件也复制到这里。 */
    lateinit var sourcesDir: File
        private set

    lateinit var cacheDir: File
        private set

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val app = context.applicationContext
            settings = SettingsStore(app)
            library = LibraryStore(app)
            // 播放升级开关（去广告/自动换源/后台播放）同步给网关等无 Context 组件。
            runCatching {
                dev.yingzhou.app.player.advanced.PlaybackUpgradeFlags.sync(
                    dev.yingzhou.app.player.advanced.PlaybackAdvancedPreferences(app).read())
            }
            sourcesDir = File(app.filesDir, "sources").apply { mkdirs() }
            cacheDir = File(app.filesDir, "spider_cache").apply { mkdirs() }
            pythonBridge = PythonBridge(app)
            // 主代理实现：启动本机动态端口媒体网关并注入 proxyPort/sourceKey。
            // 幂等、失败不阻断解释器启动。
            pythonBridge.configureGateway(app)
            val pythonRepo = PythonSourceRepository(pythonBridge)
            content = ContentRepository(
                settings = settings,
                cms = CmsRepository(settings),
                python = pythonRepo,
                bridge = pythonBridge,
            )
            initialized = true
        }
    }
}
