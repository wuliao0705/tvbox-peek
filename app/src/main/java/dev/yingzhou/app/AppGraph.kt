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
            // 徽章设置同步进程内状态，冷启动徽章渲染即按用户设置。
            runCatching { dev.yingzhou.app.data.BadgeSettingsStore(app).read() }
            sourcesDir = File(app.filesDir, "sources")
            cacheDir = File(app.filesDir, "spider_cache")
            // 优化56 路C：mkdirs 是主线程磁盘 IO，冷启动首帧用不到
            // （源/缓存目录首用都在 IO 线程且使用方自带 mkdirs，
            // 如 LocalSourceFiles）。目录对象先就位、建目录移后台，
            // 语义不变、首帧少两次 stat/mkdir 往返。
            kotlin.concurrent.thread(name = "yz-appgraph-dirs", isDaemon = true) {
                runCatching { sourcesDir.mkdirs() }
                runCatching { cacheDir.mkdirs() }
            }
            pythonBridge = PythonBridge(app)
            // 主代理实现：本机动态端口媒体网关后台预热、首用时同步兜底，
            // 不占冷启动主线程。幂等、失败不阻断解释器启动。
            pythonBridge.prewarmGateway()
            val pythonRepo = PythonSourceRepository(pythonBridge)
            content = ContentRepository(
                settings = settings,
                cms = CmsRepository(settings),
                python = pythonRepo,
                bridge = pythonBridge,
            )
            // 接口/站点插件：内置种子（当前为空表）+ 启用集同步进订阅仓，
            // 停用/卸载残留摘除。后台执行，失败不阻断启动，进插件中心可重试。
            kotlin.concurrent.thread(name = "yz-interface-plugin-sync", isDaemon = true) {
                runCatching {
                    val store = dev.yingzhou.app.plugin.PluginStore(app)
                    dev.yingzhou.app.plugin.BuiltinInterfacePlugins.seed(
                        store, BuildConfig.VERSION_NAME)
                    kotlinx.coroutines.runBlocking {
                        dev.yingzhou.app.plugin.InterfacePluginBridge.sync(
                            store, content.subscriptions)
                    }
                }
            }
            initialized = true
        }
    }
}
