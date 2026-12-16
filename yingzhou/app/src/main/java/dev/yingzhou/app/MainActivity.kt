package dev.yingzhou.app

import android.os.Bundle
import android.content.Intent
import androidx.activity.viewModels
import dev.yingzhou.app.importing.PythonImportIntents
import dev.yingzhou.app.importing.PythonImportOverlay
import dev.yingzhou.app.importing.PythonImportViewModel
import java.io.File
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import dev.yingzhou.app.player.PlaybackMiniPlayer
import dev.yingzhou.app.player.PlaybackNavigation
import dev.yingzhou.app.ui.SvgIcon
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Storage
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import dev.yingzhou.app.ui.YingzhouTheme
import dev.yingzhou.app.ui.detail.DetailScreen
import dev.yingzhou.app.ui.home.HomeScreen
import dev.yingzhou.app.ui.library.LibraryScreen
import dev.yingzhou.app.ui.library.LibraryTab
import dev.yingzhou.app.ui.player.PlayerScreen
import dev.yingzhou.app.ui.settings.SettingsScreen

/**
 * 单 Activity + 手写导航（首版不引 navigation-compose：页面少，
 * 手写 sealed class 路由更少依赖、更容易验证返回栈与系统返回行为）。
 *
 * 路由分两层：
 *  - 底栏 Tab：Home / History / Favorites / Mine（平级，互不压栈）
 *  - 详情/播放/设置：压栈（backStack）
 * 系统返回：先弹栈回详情层，再回对应 Tab；在根 Tab 时默认退出。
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

/** 底栏 Tab。 */
enum class Tab { HOME, LIBRARY, SOURCES, MINE }

/** 详情/播放/设置等压栈路由。 */
sealed interface Route {
    data class Detail(val vodId: String) : Route
    data class Player(val vodId: String, val groupIndex: Int, val episodeIndex: Int) : Route
    data object Settings : Route
}

private data class TabSpec(val tab: Tab, val icon: ImageVector, val label: String)

private val tabs = listOf(
    TabSpec(Tab.HOME, Icons.Filled.Home, "首页"),
    TabSpec(Tab.LIBRARY, Icons.Filled.VideoLibrary, "片库"),
    TabSpec(Tab.SOURCES, Icons.Filled.Storage, "源"),
    TabSpec(Tab.MINE, Icons.Filled.Person, "我的"),
)

@Composable
fun YingzhouNavHost() {
    var tab by remember { mutableStateOf(Tab.HOME) }
    var route by remember { mutableStateOf<Route?>(null) }
    var backStack by remember { mutableStateOf(listOf<Route>()) }

    // 记录进入设置页前的源指纹，返回时若变化则强制刷新首页
    var fingerprintBeforeSettings by remember { mutableStateOf(AppGraph.settings.sourceFingerprint()) }
    var homeReloadKey by remember { mutableStateOf(0) }

    val push: (Route) -> Unit = { next ->
        route?.let { backStack = backStack + it }
        if (next is Route.Settings) {
            fingerprintBeforeSettings = AppGraph.settings.sourceFingerprint()
        }
        route = next
    }
    val pop: () -> Unit = {
        val wasSettings = route is Route.Settings
        route = backStack.lastOrNull()
        backStack = if (backStack.isEmpty()) backStack else backStack.dropLast(1)
        if (wasSettings) {
            // 返回首页：源配置可能已变，按指纹判断是否强制刷新首页并清分页
            if (AppGraph.settings.sourceFingerprint() != fingerprintBeforeSettings) {
                homeReloadKey++
                tab = Tab.HOME
            }
        }
    }

    val playbackOpen by PlaybackNavigation.open.collectAsState()
    LaunchedEffect(playbackOpen) {
        playbackOpen?.let { item ->
            push(Route.Player(item.vodId, item.groupIndex, item.episodeIndex))
            PlaybackNavigation.consumed()
        }
    }

    /** 从历史/收藏恢复对应源（activeSourcePath + per-path extend），再开详情。 */
    val restoreAndOpenDetail: (sourceId: String, vodId: String) -> Unit = { sourceId, vodId ->
        restoreSource(sourceId)
        homeReloadKey++
        push(Route.Detail(vodId))
    }
    val restoreAndResume: (sourceId: String, vodId: String) -> Unit = { sourceId, vodId ->
        restoreSource(sourceId)
        homeReloadKey++
        val previous = AppGraph.library.findHistory(sourceId, vodId)
        if (previous != null && previous.episodeUrl.isNotBlank())
            push(Route.Player(vodId, previous.groupIndex, previous.episodeIndex))
        else push(Route.Detail(vodId))
    }

    // 系统返回：优先弹栈，否则切回首页 Tab；在首页根 Tab 时交给系统默认（退出）。
    BackHandler(enabled = route != null || tab != Tab.HOME) {
        if (route != null) pop() else tab = Tab.HOME
    }

    val showBottomBar = route == null

    Scaffold(
        bottomBar = {
            Column {
                if (route !is Route.Player) PlaybackMiniPlayer(onOpen = { item ->
                    push(Route.Player(item.vodId, item.groupIndex, item.episodeIndex))
                })
            if (showBottomBar) {
                NavigationBar {
                    tabs.forEach { spec ->
                        NavigationBarItem(
                            selected = tab == spec.tab,
                            onClick = {
                                if (tab == Tab.SOURCES && spec.tab != Tab.SOURCES &&
                                    AppGraph.settings.sourceFingerprint() != fingerprintBeforeSettings) homeReloadKey++
                                if (spec.tab == Tab.SOURCES && tab != Tab.SOURCES)
                                    fingerprintBeforeSettings = AppGraph.settings.sourceFingerprint()
                                tab = spec.tab
                            },
                            icon = { SvgIcon(when (spec.tab) {
                                Tab.HOME -> "home"; Tab.LIBRARY -> "library"
                                Tab.SOURCES -> "source"; Tab.MINE -> "user"
                            }, spec.label) },
                            label = { Text(spec.label) },
                        )
                    }
                }
            }
            }
        },
    ) { padding ->
        val currentRoute = route
        Box(Modifier.fillMaxSize().padding(bottom = padding.calculateBottomPadding())) {
        when (currentRoute) {
            is Route.Detail -> DetailScreen(
                vodId = currentRoute.vodId,
                onBack = pop,
                onPlay = { vodId, groupIndex, episodeIndex ->
                    push(Route.Player(vodId, groupIndex, episodeIndex))
                },
            )
            is Route.Player -> PlayerScreen(
                vodId = currentRoute.vodId,
                groupIndex = currentRoute.groupIndex,
                episodeIndex = currentRoute.episodeIndex,
                onBack = pop,
            )
            is Route.Settings -> SettingsScreen(onBack = pop)
            null -> when (tab) {
                Tab.HOME -> HomeScreen(
                    onOpenDetail = { vod -> push(Route.Detail(vod.vodId)) },
                    onOpenSettings = { push(Route.Settings) },
                    reloadKey = homeReloadKey,
                )
                Tab.LIBRARY -> LibraryScreen(
                    tab = LibraryTab.LIBRARY,
                    onOpenDetail = restoreAndOpenDetail,
                    onResumePlay = restoreAndResume,
                    onOpenSettings = { push(Route.Settings) },
                )
                Tab.SOURCES -> SettingsScreen(onBack = {
                    if (AppGraph.settings.sourceFingerprint() != fingerprintBeforeSettings) homeReloadKey++
                    tab = Tab.HOME
                }, isRoot = true)
                Tab.MINE -> LibraryScreen(
                    tab = LibraryTab.MINE,
                    onOpenDetail = restoreAndOpenDetail,
                    onResumePlay = restoreAndResume,
                    onOpenSettings = { push(Route.Settings) },
                )
            }
        }
        }
    }
}

/**
 * 依据历史/收藏里存的 sourceId 恢复对应源。
 * 格式：`py:<绝对路径>` / `cms:<url>`；恢复 Python 源时同时回填该源的 per-path extend。
 */
private fun restoreSource(sourceId: String) {
    val settings = AppGraph.settings
    when {
        sourceId.startsWith("sub:") -> AppGraph.content.subscriptions.select(sourceId)
        sourceId.startsWith("py:") -> {
            settings.activeSubscriptionSiteId = ""
            val path = sourceId.removePrefix("py:")
            if (path.isNotBlank()) {
                settings.activeSourcePath = path
                // per-path extend 已随 activeSourcePath 通过 sourceExtend getter 自动生效
            }
        }
        sourceId.startsWith("cms:") -> {
            settings.activeSubscriptionSiteId = ""
            settings.cmsApiUrl = sourceId.removePrefix("cms:")
            settings.activeSourcePath = ""
        }
    }
}
