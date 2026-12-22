package io.nekohasekai.sagernet.chengliu.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import io.nekohasekai.sagernet.Key
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.aidl.ISagerNetService
import io.nekohasekai.sagernet.aidl.SpeedDisplayData
import io.nekohasekai.sagernet.assistant.AssistantLink
import io.nekohasekai.sagernet.assistant.AssistantLog
import io.nekohasekai.sagernet.assistant.AssistantService
import io.nekohasekai.sagernet.assistant.AssistantStore
import io.nekohasekai.sagernet.assistant.ChatStore
import io.nekohasekai.sagernet.assistant.NodeProbe
import io.nekohasekai.sagernet.bg.BaseService
import io.nekohasekai.sagernet.bg.SagerConnection
import io.nekohasekai.sagernet.chengliu.ui.components.ClViews
import io.nekohasekai.sagernet.chengliu.ui.theme.ClTheme
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.GroupManager
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.database.ProxyGroup
import io.nekohasekai.sagernet.database.RuleEntity
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.group.GroupUpdater
import io.nekohasekai.sagernet.group.RawUpdater
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.readableMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 澄流主界面（2026-12-22 从零重做）。
 *
 * 单 Activity + 自研组件，不复用 NekoBox 的 Fragment 页面/抽屉/
 * Preference 设置页。数据层（database/）、内核（bg/ + sing-box 官方库）、
 * 助手通道（assistant/）协议不变，覆盖装不丢节点与配对。
 *
 * 崩溃规范（0.3.1 节点详情测速回调崩溃教训）：
 * 所有异步回调先查 isFinishing/isDestroyed，文案在发起前预取，
 * 禁止对已关闭的 sheet/dialog 调 getString 或更新视图。
 */
class ChengliuActivity : AppCompatActivity(), SagerConnection.Callback {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val connection =
        SagerConnection(SagerConnection.CONNECTION_ID_MAIN_ACTIVITY_FOREGROUND, true)

    private lateinit var settings: ClTheme.Settings
    private lateinit var t: ClTheme.Tokens
    private lateinit var v: ClViews

    private enum class Tab { HOME, ROUTE, ASSISTANT, SETTINGS }
    private var tab = Tab.HOME

    private var groups: List<ProxyGroup> = emptyList()
    private var profiles: List<ProxyEntity> = emptyList()
    private var selectedGroupId: Long = -1L   // -1 = 全部
    private var searchQuery: String = ""

    private var serviceState: BaseService.State = BaseService.State.Idle
    private var speed: SpeedDisplayData? = null

    private var rootFrame: FrameLayout? = null
    private var pageHost: FrameLayout? = null
    private var speedBarHost: LinearLayout? = null

    private var probeJob: Job? = null
    @Volatile private var probing = false
    private var probeDone = 0
    private var probeTotal = 0
    private var probeOk = 0

    private var chatDraft: String = ""
    private var assistantInputRef: EditText? = null
    private var speedUpRef: TextView? = null
    private var speedDownRef: TextView? = null
    private var speedRateRef: TextView? = null
    @Volatile private var probeGen = 0

    private val uiPrefs get() = getSharedPreferences("chengliu_ui", Context.MODE_PRIVATE)
    private var sortMode: Int
        get() = uiPrefs.getInt("sortMode", 0) // 0延迟 1名称 2最近
        set(value) = uiPrefs.edit().putInt("sortMode", value).apply()
    private var simpleMode: Boolean
        get() = uiPrefs.getBoolean("simpleMode", false)
        set(value) = uiPrefs.edit().putBoolean("simpleMode", value).apply()
    /** 出站模式：0规则 1全局 2直连。真值落 DataStore.globalMode + 直连标记规则，此处只记 UI 选择。 */
    private var outboundMode: Int
        get() = uiPrefs.getInt("outboundMode", if (DataStore.globalMode) 1 else 0)
        set(value) = uiPrefs.edit().putInt("outboundMode", value).apply()

    private val chatListener: () -> Unit = {
        runOnUiThread {
            if (!isFinishing && !isDestroyed && tab == Tab.ASSISTANT) {
                assistantInputRef?.let { chatDraft = it.text.toString() }
                render()
            }
        }
    }

    private val assistantStateListener = object : AssistantLink.StateListener {
        override fun onConnectionStateChanged(state: AssistantLink.ConnectionState) {
            runOnUiThread {
                if (alive() && (tab == Tab.ASSISTANT || tab == Tab.SETTINGS)) renderPage()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = ClTheme.load(this)
        applyTheme()
        AssistantStore.init(this)
        ChatStore.init(this)
        AssistantLog.init(this)
        AssistantService.start(this)
        GroupManager.userInterface =
            io.nekohasekai.sagernet.group.GroupInterfaceAdapter(this)
        ChatStore.addListener(chatListener)
        AssistantLink.addStateListener(assistantStateListener)
        ensureServerUrlDefault()
        connection.connect(this, this)
        handleIntent(intent)
        render()
        reloadData()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // manifest 已声明 configChanges=uiMode：跟随系统时原地重绘，不重建 Activity
        if (settings.mode == ClTheme.Mode.SYSTEM && alive()) {
            applyTheme(); render()
        }
    }

    override fun onDestroy() {
        // 先使测速旧回调失效并关掉测速弹窗，避免旋转/销毁后 dialog 泄漏、
        // 旧进度回调更新已销毁的视图（Duduplus 崩溃审查）。
        disposeProbeUi()
        ChatStore.removeListener(chatListener)
        AssistantLink.removeStateListener(assistantStateListener)
        connection.disconnect(this)
        scope.cancel()
        super.onDestroy()
    }

    private fun applyTheme() {
        t = ClTheme.tokens(this, settings)
        v = ClViews(this, t)
        window.statusBarColor = t.bg
        window.navigationBarColor = t.bg
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (t.dark) 0
            else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
    }

    private fun alive(): Boolean = !isFinishing && !isDestroyed

    private fun toast(msg: String) {
        if (alive()) Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    /** 兼容旧版 MainActivity 的 snackbar 调用点（ktx/Utils、widget）。 */
    fun snackbar(text: CharSequence): Toast =
        Toast.makeText(this, text, Toast.LENGTH_SHORT).apply { show() }

    fun snackbar(textId: Int): Toast = snackbar(getString(textId))

    private fun handleIntent(intent: Intent?) {
        val data = intent?.data ?: return
        // 订阅深链把链接放在 url/config 参数里；节点深链本身就是链接
        val param = listOf("url", "config", "link", "sub")
            .firstNotNullOfOrNull { data.getQueryParameter(it) }
        val text = param ?: data.toString()
        if (text.contains("://")) {
            scope.launch { importText(text, "深链导入") }
        }
    }

    // ------------------------------------------------------------ 数据

    private fun reloadData(then: (() -> Unit)? = null) {
        scope.launch {
            val (g, p) = withContext(Dispatchers.IO) {
                SagerDatabase.groupDao.allGroups() to SagerDatabase.proxyDao.getAll()
            }
            if (!alive()) return@launch
            groups = g
            profiles = p
            render()
            then?.invoke()
        }
    }

    private fun visibleProfiles(): List<ProxyEntity> {
        var list = if (selectedGroupId < 0) profiles
            else profiles.filter { it.groupId == selectedGroupId }
        if (searchQuery.isNotBlank()) {
            val q = searchQuery.lowercase()
            list = list.filter {
                runCatching { it.displayName().lowercase().contains(q) }.getOrDefault(false)
            }
        }
        return when (sortMode) {
            1 -> list.sortedBy {
                runCatching { it.displayName().lowercase() }.getOrDefault("")
            }
            2 -> list.sortedByDescending { it.id } // 最近导入在前
            else -> list.sortedWith(compareBy(
                { if (it.status == 1 && it.ping > 0) 0 else if (it.status == 3) 2 else 1 },
                { if (it.ping > 0) it.ping else Int.MAX_VALUE },
                { it.userOrder },
            ))
        }
    }

    private fun currentProfile(): ProxyEntity? =
        profiles.firstOrNull { it.id == DataStore.selectedProxy }

    private fun groupName(id: Long): String =
        groups.firstOrNull { it.id == id }?.let { it.name ?: "未分组" } ?: "未分组"

    // ------------------------------------------------------------ 骨架

    private fun render() {
        if (!alive()) return
        val root = FrameLayout(this)
        root.background = wallpaperBg()
        val col = v.vbox()
        val host = FrameLayout(this)
        pageHost = host
        col.addView(host, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val barHost = v.vbox()
        speedBarHost = barHost
        col.addView(barHost)
        if (settings.bottomBar != ClTheme.BottomBar.HIDDEN) {
            col.addView(bottomBar())
        }
        root.addView(col, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        if (settings.bottomBar == ClTheme.BottomBar.HIDDEN) {
            val fab = v.text("☰", 18f, t.onAccent, true, Gravity.CENTER).apply {
                background = v.circleBg(t.accent)
                isClickable = true
                setOnClickListener { showTabSheet() }
            }
            root.addView(fab, FrameLayout.LayoutParams(v.dp(52), v.dp(52)).apply {
                gravity = Gravity.BOTTOM or Gravity.END
                marginEnd = v.dp(16); bottomMargin = v.dp(44)
            })
        }
        rootFrame = root
        setContentView(root)
        renderPage()
        renderSpeedBar()
    }

    private fun wallpaperBg(): GradientDrawable {
        val colors = when (settings.wallpaper) {
            ClTheme.Wallpaper.NONE -> intArrayOf(t.bg, t.bg)
            ClTheme.Wallpaper.AURORA -> intArrayOf(
                blend(t.bg, 0xFF0E3B2E.toInt(), settings.wallpaperBlur),
                blend(t.bg, 0xFF12325E.toInt(), settings.wallpaperBlur))
            ClTheme.Wallpaper.SUNSET -> intArrayOf(
                blend(t.bg, 0xFF4A2138.toInt(), settings.wallpaperBlur),
                blend(t.bg, 0xFF5E3412.toInt(), settings.wallpaperBlur))
            ClTheme.Wallpaper.OCEAN -> intArrayOf(
                blend(t.bg, 0xFF0B2E4A.toInt(), settings.wallpaperBlur),
                blend(t.bg, 0xFF0E3B3B.toInt(), settings.wallpaperBlur))
        }
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, colors)
    }

    private fun blend(base: Int, over: Int, strength: Int): Int {
        val f = (strength.coerceIn(0, 100) / 100f) * 0.85f
        fun ch(a: Int, b: Int) = (a + (b - a) * f).toInt().coerceIn(0, 255)
        return Color.rgb(
            ch(Color.red(base), Color.red(over)),
            ch(Color.green(base), Color.green(over)),
            ch(Color.blue(base), Color.blue(over)),
        )
    }

    private fun renderPage() {
        val host = pageHost ?: return
        host.removeAllViews()
        val page = when (tab) {
            Tab.HOME -> homePage()
            Tab.ROUTE -> routePage()
            Tab.ASSISTANT -> assistantPage()
            Tab.SETTINGS -> settingsPage()
        }
        host.addView(page, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun pendingConfirmCount(): Int =
        runCatching {
            ChatStore.list(60).count { it.status == "needs_confirmation" }
        }.getOrDefault(0)

    private fun bottomBar(): View {
        val pending = pendingConfirmCount()
        val tabs = listOf(
            Tab.HOME to "⌂ 首页", Tab.ROUTE to "⇄ 分流",
            Tab.ASSISTANT to if (pending > 0) "✦ 助手·$pending" else "✦ 助手",
            Tab.SETTINGS to "⚙ 设置",
        )
        val bar = v.hbox()
        val floating = settings.bottomBar == ClTheme.BottomBar.FLOATING
        bar.background = v.bg(t.card, if (floating) 999 else 0, t.stroke)
        bar.setPadding(v.dp(6), v.dp(6), v.dp(6), v.dp(6))
        for ((tb, label) in tabs) {
            val sel = tb == tab
            val item = v.text(label, 14f, if (sel) t.onAccent else t.textSub, sel,
                Gravity.CENTER).apply {
                setPadding(v.dp(6), v.dp(10), v.dp(6), v.dp(10))
                if (sel) background = v.bg(t.accent, 999)
                isClickable = true
                setOnClickListener { if (tab != tb) { tab = tb; render() } }
            }
            bar.addView(item, LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        if (!floating) return bar
        val wrap = FrameLayout(this)
        wrap.setPadding(v.dp(16), v.dp(4), v.dp(16), v.dp(14))
        wrap.addView(bar, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return wrap
    }

    private fun showTabSheet() {
        sheet("澄流") { box, close ->
            for ((tb, label) in listOf(
                Tab.HOME to "⌂ 首页", Tab.ROUTE to "⇄ 分流",
                Tab.ASSISTANT to "✦ 助手", Tab.SETTINGS to "⚙ 设置")) {
                box.addView(v.navRow(label, if (tb == tab) "当前" else null) {
                    close(); tab = tb; render()
                })
            }
        }
    }

    /** 自研底部 sheet（AlertDialog 承载，圆角 token 背景）。 */
    private fun sheet(title: String, build: (LinearLayout, () -> Unit) -> Unit) {
        if (!alive()) return
        val box = v.vbox(20)
        box.background = v.bg(t.sheet, t.radiusSheet, t.stroke)
        box.addView(v.text(title, 17f, t.text, true))
        box.addView(v.spacer(12))
        val scrollHost = v.vbox()
        box.addView(v.scroll(scrollHost))
        val dialog = AlertDialog.Builder(this).setView(box).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setGravity(Gravity.BOTTOM)
        build(scrollHost) { if (dialog.isShowing) dialog.dismiss() }
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.96).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    }

    private fun confirm(title: String, msg: String, okLabel: String = "确定",
                        onOk: () -> Unit) {
        if (!alive()) return
        sheet(title) { box, close ->
            box.addView(v.text(msg, 14f, t.textSub))
            box.addView(v.spacer(16))
            val row = v.hbox()
            row.addView(v.ghostButton("取消") { close() },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(v.hSpacer(10))
            row.addView(v.primaryButton(okLabel) { close(); onOk() },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            box.addView(row)
        }
    }

    /** 纯文本行（无箭头、无点击感）：给只展示数值/说明的行用。 */
    private fun plainRow(title: String, value: String? = null): View {
        val row = v.hbox()
        row.setPadding(v.dp(16), v.dp(14), v.dp(16), v.dp(14))
        row.addView(v.text(title, 15f, t.text),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (value != null) row.addView(v.text(value, 13f, t.textSub))
        return row
    }

    // ------------------------------------------------------------ 首页

    private fun homePage(): View {
        val col = v.vbox()
        col.setPadding(v.dp(t.pagePad), v.dp(14), v.dp(t.pagePad), v.dp(8))
        // 顶栏
        val top = v.hbox()
        top.addView(v.text("澄流", 22f, t.text, true))
        top.addView(v.hSpacer(10))
        val net = runCatching { NodeProbe.networkFingerprint() }.getOrNull()
        top.addView(v.badge(
            when (net?.type) { "wifi" -> "WiFi"; "mobile" -> "移动网络"; else -> "网络" },
            t.blue))
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        if (!simpleMode) {
            top.addView(iconBtn("⌕") { showSearchSheet() })
            top.addView(v.hSpacer(8))
        }
        top.addView(iconBtn("＋") { showImportSheet() })
        if (!simpleMode) {
            top.addView(v.hSpacer(8))
            top.addView(iconBtn("⋯") { showHomeMenu() })
        }
        col.addView(top)
        col.addView(v.spacer(14))
        col.addView(statusCard())
        col.addView(v.spacer(12))
        currentProfile()?.let { col.addView(currentNodeCard(it)); col.addView(v.spacer(12)) }
        if (!simpleMode && AssistantStore.paired &&
            profiles.any { AssistantStore.nodeIdForProfile(it.id) != null }) {
            col.addView(assistantPushCard())
            col.addView(v.spacer(12))
        }
        col.addView(groupTabs())
        col.addView(v.spacer(10))
        val listHost = v.vbox()
        val list = visibleProfiles()
        if (list.isEmpty()) {
            listHost.addView(emptyNodesCard())
        } else {
            when (settings.nodeLayout) {
                ClTheme.NodeLayout.DOUBLE -> {
                    var i = 0
                    while (i < list.size) {
                        val row = v.hbox(Gravity.TOP)
                        row.addView(nodeCard(list[i]), LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                        row.addView(v.hSpacer(10))
                        if (i + 1 < list.size) {
                            row.addView(nodeCard(list[i + 1]), LinearLayout.LayoutParams(
                                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                        } else {
                            row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
                        }
                        listHost.addView(row)
                        listHost.addView(v.spacer(10))
                        i += 2
                    }
                }
                ClTheme.NodeLayout.SINGLE, ClTheme.NodeLayout.COMPACT -> {
                    for (p in list) {
                        listHost.addView(nodeRow(p,
                            settings.nodeLayout == ClTheme.NodeLayout.COMPACT))
                        listHost.addView(v.spacer(
                            if (settings.nodeLayout == ClTheme.NodeLayout.COMPACT) 6 else 10))
                    }
                }
            }
        }
        listHost.addView(v.spacer(28))
        col.addView(v.scroll(listHost), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return col
    }

    private fun iconBtn(label: String, onClick: () -> Unit): TextView =
        v.text(label, 18f, t.text, true, Gravity.CENTER).apply {
            background = v.circleBg(t.cardAlt)
            setPadding(v.dp(11), v.dp(7), v.dp(11), v.dp(7))
            isClickable = true
            setOnClickListener { onClick() }
        }

    private fun statusCard(): View {
        val connected = serviceState.connected
        val connecting = serviceState == BaseService.State.Connecting
        val card = v.card(18)
        if (settings.statusCard == ClTheme.StatusCard.MINI) {
            val row = v.hbox()
            row.addView(v.text(
                when { connected -> "● 已连接"; connecting -> "◌ 连接中…"; else -> "○ 未连接" },
                15f, if (connected) t.accent else t.textSub, true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(v.ghostButton(if (connected || connecting) "断开" else "连接") {
                toggleService()
            })
            card.addView(row)
            return card
        }
        val row = v.hbox()
        val left = v.vbox()
        left.addView(v.text(
            when { connected -> "已连接"; connecting -> "连接中…"; else -> "未连接" },
            13f, if (connected) t.accent else t.textSub, true))
        left.addView(v.spacer(8))
        val nums = v.hbox()
        val up = v.vbox()
        up.addView(v.text("↑ 上传", 11f, t.textFaint))
        val upNum = v.numText(ClViews.fmtBytes(speed?.txTotal ?: 0), 20f, t.text)
        speedUpRef = upNum
        up.addView(upNum)
        val down = v.vbox()
        down.addView(v.text("↓ 下载", 11f, t.textFaint))
        val downNum = v.numText(ClViews.fmtBytes(speed?.rxTotal ?: 0), 20f, t.text)
        speedDownRef = downNum
        down.addView(downNum)
        nums.addView(up, LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        nums.addView(down, LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        left.addView(nums)
        left.addView(v.spacer(6))
        val rateText = v.text(
            when {
                connected -> "↑ ${ClViews.fmtRate(speed?.txRateProxy ?: 0)}   " +
                    "↓ ${ClViews.fmtRate(speed?.rxRateProxy ?: 0)}"
                connecting -> "正在连接…"
                serviceState == BaseService.State.Stopping -> "正在断开…"
                else -> "点右侧按钮连接"
            },
            12f, t.textSub)
        speedRateRef = rateText
        left.addView(rateText)
        row.addView(left, LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val big = settings.statusCard == ClTheme.StatusCard.BIG_BUTTON
        val plane = v.text("➤", if (big) 34f else 26f,
            if (connected || connecting) t.onAccent else t.textFaint, true,
            Gravity.CENTER).apply {
            background = v.circleBg(
                if (connected || connecting) t.accent else t.cardAlt)
            isClickable = true
            setOnClickListener { toggleService() }
            setOnLongClickListener { restartCore(); true }
        }
        row.addView(plane, LinearLayout.LayoutParams(
            v.dp(if (big) 84 else 64), v.dp(if (big) 84 else 64)))
        card.addView(row)
        return card
    }

    /**
     * 长按重启核心：等服务真停下（canStop 变 false）再启动，不再固定
     * delay 600ms 猜时序；全程 alive() 守卫，停止超时明示手动连接。
     */
    private fun restartCore() {
        if (!serviceState.canStop) return
        SagerNet.stopService()
        toast("正在重启核心…")
        scope.launch {
            var waited = 0
            while (alive() && serviceState.canStop && waited < 3000) {
                kotlinx.coroutines.delay(100)
                waited += 100
            }
            if (!alive()) return@launch
            if (serviceState.canStop) {
                toast("核心停止超时，请手动连接")
                return@launch
            }
            SagerNet.startService()
        }
    }

    private fun toggleService() {
        if (serviceState.canStop) {
            SagerNet.stopService()
            return
        }
        // selectedProxy 可能指向已被删除的节点：只判 0L 会拿着失效 id
        // 启动核心。profiles 已载入时校验存在性，失效则重新选点；
        // profiles 尚未载入（空）且已有选中时不误拦，交给核心按库里 id 启动。
        val selectedValid = profiles.any { it.id == DataStore.selectedProxy }
        if (!selectedValid && profiles.isNotEmpty()) {
            // 自动选点从全量 profiles 取，不受搜索/分组过滤影响；
            // 优先测速可用（status==1）里延迟最低，避开超时（status==3）。
            val best = profiles.filter { it.status == 1 && it.ping > 0 }
                .minByOrNull { it.ping }
                ?: profiles.firstOrNull { it.status != 3 }
                ?: profiles.first()
            DataStore.selectedProxy = best.id
            DataStore.currentProfile = best.id
            DataStore.selectedGroup = best.groupId
            renderPage()
        }
        if (DataStore.selectedProxy == 0L) {
            toast("还没有节点，先导入或让助手推送")
            return
        }
        SagerNet.startService()
    }

    private fun currentNodeCard(p: ProxyEntity): View {
        val card = v.card(16)
        val row = v.hbox()
        val texts = v.vbox()
        texts.addView(v.text(runCatching { p.displayName() }.getOrDefault("节点"),
            16f, t.text, true).apply { maxLines = 1 })
        texts.addView(v.spacer(4))
        texts.addView(v.text(
            "${p.displayType()} · ${groupName(p.groupId)}", 12f, t.pink))
        row.addView(texts, LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(latencyView(p))
        row.addView(v.hSpacer(8))
        row.addView(v.ghostButton("测速") { startProbe(listOf(p.id), "单节点测速") })
        card.addView(row)
        if (p.status == 3) {
            card.addView(v.spacer(8))
            card.addView(v.text("该节点上次测速超时，点此换最快", 13f, t.danger, true)
                .apply {
                    isClickable = true
                    setOnClickListener { selectBest() }
                })
        }
        card.isClickable = true
        card.setOnClickListener { showNodeDetail(p) }
        return card
    }

    private fun assistantPushCard(): View {
        val pushed = profiles.count {
            AssistantStore.nodeIdForProfile(it.id) != null
        }
        val card = v.card(14)
        card.background = v.bg(t.card, t.radiusCard, t.blue)
        val row = v.hbox()
        // 文案与真实排序一致：只有延迟排序模式（sortMode==0，visibleProfiles
        // 按可用>未测>超时、延迟升序）才宣称已按测速排序，名称/最近模式不冒充。
        val sortNote = if (sortMode == 0) " · 已按测速结果排序" else ""
        row.addView(v.text("✦ 助手推送的节点 $pushed 个$sortNote",
            13f, t.text), LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(v.ghostButton("优选") { selectBest() })
        card.addView(row)
        return card
    }

    private fun groupTabs(): View {
        // 选中分组已被删除时回退「全部」，避免停在空列表假装没节点。
        if (selectedGroupId >= 0 && groups.isNotEmpty() &&
            groups.none { it.id == selectedGroupId }) {
            selectedGroupId = -1L
        }
        val row = v.hbox()
        val tabsRow = v.hbox()
        tabsRow.addView(v.chip("全部 ${profiles.size}", selectedGroupId < 0) {
            selectedGroupId = -1; renderPage()
        })
        for (g in groups) {
            val count = profiles.count { it.groupId == g.id }
            tabsRow.addView(v.chip("${g.name ?: "未分组"} $count",
                selectedGroupId == g.id) {
                selectedGroupId = g.id; renderPage()
            })
        }
        val hs = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(tabsRow)
        }
        row.addView(hs, LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(v.chip(if (probing) "■ 停止" else "⚡ 测速", probing) {
            if (probing) {
                stopProbe()
            } else {
                // 显式传当前可见节点 id，不再用 null 表达「当前组」。
                val ids = visibleProfiles().map { it.id }
                if (ids.isEmpty()) toast("当前没有可测速节点")
                else startProbe(ids, "测速当前组")
            }
        })
        return row
    }

    private fun latencyView(p: ProxyEntity): View {
        val ok = p.status == 1 && p.ping > 0
        val label = when {
            settings.latencyAsSignal && ok -> when {
                p.ping < 100 -> "▂▄▆█"
                p.ping < 200 -> "▂▄▆"
                p.ping < 400 -> "▂▄"
                else -> "▂"
            }
            ok -> "⚡${p.ping}ms"
            p.status == 3 -> "超时"
            else -> "未测"
        }
        return v.numText(label, 13f, t.latencyColor(p.ping, ok)).apply {
            isClickable = true
            setOnClickListener {
                if (probing) toast("测速进行中")
                else startProbe(listOf(p.id), "单节点测速")
            }
        }
    }

    private fun nodeCard(p: ProxyEntity): View {
        val selected = p.id == DataStore.selectedProxy
        val dead = p.status == 3
        val card = v.card(14, t.radiusNode)
        if (selected) card.background = v.bg(t.accentSoft, t.radiusNode, t.accent)
        val nameRow = v.hbox(Gravity.TOP)
        nameRow.addView(v.text(runCatching { p.displayName() }.getOrDefault("节点"),
            14f, if (dead) t.textFaint else t.text, selected).apply {
            maxLines = 2
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (selected) nameRow.addView(v.text("✓", 15f, t.accent, true))
        else if (AssistantStore.nodeIdForProfile(p.id) != null)
            nameRow.addView(v.text("●", 9f, t.blue))
        card.addView(nameRow)
        card.addView(v.spacer(8))
        val bottom = v.hbox()
        bottom.addView(v.text(p.displayType(), 11f, t.pink, true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bottom.addView(latencyView(p))
        card.addView(bottom)
        card.isClickable = true
        card.setOnClickListener { switchTo(p) }
        card.setOnLongClickListener { showNodeMenu(p); true }
        return card
    }

    private fun nodeRow(p: ProxyEntity, compact: Boolean): View {
        val selected = p.id == DataStore.selectedProxy
        val card = v.card(if (compact) 10 else 14, t.radiusNode)
        if (selected) card.background = v.bg(t.accentSoft, t.radiusNode, t.accent)
        val row = v.hbox()
        val texts = v.vbox()
        texts.addView(v.text(runCatching { p.displayName() }.getOrDefault("节点"),
            14f, if (p.status == 3) t.textFaint else t.text, selected)
            .apply { maxLines = 1 })
        if (!compact) texts.addView(v.text(
            "${p.displayType()} · ${groupName(p.groupId)}", 11f, t.pink))
        row.addView(texts, LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (selected) row.addView(v.text("✓ ", 15f, t.accent, true))
        row.addView(latencyView(p))
        card.addView(row)
        card.isClickable = true
        card.setOnClickListener { switchTo(p) }
        card.setOnLongClickListener { showNodeMenu(p); true }
        return card
    }

    private fun emptyNodesCard(): View {
        val card = v.card(24)
        card.addView(v.text("还没有节点", 17f, t.text, true, Gravity.CENTER))
        card.addView(v.spacer(8))
        card.addView(v.text("导入订阅或让助手推送一批过来", 13f, t.textSub,
            gravity = Gravity.CENTER))
        card.addView(v.spacer(16))
        val row = v.hbox()
        row.addView(v.primaryButton("导入节点") { showImportSheet() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(v.hSpacer(10))
        row.addView(v.ghostButton("让助手推送") {
            tab = Tab.ASSISTANT; render()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(row)
        return card
    }

    private fun switchTo(p: ProxyEntity) {
        if (p.status == 3) {
            confirm("节点可能已失效",
                "「${runCatching { p.displayName() }.getOrDefault("")}」上次测速超时，仍要连接？",
                "仍要连接") { doSwitch(p) }
            return
        }
        doSwitch(p)
    }

    private fun doSwitch(p: ProxyEntity) {
        val name = runCatching { p.displayName() }.getOrDefault("节点")
        val oldProxy = DataStore.selectedProxy
        val oldProfile = DataStore.currentProfile
        val oldGroup = DataStore.selectedGroup
        // canStop 覆盖 Connecting+Connected：连接中切节点也要下发核心，
        // 只判 connected 会让 Connecting 时的切换不生效（AgentRouter 审查）。
        // NodeProbe.switchTo 内部同样按 canStop reload，并返回 JSONObject
        // ok 字段（节点不存在时 ok=false），失败须回滚选中态、不先报成功。
        val running = serviceState.canStop
        DataStore.selectedProxy = p.id
        DataStore.currentProfile = p.id
        DataStore.selectedGroup = p.groupId
        renderPage()
        if (!running) {
            toast("已选择 $name")
            return
        }
        toast("正在切换…")
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { NodeProbe.switchTo(p.id, startIfStopped = false) }
            }
            if (!alive()) return@launch
            val ok = result.getOrNull()?.optBoolean("ok") == true
            if (!ok) {
                // 仅当选中态还停在本节点时回滚，避免覆盖用户随后新选的节点。
                if (DataStore.selectedProxy == p.id) {
                    DataStore.selectedProxy = oldProxy
                    DataStore.currentProfile = oldProfile
                    DataStore.selectedGroup = oldGroup
                }
                renderPage()
                toast("切换失败，已恢复原节点")
            } else {
                toast("已切换到 $name")
                renderPage()
            }
        }
    }

    private fun selectBest() {
        toast("正在按你的网络选最快…")
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                // App 内用户明确点「优选」传 force=true：否则 pinned 时
                // selectBest 直接拒绝，用户点了没反应还误报无测速数据。
                // selectBest 内部走 switchTo，运行中会 reload 核心，真切换。
                runCatching { NodeProbe.selectBest(force = true) }.getOrNull()
            }
            if (!alive()) return@launch
            if (r?.optBoolean("ok") == true) {
                // switchTo 只写 selectedProxy/selectedGroup，同步 currentProfile。
                val bestId = r.optJSONObject("best")?.optLong("profileId") ?: 0L
                if (bestId > 0) DataStore.currentProfile = bestId
                toast("已选最快：${r.optJSONObject("best")?.optString("name") ?: ""}")
                reloadData()
            } else toast("暂无可用测速数据，先测速一轮")
        }
    }

    private fun showSearchSheet() {
        sheet("搜索节点") { box, close ->
            val input = EditText(this).apply {
                hint = "节点名关键词"
                setText(searchQuery)
                setTextColor(t.text)
                setHintTextColor(t.textFaint)
                background = v.bg(t.cardAlt, 14, t.stroke)
                setPadding(v.dp(14), v.dp(12), v.dp(14), v.dp(12))
            }
            box.addView(input)
            box.addView(v.spacer(12))
            box.addView(v.primaryButton("搜索") {
                searchQuery = input.text.toString().trim()
                close(); renderPage()
            })
            if (searchQuery.isNotBlank()) {
                box.addView(v.spacer(8))
                box.addView(v.ghostButton("清除搜索") {
                    searchQuery = ""; close(); renderPage()
                })
            }
        }
    }

    private fun showHomeMenu() {
        sheet("更多") { box, close ->
            fun item(label: String, act: () -> Unit) {
                box.addView(v.navRow(label) { close(); act() })
            }
            item("优选分组（连最快）") { selectBest() }
            item("更新全部订阅") { updateSubscriptions() }
            item("测速全部节点") { startProbe(profiles.map { it.id }, "测速全部") }
            item("删除重复节点") { dedupeNodes() }
            item("清理不可用节点") { cleanDeadNodes() }
            item("清理测速结果") { clearProbeResults() }
            item("排序与外观") { showAppearanceSheet() }
            item("测速榜（WiFi / 移动双榜）") { showRankSheet() }
            item("配置（订阅管理）") { showConfigSheet() }
            item("分组管理") { showGroupManageSheet() }
            item("网络体检") { showNetCheckSheet() }
            item("工具") { showToolsSheet() }
            item("日志") { showLogSheet() }
        }
    }

    // ------------------------------------------------------------ 测速

    private fun startProbe(ids: List<Long>?, title: String) {
        if (probing) { toast("测速进行中"); return }
        val targets = ids ?: visibleProfiles().map { it.id }
        if (targets.isEmpty()) { toast("没有可测的节点"); return }
        probing = true
        val gen = ++probeGen
        probeDone = 0; probeTotal = targets.size; probeOk = 0
        renderSpeedBar()
        showSpeedSheet(title)
        probeJob = scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    NodeProbe.probeAll(profileIds = targets, report = true,
                        onProgress = { done, total, r ->
                            // 计数只在 UI 线程、且代次仍为本轮时更新：
                            // 旧任务在途回调不能污染新一轮状态（Duduplus 审查）。
                            val succeeded = r?.optBoolean("success") == true
                            runOnUiThread {
                                if (alive() && gen == probeGen && probing) {
                                    probeDone = done; probeTotal = total
                                    if (succeeded) probeOk++
                                    renderSpeedBar(); updateSpeedSheet()
                                }
                            }
                        })
                }.getOrNull()
            }
            if (gen != probeGen) return@launch // 已被停止/新一轮取代，不弹完成
            probing = false
            probeJob = null
            if (!alive()) return@launch
            val okCount = result?.optJSONArray("results")?.let { arr ->
                (0 until arr.length()).count { arr.optJSONObject(it)
                    ?.optBoolean("success") == true }
            } ?: probeOk
            toast("测速完成：$okCount/${targets.size} 可用")
            dismissSpeedSheet()
            reloadData()
        }
    }

    private fun stopProbe() {
        // NodeProbe 流水线在途任务靠超时收尾；取消协程不再启动新任务。
        // 先递增代次，旧协程收尾时不会再弹“测速完成”或覆盖新一轮状态。
        probeGen++
        probing = false
        probeJob?.cancel()
        probeJob = null
        // 协程取消不等于在途网络探测立即终止，如实告知。
        toast("已请求停止测速（在途探测可能等待超时）")
        dismissSpeedSheet()
        renderSpeedBar()
        reloadData()
    }

    /** onDestroy 清理：使旧测速回调失效、取消任务、关测速弹窗防泄漏。 */
    private fun disposeProbeUi() {
        probeGen++
        probing = false
        probeJob?.cancel()
        probeJob = null
        val dialog = speedDialog
        speedDialog = null
        speedSheetTexts = null
        dialog?.setOnDismissListener(null)
        if (dialog?.isShowing == true) runCatching { dialog.dismiss() }
    }

    private var speedSheetTexts: Triple<TextView, ProgressBar, TextView>? = null
    private var speedDialog: AlertDialog? = null

    private fun showSpeedSheet(title: String) {
        if (!alive()) return
        val box = v.vbox(20)
        box.background = v.bg(t.sheet, t.radiusSheet, t.stroke)
        box.addView(v.text(title, 17f, t.text, true))
        box.addView(v.spacer(6))
        box.addView(v.text("先快速筛掉死节点，再精测活的；可最小化后台跑",
            12f, t.textSub))
        box.addView(v.spacer(16))
        val progressText = v.numText("0 / $probeTotal", 22f, t.text)
        box.addView(progressText)
        box.addView(v.spacer(8))
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
            .apply {
                max = probeTotal.coerceAtLeast(1)
                progress = 0
                progressTintList = android.content.res.ColorStateList.valueOf(t.accent)
                progressBackgroundTintList =
                    android.content.res.ColorStateList.valueOf(t.cardAlt)
            }
        box.addView(bar, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, v.dp(8)))
        box.addView(v.spacer(8))
        val okText = v.text("可用 0", 13f, t.accent, true)
        box.addView(okText)
        box.addView(v.spacer(16))
        val row = v.hbox()
        row.addView(v.ghostButton("最小化") { dismissSpeedSheet() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(v.hSpacer(10))
        row.addView(v.ghostButton("停止测速", t.danger) { stopProbe() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(row)
        speedSheetTexts = Triple(progressText, bar, okText)
        val dialog = AlertDialog.Builder(this).setView(box).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setGravity(Gravity.BOTTOM)
        // 旧 dialog 的 dismiss 回调不能清掉后来创建的新 dialog 状态。
        dialog.setOnDismissListener {
            if (speedDialog === dialog) {
                speedSheetTexts = null
                speedDialog = null
            }
        }
        speedDialog = dialog
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.96).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun updateSpeedSheet() {
        val (progressText, bar, okText) = speedSheetTexts ?: return
        progressText.text = "$probeDone / $probeTotal"
        bar.max = probeTotal.coerceAtLeast(1)
        bar.progress = probeDone
        okText.text = "可用 $probeOk"
    }

    private fun dismissSpeedSheet() {
        // 先清字段再 dismiss，避免回调误清理之后创建的弹窗。
        val dialog = speedDialog
        speedDialog = null
        speedSheetTexts = null
        if (dialog?.isShowing == true) dialog.dismiss()
    }

    private fun renderSpeedBar() {
        val host = speedBarHost ?: return
        host.removeAllViews()
        if (!probing) return
        val bar = v.hbox()
        bar.background = v.bg(t.card, 999, t.stroke)
        bar.setPadding(v.dp(16), v.dp(9), v.dp(8), v.dp(9))
        bar.addView(v.text("⚡ 测速中 $probeDone/$probeTotal · 可用 $probeOk",
            13f, t.text, true), LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(v.ghostButton("停止", t.danger) { stopProbe() })
        val wrap = FrameLayout(this)
        wrap.setPadding(v.dp(16), v.dp(2), v.dp(16), v.dp(6))
        wrap.addView(bar)
        host.addView(wrap)
    }

    private fun showRankSheet() {
        sheet("测速榜") { box, close ->
            val ranking = runCatching { NodeProbe.ranking() }.getOrNull()
            if (ranking == null || ranking.length() == 0) {
                box.addView(v.text("还没有测速数据，先测速一轮", 14f, t.textSub))
                return@sheet
            }
            for (i in 0 until ranking.length()) {
                val e = ranking.optJSONObject(i) ?: continue
                val row = v.hbox()
                row.setPadding(v.dp(4), v.dp(9), v.dp(4), v.dp(9))
                row.addView(v.numText("${i + 1}", 14f, t.accent),
                    LinearLayout.LayoutParams(v.dp(34),
                        ViewGroup.LayoutParams.WRAP_CONTENT))
                row.addView(v.text(e.optString("name", "节点"), 14f)
                    .apply { maxLines = 1 },
                    LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                // ranking() 顶层字段：latencyMs/score/probes/successes/dead；
                // jitterMs 若后端带上则显示，没有就明示 —（不编数）
                val ms = if (e.has("latencyMs") && !e.isNull("latencyMs"))
                    e.optDouble("latencyMs", -1.0) else -1.0
                val jitter = if (e.has("jitterMs") && !e.isNull("jitterMs"))
                    e.optDouble("jitterMs", -1.0) else -1.0
                val dead = e.optBoolean("dead")
                val detail = buildString {
                    append(if (dead) "已失效 · " else "")
                    append("分 %.0f".format(e.optDouble("score")))
                    append(" · 抖动 ")
                    append(if (jitter >= 0) "${jitter.toInt()}ms" else "—")
                    append(" · ${e.optInt("successes")}/${e.optInt("probes")} 成功")
                }
                val texts = v.vbox()
                texts.addView(v.text(detail, 11f, if (dead) t.danger else t.textFaint))
                row.addView(texts)
                row.addView(v.hSpacer(8))
                row.addView(v.numText(
                    if (ms > 0) "${ms.toInt()}ms" else "—", 13f,
                    t.latencyColor(ms.toInt(), ms > 0)))
                box.addView(row)
            }
            box.addView(v.spacer(12))
            box.addView(v.primaryButton("连最快") { close(); selectBest() })
        }
    }

    // ------------------------------------------------------------ 节点详情/菜单

    private fun showNodeMenu(p: ProxyEntity) {
        val name = runCatching { p.displayName() }.getOrDefault("节点")
        sheet(name) { box, close ->
            fun item(label: String, danger: Boolean = false, act: () -> Unit) {
                box.addView(v.navRow(label, danger = danger) { close(); act() })
            }
            item("连接") { switchTo(p) }
            item("详情") { showNodeDetail(p) }
            item("测速") { startProbe(listOf(p.id), "单节点测速") }
            item("复制分享链接") { copyLink(p) }
            item("删除节点", danger = true) {
                confirm("删除节点", "确定删除「$name」？", "删除") {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            ProfileManager.deleteProfile(p.groupId, p.id)
                        }
                        toast("已删除")
                        reloadData()
                    }
                }
            }
        }
    }

    private fun showNodeDetail(p: ProxyEntity) {
        val name = runCatching { p.displayName() }.getOrDefault("节点")
        sheet(name) { box, close ->
            box.addView(v.text(
                "${p.displayType()} · ${groupName(p.groupId)} · " +
                    runCatching { p.displayAddress() }.getOrDefault(""),
                13f, t.textSub))
            box.addView(v.spacer(12))
            val stats = v.hbox()
            fun stat(label: String, value: String, color: Int = t.text): LinearLayout {
                val c = v.card(12, t.radiusNode)
                c.addView(v.text(label, 11f, t.textFaint))
                c.addView(v.spacer(4))
                c.addView(v.numText(value, 16f, color))
                return c
            }
            val ok = p.status == 1 && p.ping > 0
            stats.addView(stat("延迟",
                if (ok) "${p.ping}ms" else if (p.status == 3) "超时" else "未测",
                t.latencyColor(p.ping, ok)),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            stats.addView(v.hSpacer(10))
            stats.addView(stat("累计流量",
                ClViews.fmtBytes(p.tx + p.rx)),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            box.addView(stats)
            box.addView(v.spacer(12))
            // 双榜成绩
            val ranking = runCatching { NodeProbe.ranking() }.getOrNull()
            var boardText = "双榜：暂无数据，测速后按 WiFi / 移动分别排名"
            if (ranking != null) {
                for (i in 0 until ranking.length()) {
                    val e = ranking.optJSONObject(i) ?: continue
                    if (e.optLong("profileId") == p.id) {
                        boardText = "当前网络排名第 ${i + 1} · 综合分 " +
                            "%.1f".format(e.optDouble("score"))
                        break
                    }
                }
            }
            box.addView(v.text(boardText, 13f, t.textSub))
            box.addView(v.spacer(16))
            val row = v.hbox()
            row.addView(v.primaryButton("连接") { close(); switchTo(p) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(v.hSpacer(8))
            row.addView(v.ghostButton("测速") {
                close(); startProbe(listOf(p.id), "单节点测速")
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(v.hSpacer(8))
            row.addView(v.ghostButton("分享") { copyLink(p) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            box.addView(row)
        }
    }

    private fun copyLink(p: ProxyEntity) {
        val link = runCatching { if (p.haveLink()) p.toStdLink() else "" }
            .getOrDefault("")
        if (link.isBlank()) { toast("该节点没有可分享链接"); return }
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("chengliu-node", link))
        toast("链接已复制")
    }

    // ------------------------------------------------------------ 导入/清理

    private fun showImportSheet() {
        sheet("导入节点") { box, close ->
            val clip = (getSystemService(Context.CLIPBOARD_SERVICE)
                as ClipboardManager).primaryClip
                ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
            if (!clip.isNullOrBlank() && clip.contains("://")) {
                val banner = v.card(14, t.radiusNode)
                banner.background = v.bg(t.accentSoft, t.radiusNode, t.accent)
                banner.addView(v.text("检测到剪贴板里的节点链接，点此导入",
                    14f, t.text, true))
                banner.isClickable = true
                banner.setOnClickListener {
                    close()
                    scope.launch { importText(clip, "剪贴板导入") }
                }
                box.addView(banner)
                box.addView(v.spacer(12))
            }
            val input = EditText(this).apply {
                hint = "粘贴节点链接 / 订阅链接 / Clash、sing-box 配置"
                setTextColor(t.text)
                setHintTextColor(t.textFaint)
                background = v.bg(t.cardAlt, 14, t.stroke)
                setPadding(v.dp(14), v.dp(12), v.dp(14), v.dp(12))
                minLines = 3
                gravity = Gravity.TOP
            }
            box.addView(input)
            box.addView(v.spacer(12))
            box.addView(v.primaryButton("解析并预览") {
                val text = input.text.toString().trim()
                if (text.isBlank()) { toast("先粘贴内容"); return@primaryButton }
                close()
                scope.launch { importText(text, "手动导入") }
            })
            box.addView(v.spacer(8))
            box.addView(v.ghostButton("从文件导入") {
                close()
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    type = "*/*"
                    addCategory(Intent.CATEGORY_OPENABLE)
                }
                @Suppress("DEPRECATION")
                startActivityForResult(intent, REQ_IMPORT_FILE)
            })
            box.addView(v.spacer(8))
            box.addView(v.text(
                "支持 ss/vmess/vless/trojan/hysteria2/tuic/wireguard 单链、" +
                    "base64 订阅、Clash YAML、sing-box JSON、订阅链接。" +
                    "暂不支持扫码导入，请粘贴链接或从文件导入。",
                12f, t.textFaint))
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != Activity.RESULT_OK) return
        val uri: Uri = data?.data ?: return
        when (requestCode) {
            REQ_IMPORT_FILE -> scope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching {
                        contentResolver.openInputStream(uri)
                            ?.bufferedReader()?.readText()
                    }.getOrNull()
                }
                if (text.isNullOrBlank()) toast("文件读不到内容")
                else importText(text, "文件导入")
            }
            REQ_IMPORT_PRESET -> scope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching {
                        contentResolver.openInputStream(uri)
                            ?.bufferedReader()?.readText()
                    }.getOrNull()
                }
                val imported = text?.let { ClTheme.importJson(it) }
                if (imported == null) toast("预设文件不认识")
                else {
                    settings = imported
                    ClTheme.save(this@ChengliuActivity, settings)
                    applyTheme(); render()
                    toast("外观预设已导入")
                }
            }
        }
    }

    private suspend fun importText(text: String, source: String) {
        val trimmed = text.trim()
        // 订阅链接：建订阅组并更新
        if ((trimmed.startsWith("http://") || trimmed.startsWith("https://")) &&
            !trimmed.contains("\n")) {
            toast("正在拉取订阅…")
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val group = ProxyGroup(
                        name = source,
                        type = io.nekohasekai.sagernet.GroupType.SUBSCRIPTION,
                        subscription = io.nekohasekai.sagernet.database
                            .SubscriptionBean().apply {
                                link = trimmed
                                autoUpdate = true // 新订阅默认开自动更新
                                autoUpdateDelay = 360
                            },
                    )
                    val created = GroupManager.createGroup(group)
                    GroupUpdater.startUpdate(created, false)
                    true
                }.getOrDefault(false)
            }
            toast(if (ok) "订阅已添加，正在更新" else "订阅添加失败")
            reloadData()
            return
        }
        val beans = withContext(Dispatchers.IO) {
            runCatching { RawUpdater.parseRaw(trimmed) }.getOrNull()
        }
        if (beans.isNullOrEmpty()) {
            toast("没识别出节点，检查内容格式")
            return
        }
        if (!alive()) return
        sheet("导入预览") { box, close ->
            box.addView(v.text("识别到 ${beans.size} 个节点（$source）",
                15f, t.text, true))
            box.addView(v.spacer(8))
            for (bean in beans.take(8)) {
                box.addView(v.text("· ${bean.displayName()}", 13f, t.textSub)
                    .apply { maxLines = 1 })
            }
            if (beans.size > 8) box.addView(
                v.text("…等共 ${beans.size} 个", 13f, t.textFaint))
            box.addView(v.spacer(16))
            box.addView(v.primaryButton("确认导入") {
                close()
                scope.launch {
                    withContext(Dispatchers.IO) {
                        val gid = DataStore.selectedGroup
                        for (bean in beans) {
                            runCatching { ProfileManager.createProfile(gid, bean) }
                        }
                    }
                    toast("已导入 ${beans.size} 个节点")
                    reloadData()
                }
            })
        }
    }

    private fun updateSubscriptions() {
        val subs = groups.filter {
            it.type == io.nekohasekai.sagernet.GroupType.SUBSCRIPTION
        }
        if (subs.isEmpty()) { toast("没有订阅分组"); return }
        toast("正在更新 ${subs.size} 个订阅…")
        scope.launch {
            withContext(Dispatchers.IO) {
                for (g in subs) runCatching { GroupUpdater.startUpdate(g, false) }
            }
            reloadData()
        }
    }

    private fun dedupeNodes() {
        scope.launch {
            val removed = withContext(Dispatchers.IO) {
                val seen = HashSet<String>()
                var n = 0
                for (p in SagerDatabase.proxyDao.getAll()) {
                    val key = runCatching {
                        if (p.haveLink()) p.toStdLink() else "${p.type}:${p.displayAddress()}"
                    }.getOrDefault("${p.id}")
                    if (!seen.add(key)) {
                        ProfileManager.deleteProfile(p.groupId, p.id)
                        n++
                    }
                }
                n
            }
            toast(if (removed > 0) "已删 $removed 个重复节点" else "没有重复节点")
            reloadData()
        }
    }

    private fun cleanDeadNodes() {
        val dead = profiles.filter { it.status == 3 }
        if (dead.isEmpty()) { toast("没有不可用节点"); return }
        confirm("清理不可用节点", "将删除 ${dead.size} 个测速超时的节点，确定？",
            "删除") {
            scope.launch {
                withContext(Dispatchers.IO) {
                    for (p in dead) ProfileManager.deleteProfile(p.groupId, p.id)
                }
                toast("已清理 ${dead.size} 个")
                reloadData()
            }
        }
    }

    private fun clearProbeResults() {
        scope.launch {
            withContext(Dispatchers.IO) {
                for (p in SagerDatabase.proxyDao.getAll()) {
                    if (p.status != 0 || p.ping != 0) {
                        p.status = 0; p.ping = 0
                        ProfileManager.updateProfile(p)
                    }
                }
            }
            toast("测速结果已清理")
            reloadData()
        }
    }

    // ------------------------------------------------------------ 分流

    private fun routePage(): View {
        val col = v.vbox()
        col.setPadding(v.dp(t.pagePad), v.dp(14), v.dp(t.pagePad), v.dp(8))
        col.addView(v.text("分流", 22f, t.text, true))
        col.addView(v.spacer(14))
        val body = v.vbox()
        // 出站模式
        body.addView(v.sectionTitle("出站模式"))
        val modeCard = v.card(14)
        val modes = listOf("规则" to 0, "全局" to 1, "直连" to 2)
        val modeRow = v.hbox()
        for ((label, value) in modes) {
            val sel = outboundMode == value
            val item = v.text(label, 15f, if (sel) t.onAccent else t.textSub,
                sel, Gravity.CENTER).apply {
                setPadding(v.dp(6), v.dp(11), v.dp(6), v.dp(11))
                background = v.bg(if (sel) t.accent else t.cardAlt, 999,
                    if (sel) 0 else t.stroke)
                isClickable = true
                setOnClickListener { setOutboundMode(value, label) }
            }
            modeRow.addView(item, LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            modeRow.addView(v.hSpacer(8))
        }
        modeCard.addView(modeRow)
        modeCard.addView(v.spacer(8))
        modeCard.addView(v.text(
            when (outboundMode) {
                1 -> "全部流量走当前节点（DataStore.globalMode）"
                2 -> "全部流量直连：置顶全匹配直连规则生效，不走节点"
                else -> "按规则集分流：国内直连、国外走节点"
            }, 12f, t.textSub))
        body.addView(modeCard)
        body.addView(v.spacer(14))
        // 策略组 = 分组
        body.addView(v.sectionTitle("策略组"))
        val groupCard = v.card(6)
        if (groups.isEmpty()) {
            groupCard.addView(v.text("暂无分组", 14f, t.textSub).apply {
                setPadding(v.dp(12), v.dp(12), v.dp(12), v.dp(12))
            })
        }
        groups.forEachIndexed { idx, g ->
            val inGroup = profiles.filter { it.groupId == g.id }
            val best = inGroup.filter { it.status == 1 && it.ping > 0 }
                .minByOrNull { it.ping }
            groupCard.addView(v.navRow(
                g.name ?: "未分组",
                "${inGroup.size} 节点" + (best?.let { " · 最快 ${it.ping}ms" } ?: ""),
            ) { showGroupSheet(g) })
            if (idx < groups.size - 1) groupCard.addView(v.divider())
        }
        body.addView(groupCard)
        body.addView(v.spacer(14))
        body.addView(v.sectionTitle("规则与网络"))
        val netCard = v.card(6)
        netCard.addView(v.switchRow("绕过局域网", "局域网地址直连",
            DataStore.bypassLan) { DataStore.bypassLan = it })
        netCard.addView(v.divider())
        netCard.addView(v.switchRow("按应用代理",
            if (DataStore.bypass) "名单内应用绕过代理直连"
            else "只有名单内应用走节点",
            DataStore.proxyApps) { DataStore.proxyApps = it; renderPage() })
        netCard.addView(v.divider())
        netCard.addView(v.navRow("按应用代理名单",
            "${DataStore.individual.split("\n").count { it.isNotBlank() }} 个应用 · " +
                if (DataStore.bypass) "绕过模式" else "只走模式") {
            showPerAppSheet()
        })
        netCard.addView(v.divider())
        netCard.addView(v.navRow("远程 DNS", DataStore.remoteDns) {
            showTextEditSheet("远程 DNS", DataStore.remoteDns) {
                DataStore.remoteDns = it; renderPage()
            }
        })
        netCard.addView(v.divider())
        netCard.addView(v.navRow("直连 DNS", DataStore.directDns) {
            showTextEditSheet("直连 DNS", DataStore.directDns) {
                DataStore.directDns = it; renderPage()
            }
        })
        netCard.addView(v.divider())
        netCard.addView(v.switchRow("FakeDNS", "提升分流命中与速度",
            DataStore.enableFakeDns) { DataStore.enableFakeDns = it })
        netCard.addView(v.divider())
        netCard.addView(v.switchRow("局域网共享", "允许局域网设备使用本机代理",
            DataStore.allowAccess) { DataStore.allowAccess = it })
        if (!simpleMode) {
            body.addView(netCard)
            body.addView(v.spacer(14))
            body.addView(v.sectionTitle("配置与规则"))
            val cfgCard = v.card(6)
            cfgCard.addView(v.navRow("配置（订阅管理）",
                "${groups.count { it.type == io.nekohasekai.sagernet.GroupType.SUBSCRIPTION }} 个订阅") {
                showConfigSheet()
            })
            cfgCard.addView(v.divider())
            cfgCard.addView(v.navRow("分组管理", "${groups.size} 组") {
                showGroupManageSheet()
            })
            cfgCard.addView(v.divider())
            cfgCard.addView(v.navRow("路由规则与测试器") { showRouteRulesSheet() })
            cfgCard.addView(v.divider())
            cfgCard.addView(v.navRow("网络体检") { showNetCheckSheet() })
            body.addView(cfgCard)
        } else {
            body.addView(v.text("简洁模式已开启，高级分流项已收起（设置里可关）",
                12f, t.textFaint))
        }
        body.addView(v.spacer(28))
        col.addView(v.scroll(body), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return col
    }

    private fun showGroupSheet(g: ProxyGroup, showAll: Boolean = false) {
        sheet(g.name ?: "未分组") { box, close ->
            val inGroup = profiles.filter { it.groupId == g.id }
                .sortedBy { if (it.ping > 0) it.ping else Int.MAX_VALUE }
            box.addView(v.text("${inGroup.size} 个节点", 13f, t.textSub))
            box.addView(v.spacer(8))
            val shown = if (showAll) inGroup else inGroup.take(30)
            for (p in shown) {
                val row = v.hbox()
                row.setPadding(v.dp(4), v.dp(9), v.dp(4), v.dp(9))
                row.addView(v.text(
                    runCatching { p.displayName() }.getOrDefault("节点"), 14f)
                    .apply { maxLines = 1 },
                    LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                if (p.id == DataStore.selectedProxy)
                    row.addView(v.text("✓ ", 14f, t.accent, true))
                row.addView(latencyView(p))
                row.isClickable = true
                row.setOnClickListener { close(); switchTo(p) }
                box.addView(row)
            }
            if (!showAll && inGroup.size > 30) {
                box.addView(v.spacer(8))
                box.addView(v.text(
                    "仅显示前 30 个，共 ${inGroup.size} 个", 12f, t.textFaint))
                box.addView(v.spacer(8))
                box.addView(v.ghostButton("显示全部 ${inGroup.size} 个") {
                    close(); showGroupSheet(g, showAll = true)
                })
            }
            box.addView(v.spacer(12))
            box.addView(v.primaryButton("测速本组") {
                close(); startProbe(inGroup.map { it.id }, "测速 ${g.name ?: ""}")
            })
            if (g.type == io.nekohasekai.sagernet.GroupType.SUBSCRIPTION) {
                box.addView(v.spacer(8))
                box.addView(v.ghostButton("更新订阅") {
                    close()
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            runCatching { GroupUpdater.startUpdate(g, true) }
                        }
                        toast("订阅更新中")
                        reloadData()
                    }
                })
            }
        }
    }

    private fun showTextEditSheet(title: String, current: String,
                                  onSave: (String) -> Unit) {
        sheet(title) { box, close ->
            val input = EditText(this).apply {
                setText(current)
                setTextColor(t.text)
                background = v.bg(t.cardAlt, 14, t.stroke)
                setPadding(v.dp(14), v.dp(12), v.dp(14), v.dp(12))
            }
            box.addView(input)
            box.addView(v.spacer(12))
            box.addView(v.primaryButton("保存") {
                close(); onSave(input.text.toString().trim())
            })
        }
    }

    // ------------------------------------------------------------ 助手

    private fun assistantPage(): View {
        val col = v.vbox()
        col.setPadding(v.dp(t.pagePad), v.dp(14), v.dp(t.pagePad), v.dp(8))
        col.addView(v.text("助手", 22f, t.text, true))
        col.addView(v.spacer(14))
        val body = v.vbox()
        val status = v.card(16)
        val paired = AssistantStore.paired
        val connState = AssistantLink.connectionState
        val pending = pendingConfirmCount()
        status.addView(v.text(
            when {
                !paired -> "○ 未配对，去设置里完成配对"
                connState == AssistantLink.ConnectionState.CONNECTED ->
                    "● 助手在线，可推送节点与远程操作"
                connState == AssistantLink.ConnectionState.CONNECTING ->
                    "◌ 已配对，正在连接助手…"
                connState == AssistantLink.ConnectionState.RECONNECTING ->
                    "◌ 已配对，与助手断开，正在重连…"
                else -> "○ 已配对，助手当前离线（要求会排队补发）"
            },
            14f, if (paired &&
                connState == AssistantLink.ConnectionState.CONNECTED) t.accent
            else t.textSub, true))
        if (pending > 0) {
            status.addView(v.spacer(6))
            status.addView(v.badge("待你确认 $pending 项（见下方任务卡）", t.warn))
        }
        status.addView(v.spacer(6))
        status.addView(v.text(
            "推送节点 ${profiles.count { AssistantStore.nodeIdForProfile(it.id) != null }} 个" +
                " · 全部操作留日志、可撤销",
            12f, t.textSub))
        body.addView(status)
        body.addView(v.spacer(12))
        // 提要求
        val askCard = v.card(14)
        val input = EditText(this).apply {
            hint = "给助手提要求，如：找日本家宽 / 清理死节点"
            setTextColor(t.text)
            setHintTextColor(t.textFaint)
            background = v.bg(t.cardAlt, 14, t.stroke)
            setPadding(v.dp(14), v.dp(12), v.dp(14), v.dp(12))
            minLines = 2
            gravity = Gravity.TOP
            if (chatDraft.isNotEmpty()) {
                setText(chatDraft)
                setSelection(chatDraft.length)
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(c: CharSequence?, a: Int, b: Int, d: Int) {}
                override fun onTextChanged(c: CharSequence?, a: Int, b: Int, d: Int) {
                    chatDraft = c?.toString() ?: ""
                }
                override fun afterTextChanged(e: Editable?) {}
            })
        }
        assistantInputRef = input
        askCard.addView(input)
        askCard.addView(v.spacer(10))
        val chips = v.hbox()
        for (c in listOf("全部测速", "清理死节点", "找日本节点", "诊断连接")) {
            chips.addView(v.chip(c, false) { input.setText(c) })
        }
        val hs = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chips)
        }
        askCard.addView(hs)
        askCard.addView(v.spacer(10))
        askCard.addView(v.primaryButton("发送给助手") {
            val text = input.text.toString().trim()
            if (text.isBlank()) { toast("先写要求"); return@primaryButton }
            input.setText("")
            chatDraft = ""
            scope.launch {
                val r = withContext(Dispatchers.IO) {
                    runCatching { AssistantLink.sendRequest(text) }.getOrNull()
                }
                toast(when {
                    r?.ok == true -> "已发送，助手干活中"
                    r?.queued == true -> "离线已排队，上线自动补发"
                    else -> "发送失败：${r?.error ?: "未配对"}"
                })
                renderPage()
            }
        })
        body.addView(askCard)
        body.addView(v.spacer(14))
        body.addView(v.sectionTitle("任务与对话"))
        val messages = runCatching { ChatStore.list(60) }.getOrDefault(emptyList())
        if (messages.isEmpty()) {
            body.addView(v.text("暂无记录，提个要求试试", 13f, t.textSub))
        }
        for (m in messages.takeLast(30)) {
            body.addView(chatBubble(m))
            body.addView(v.spacer(8))
        }
        body.addView(v.spacer(6))
        body.addView(v.sectionTitle("操作日志"))
        val logs = runCatching { AssistantLog.list(20) }.getOrDefault(emptyList())
        if (logs.isEmpty()) {
            body.addView(v.text("暂无远程操作记录", 13f, t.textSub))
        }
        val logCard = v.card(6)
        logs.forEachIndexed { idx, e ->
            val row = v.vbox()
            row.setPadding(v.dp(14), v.dp(10), v.dp(14), v.dp(10))
            row.addView(v.text(e.summary, 13f).apply { maxLines = 2 })
            row.addView(v.text(
                "${fmtTime(e.ts)} · ${e.kind} · ${e.result}", 11f, t.textFaint))
            logCard.addView(row)
            if (idx < logs.size - 1) logCard.addView(v.divider())
        }
        if (logs.isNotEmpty()) body.addView(logCard)
        body.addView(v.spacer(28))
        col.addView(v.scroll(body), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return col
    }

    private fun chatBubble(m: ChatStore.ChatMessage): View {
        val mine = m.role == ChatStore.ROLE_USER
        val card = v.card(12, t.radiusNode)
        if (mine) card.background = v.bg(t.accentSoft, t.radiusNode, t.accent)
        val head = when (m.kind) {
            ChatStore.KIND_TASK -> "任务 · ${m.status}"
            ChatStore.KIND_RESULT_CARD -> "结果"
            else -> if (mine) "我" else "助手"
        }
        card.addView(v.text("$head · ${fmtTime(m.ts)}", 11f,
            if (mine) t.accent else t.blue, true))
        card.addView(v.spacer(4))
        if (m.text.isNotBlank()) card.addView(v.text(m.text, 14f))
        for (line in m.progress) {
            card.addView(v.text("· $line", 12f, t.textSub))
        }
        if (m.status == "needs_confirmation" && m.taskId != null) {
            card.addView(v.spacer(10))
            val row = v.hbox()
            row.addView(v.primaryButton("同意执行") {
                scope.launch {
                    withContext(Dispatchers.IO) {
                        runCatching { AssistantLink.confirmTask(m.taskId, true) }
                    }
                    renderPage()
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(v.hSpacer(8))
            row.addView(v.ghostButton("拒绝", t.danger) {
                scope.launch {
                    withContext(Dispatchers.IO) {
                        runCatching { AssistantLink.confirmTask(m.taskId, false) }
                    }
                    renderPage()
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            card.addView(row)
        }
        return card
    }

    private fun fmtTime(ts: Long): String =
        SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(ts))

    // ------------------------------------------------------------ 设置

    private fun settingsPage(): View {
        val col = v.vbox()
        col.setPadding(v.dp(t.pagePad), v.dp(14), v.dp(t.pagePad), v.dp(8))
        col.addView(v.text("设置", 22f, t.text, true))
        col.addView(v.spacer(14))
        val body = v.vbox()
        // 外观中心入口（首卡）
        val appearance = v.card(16)
        appearance.background = v.bg(t.accentSoft, t.radiusCard, t.accent)
        val aRow = v.hbox()
        val aTexts = v.vbox()
        aTexts.addView(v.text("外观中心", 16f, t.text, true))
        aTexts.addView(v.text(
            "当前预设「${settings.presetName}」· 明暗/强调色/布局/底栏/壁纸全可调",
            12f, t.textSub))
        aRow.addView(aTexts, LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        aRow.addView(v.text("›", 20f, t.accent, true))
        appearance.addView(aRow)
        appearance.isClickable = true
        appearance.setOnClickListener { showAppearanceSheet() }
        body.addView(appearance)
        body.addView(v.spacer(14))

        body.addView(v.sectionTitle("连接"))
        val conn = v.card(6)
        conn.addView(v.navRow("服务模式",
            if (DataStore.serviceMode == Key.MODE_VPN) "VPN" else "仅代理") {
            sheet("服务模式") { box, close ->
                box.addView(v.navRow("VPN（推荐）",
                    if (DataStore.serviceMode == Key.MODE_VPN) "当前" else null) {
                    DataStore.serviceMode = Key.MODE_VPN; close(); renderPage()
                })
                box.addView(v.navRow("仅代理（不接管系统流量）",
                    if (DataStore.serviceMode != Key.MODE_VPN) "当前" else null) {
                    DataStore.serviceMode = Key.MODE_PROXY; close(); renderPage()
                })
            }
        })
        conn.addView(v.divider())
        conn.addView(v.switchRow("流量嗅探", "识别域名提升分流准确率",
            DataStore.trafficSniffing > 0) {
            DataStore.trafficSniffing = if (it) 1 else 0
        })
        conn.addView(v.divider())
        conn.addView(v.switchRow("网络切换重置连接", null,
            DataStore.networkChangeResetConnections) {
            DataStore.networkChangeResetConnections = it
        })
        body.addView(conn)
        body.addView(v.spacer(14))

        body.addView(v.sectionTitle("助手"))
        val asst = v.card(6)
        asst.addView(v.navRow("配对状态",
            if (AssistantStore.paired) "已配对" else "未配对") {
            showPairSheet()
        })
        asst.addView(v.divider())
        asst.addView(v.navRow("助手服务器地址", effectiveServerUrl()) {
            showServerUrlSheet { renderPage() }
        })
        asst.addView(v.divider())
        asst.addView(v.navRow("操作日志") { tab = Tab.ASSISTANT; render() })
        if (AssistantStore.paired) {
            asst.addView(v.divider())
            asst.addView(v.navRow("撤销助手权限", danger = true) {
                confirm("撤销助手权限",
                    "撤销后助手不能再推送节点和远程操作，可重新配对恢复。",
                    "撤销") {
                    scope.launch {
                        val r = withContext(Dispatchers.IO) {
                            runCatching { AssistantLink.revokeAssistant() }.getOrNull()
                        }
                        toast(when {
                            r?.ok == true && r.error == null -> "已撤销，服务端已同步"
                            r?.ok == true -> "本地已撤销（服务端通知失败：${r.error}）"
                            else -> "撤销失败"
                        })
                        render()
                    }
                }
            })
        }
        body.addView(asst)
        body.addView(v.spacer(14))

        body.addView(v.sectionTitle("数据"))
        val data = v.card(6)
        data.addView(v.navRow("导出全部节点链接") { exportAllLinks() })
        data.addView(v.divider())
        data.addView(v.navRow("更新全部订阅") { updateSubscriptions() })
        data.addView(v.divider())
        data.addView(plainRow("节点总数", "${profiles.size} 个 · ${groups.size} 组"))
        body.addView(data)
        body.addView(v.spacer(14))

        body.addView(v.sectionTitle("界面"))
        val uiCard = v.card(6)
        uiCard.addView(v.switchRow("简洁模式", "隐藏高级入口，首页只留开关与节点",
            simpleMode) { simpleMode = it; render() })
        body.addView(uiCard)
        body.addView(v.spacer(14))

        if (!simpleMode) {
            body.addView(v.sectionTitle("工具与诊断"))
            val toolCard = v.card(6)
            toolCard.addView(v.navRow("配置（订阅管理）") { showConfigSheet() })
            toolCard.addView(v.divider())
            toolCard.addView(v.navRow("分组管理") { showGroupManageSheet() })
            toolCard.addView(v.divider())
            toolCard.addView(v.navRow("路由规则与测试器") { showRouteRulesSheet() })
            toolCard.addView(v.divider())
            toolCard.addView(v.navRow("网络体检") { showNetCheckSheet() })
            toolCard.addView(v.divider())
            toolCard.addView(v.navRow("工具") { showToolsSheet() })
            toolCard.addView(v.divider())
            toolCard.addView(v.navRow("日志") { showLogSheet() })
            body.addView(toolCard)
            body.addView(v.spacer(14))
        }

        body.addView(v.sectionTitle("关于"))
        val about = v.card(6)
        about.addView(v.navRow("文档与关于", "使用说明 · 版本 · 许可") {
            showAboutSheet()
        })
        about.addView(v.divider())
        about.addView(plainRow("版本",
            runCatching {
                packageManager.getPackageInfo(packageName, 0).versionName
            }.getOrDefault("-")))
        body.addView(about)
        body.addView(v.spacer(28))
        col.addView(v.scroll(body), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return col
    }

    private fun showPairSheet() {
        sheet("助手配对") { box, close ->
            box.addView(v.navRow("助手服务器地址", effectiveServerUrl()) {
                close(); showServerUrlSheet { showPairSheet() }
            })
            box.addView(v.spacer(10))
            if (AssistantStore.paired) {
                box.addView(v.text("已与助手配对，推送与远程操作可用。",
                    14f, t.textSub))
                box.addView(v.spacer(12))
                box.addView(v.ghostButton("重新配对") {
                    close(); showPairInput()
                })
            } else {
                box.addView(v.text(
                    "在主聊天里让助手生成配对码，填到这里完成配对。",
                    14f, t.textSub))
                box.addView(v.spacer(12))
                box.addView(v.primaryButton("输入配对码") {
                    close(); showPairInput()
                })
            }
        }
    }

    private fun showPairInput() {
        sheet("输入配对码") { box, close ->
            val input = EditText(this).apply {
                hint = "配对码"
                setTextColor(t.text)
                setHintTextColor(t.textFaint)
                background = v.bg(t.cardAlt, 14, t.stroke)
                setPadding(v.dp(14), v.dp(12), v.dp(14), v.dp(12))
            }
            box.addView(input)
            box.addView(v.spacer(10))
            box.addView(v.text("服务器：${effectiveServerUrl()}（设置页可改）",
                12f, t.textFaint))
            box.addView(v.spacer(12))
            box.addView(v.primaryButton("配对") {
                val code = input.text.toString().trim()
                if (code.isBlank()) { toast("先填配对码"); return@primaryButton }
                close()
                scope.launch {
                    val r = withContext(Dispatchers.IO) {
                        runCatching { AssistantLink.pair(code) }.getOrNull()
                    }
                    toast(if (r?.ok == true) "配对成功"
                        else "配对失败：${r?.error ?: "网络问题"}")
                    AssistantService.start(this@ChengliuActivity)
                    renderPage()
                }
            })
        }
    }

    private fun exportAllLinks() {
        val links = profiles.mapNotNull {
            runCatching { if (it.haveLink()) it.toStdLink() else null }.getOrNull()
        }
        if (links.isEmpty()) { toast("没有可导出的节点"); return }
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("chengliu-nodes",
            links.joinToString("\n")))
        toast("已复制 ${links.size} 条节点链接到剪贴板")
    }

    // ------------------------------------------------------------ 外观中心（从零重做）

    private fun updateSettings(new: ClTheme.Settings, rerender: Boolean = true) {
        settings = new
        ClTheme.save(this, settings)
        applyTheme()
        if (rerender) render()
    }

    private fun showAppearanceSheet() {
        sheet("外观中心") { box, close ->
            // 实时预览：迷你首页 mock，随当前 token 即时呈现（示例数据，非真实流量）
            box.addView(v.text("示例预览（图中数字为示例，非真实数据）",
                12f, t.textFaint))
            box.addView(v.spacer(6))
            box.addView(appearancePreview())
            box.addView(v.spacer(14))

            box.addView(v.sectionTitle("预设"))
            val presetRow = v.hbox()
            for ((name, preset) in ClTheme.presets) {
                presetRow.addView(v.chip(name, settings.presetName == name) {
                    close()
                    updateSettings(preset)
                    showAppearanceSheet()
                })
            }
            box.addView(presetRow)
            val mine = ClTheme.myPresets(this)
            if (mine.isNotEmpty()) {
                box.addView(v.spacer(8))
                val mineRow = v.hbox()
                for ((name, preset) in mine) {
                    mineRow.addView(v.chip("★$name", settings.presetName == name) {
                        close()
                        updateSettings(preset)
                        showAppearanceSheet()
                    })
                }
                box.addView(mineRow)
            }
            box.addView(v.spacer(12))

            fun <E : Enum<E>> enumRow(
                title: String, options: List<Pair<String, E>>, current: E,
                apply: (E) -> ClTheme.Settings,
            ) {
                box.addView(v.sectionTitle(title))
                val row = v.hbox()
                for ((label, value) in options) {
                    row.addView(v.chip(label, value == current) {
                        close()
                        updateSettings(apply(value).copy(presetName = "自定义"))
                        showAppearanceSheet()
                    })
                }
                val hs = HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(row)
                }
                box.addView(hs)
                box.addView(v.spacer(10))
            }

            enumRow("明暗", listOf(
                "深色" to ClTheme.Mode.DARK, "浅色" to ClTheme.Mode.LIGHT,
                "跟随系统" to ClTheme.Mode.SYSTEM), settings.mode) {
                settings.copy(mode = it)
            }
            box.addView(v.sectionTitle("强调色"))
            val accentRow = v.hbox()
            for ((name, color) in ClTheme.accentChoices) {
                val dot = v.text(if (settings.accent == color) "✓" else "",
                    14f, t.onAccent, true, Gravity.CENTER).apply {
                    background = v.circleBg(color)
                    isClickable = true
                    contentDescription = name
                    setOnClickListener {
                        close()
                        updateSettings(settings.copy(accent = color,
                            presetName = "自定义"))
                        showAppearanceSheet()
                    }
                }
                accentRow.addView(dot, LinearLayout.LayoutParams(v.dp(40), v.dp(40))
                    .apply { marginEnd = v.dp(10) })
            }
            box.addView(accentRow)
            box.addView(v.spacer(12))
            enumRow("节点布局", listOf(
                "双列卡片" to ClTheme.NodeLayout.DOUBLE,
                "单列卡片" to ClTheme.NodeLayout.SINGLE,
                "紧凑列表" to ClTheme.NodeLayout.COMPACT), settings.nodeLayout) {
                settings.copy(nodeLayout = it)
            }
            enumRow("底栏样式", listOf(
                "悬浮胶囊" to ClTheme.BottomBar.FLOATING,
                "贴底" to ClTheme.BottomBar.DOCKED,
                "隐藏" to ClTheme.BottomBar.HIDDEN), settings.bottomBar) {
                settings.copy(bottomBar = it)
            }
            enumRow("状态卡", listOf(
                "标准卡" to ClTheme.StatusCard.STANDARD,
                "迷你条" to ClTheme.StatusCard.MINI,
                "大按钮" to ClTheme.StatusCard.BIG_BUTTON), settings.statusCard) {
                settings.copy(statusCard = it)
            }
            box.addView(v.sectionTitle("节点排序"))
            val sortRow = v.hbox()
            for ((label, value) in listOf("延迟" to 0, "名称" to 1, "最近" to 2)) {
                sortRow.addView(v.chip(label, sortMode == value) {
                    sortMode = value; close(); render(); showAppearanceSheet()
                })
            }
            box.addView(sortRow)
            box.addView(v.spacer(10))
            enumRow("壁纸", listOf(
                "无" to ClTheme.Wallpaper.NONE,
                "极光" to ClTheme.Wallpaper.AURORA,
                "晚霞" to ClTheme.Wallpaper.SUNSET,
                "深海" to ClTheme.Wallpaper.OCEAN), settings.wallpaper) {
                settings.copy(wallpaper = it)
            }

            fun sliderRow(title: String, value: Float, min: Float, max: Float,
                          fmt: (Float) -> String,
                          apply: (Float) -> ClTheme.Settings) {
                val label = v.text("$title · ${fmt(value)}", 14f)
                box.addView(label)
                val seek = android.widget.SeekBar(this).apply {
                    this.max = 100
                    progress = ((value - min) / (max - min) * 100).toInt()
                    progressTintList =
                        android.content.res.ColorStateList.valueOf(t.accent)
                    thumbTintList =
                        android.content.res.ColorStateList.valueOf(t.accent)
                    setOnSeekBarChangeListener(
                        object : android.widget.SeekBar.OnSeekBarChangeListener {
                            override fun onProgressChanged(
                                sb: android.widget.SeekBar?, p: Int, fromUser: Boolean) {
                                if (!fromUser) return
                                val nv = min + (max - min) * p / 100f
                                label.text = "$title · ${fmt(nv)}"
                            }
                            override fun onStartTrackingTouch(
                                sb: android.widget.SeekBar?) {}
                            override fun onStopTrackingTouch(
                                sb: android.widget.SeekBar?) {
                                val nv = min + (max - min) *
                                    (sb?.progress ?: 0) / 100f
                                close()
                                updateSettings(apply(nv)
                                    .copy(presetName = "自定义"))
                                showAppearanceSheet()
                            }
                        })
                }
                box.addView(seek)
                box.addView(v.spacer(8))
            }
            sliderRow("壁纸强度", settings.wallpaperBlur.toFloat(), 0f, 100f,
                { "${it.toInt()}%" }) {
                settings.copy(wallpaperBlur = it.toInt())
            }
            sliderRow("字体大小", settings.fontScale, 0.85f, 1.25f,
                { "%.2f×".format(it) }) {
                settings.copy(fontScale = it)
            }
            sliderRow("界面密度", settings.density, 0.85f, 1.2f,
                { "%.2f×".format(it) }) {
                settings.copy(density = it)
            }

            // “减少动效”开关已删除：界面本无动画，留着是假功能
            val toggles = v.card(6)
            toggles.addView(v.switchRow("延迟显示为信号格", null,
                settings.latencyAsSignal) {
                updateSettings(settings.copy(latencyAsSignal = it,
                    presetName = "自定义"))
            })
            box.addView(toggles)
            box.addView(v.spacer(14))

            box.addView(v.primaryButton("保存为我的预设") {
                close()
                showSavePresetSheet()
            })
            box.addView(v.spacer(8))
            val row = v.hbox()
            row.addView(v.ghostButton("导出预设") {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE)
                    as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("chengliu-preset",
                    ClTheme.exportJson(settings)))
                toast("预设 JSON 已复制到剪贴板")
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(v.hSpacer(8))
            row.addView(v.ghostButton("导入预设") {
                close()
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    type = "*/*"
                    addCategory(Intent.CATEGORY_OPENABLE)
                }
                @Suppress("DEPRECATION")
                startActivityForResult(intent, REQ_IMPORT_PRESET)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            box.addView(row)
        }
    }

    private fun appearancePreview(): View {
        val mock = v.vbox(14)
        mock.background = wallpaperBg().apply { cornerRadius = v.dp(20).toFloat() }
        val inner = v.card(12, t.radiusNode)
        val row = v.hbox()
        val texts = v.vbox()
        texts.addView(v.text("● 已连接", 12f, t.accent, true))
        texts.addView(v.numText("↓ 128.4 MB", 17f, t.text))
        row.addView(texts, LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(v.text("➤", 20f, t.onAccent, true, Gravity.CENTER).apply {
            background = v.circleBg(t.accent)
        }, LinearLayout.LayoutParams(v.dp(48), v.dp(48)))
        inner.addView(row)
        mock.addView(inner)
        mock.addView(v.spacer(8))
        val nodes = v.hbox()
        for ((name, ms) in listOf("🇭🇰 香港 01" to 87, "🇯🇵 日本 01" to 142)) {
            val c = v.card(10, t.radiusNode)
            c.addView(v.text(name, 12f).apply { maxLines = 1 })
            c.addView(v.numText("⚡${ms}ms", 12f, t.latencyColor(ms, true)))
            nodes.addView(c, LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            nodes.addView(v.hSpacer(8))
        }
        mock.addView(nodes)
        return mock
    }

    private fun showSavePresetSheet() {
        sheet("保存为我的预设") { box, close ->
            val input = EditText(this).apply {
                hint = "预设名，如：我的澄夜"
                setTextColor(t.text)
                setHintTextColor(t.textFaint)
                background = v.bg(t.cardAlt, 14, t.stroke)
                setPadding(v.dp(14), v.dp(12), v.dp(14), v.dp(12))
            }
            box.addView(input)
            box.addView(v.spacer(12))
            box.addView(v.primaryButton("保存") {
                val name = input.text.toString().trim()
                if (name.isBlank()) { toast("先起个名"); return@primaryButton }
                ClTheme.saveMyPreset(this@ChengliuActivity, name, settings)
                settings = settings.copy(presetName = name)
                ClTheme.save(this@ChengliuActivity, settings)
                close()
                toast("已保存预设「$name」")
                render()
            })
        }
    }

    // ------------------------------------------------------------ 服务回调

    override fun stateChanged(state: BaseService.State, profileName: String?,
                              msg: String?) {
        serviceState = state
        DataStore.serviceState = state
        runOnUiThread { if (alive() && tab == Tab.HOME) renderPage() }
    }

    @Volatile private var lastSpeedRender = 0L

    override fun cbSpeedUpdate(stats: SpeedDisplayData) {
        speed = stats
        val now = System.currentTimeMillis()
        if (now - lastSpeedRender < 1000) return
        lastSpeedRender = now
        // 只更新状态卡数字，不整页重绘，保住节点列表滚动位置
        runOnUiThread {
            if (!alive() || tab != Tab.HOME) return@runOnUiThread
            speedUpRef?.takeIf { it.parent != null }?.text =
                ClViews.fmtBytes(stats.txTotal)
            speedDownRef?.takeIf { it.parent != null }?.text =
                ClViews.fmtBytes(stats.rxTotal)
            speedRateRef?.takeIf { it.parent != null }?.text = when {
                serviceState.connected ->
                    "↑ ${ClViews.fmtRate(stats.txRateProxy)}   " +
                        "↓ ${ClViews.fmtRate(stats.rxRateProxy)}"
                serviceState == BaseService.State.Connecting -> "正在连接…"
                serviceState == BaseService.State.Stopping -> "正在断开…"
                else -> "点右侧按钮连接"
            }
        }
    }

    override fun onServiceConnected(service: ISagerNetService) {
        runCatching { serviceState = BaseService.State.values()[service.state] }
        runOnUiThread { if (alive()) renderPage() }
    }

    override fun onServiceDisconnected() {
        serviceState = BaseService.State.Idle
        runOnUiThread { if (alive() && tab == Tab.HOME) renderPage() }
    }

    override fun missingPlugin(profileName: String, pluginName: String) {
        runOnUiThread { toast("节点 $profileName 缺少插件 $pluginName") }
    }

    // ------------------------------------------------------------ 出站模式 / 服务器地址 / 按应用代理

    private fun effectiveServerUrl(): String {
        val raw = runCatching { AssistantStore.serverUrl }.getOrDefault("")
        return if (raw.isBlank() || raw.contains("example.invalid"))
            DEFAULT_SERVER_URL else raw
    }

    private fun ensureServerUrlDefault() {
        runCatching {
            val raw = AssistantStore.serverUrl
            if (raw.isBlank() || raw.contains("example.invalid")) {
                AssistantStore.serverUrl = DEFAULT_SERVER_URL
            }
        }
    }

    private fun showServerUrlSheet(after: () -> Unit) {
        sheet("助手服务器地址") { box, close ->
            box.addView(v.text(
                "助手后端地址，配对与推送都走这里。默认 $DEFAULT_SERVER_URL",
                13f, t.textSub))
            box.addView(v.spacer(10))
            val input = EditText(this).apply {
                setText(effectiveServerUrl())
                setTextColor(t.text)
                background = v.bg(t.cardAlt, 14, t.stroke)
                setPadding(v.dp(14), v.dp(12), v.dp(14), v.dp(12))
            }
            box.addView(input)
            box.addView(v.spacer(12))
            box.addView(v.primaryButton("保存") {
                val url = input.text.toString().trim().trimEnd('/')
                if (!url.startsWith("http://") && !url.startsWith("https://")) {
                    toast("地址要以 http:// 或 https:// 开头")
                    return@primaryButton
                }
                AssistantStore.serverUrl = url
                close()
                toast("已保存服务器地址")
                if (AssistantStore.paired) {
                    AssistantLink.disconnect()
                    AssistantLink.connect()
                }
                after()
            })
            box.addView(v.spacer(8))
            box.addView(v.ghostButton("恢复默认") {
                AssistantStore.serverUrl = DEFAULT_SERVER_URL
                close(); toast("已恢复默认地址"); after()
            })
        }
    }

    /**
     * 出站模式接真：
     * 规则 = globalMode 关 + 直连标记规则禁用（走用户规则/规则集）；
     * 全局 = DataStore.globalMode=true（ConfigBuilder 全流量走节点）；
     * 直连 = globalMode 关 + 置顶两条全匹配直连规则（IP 0.0.0.0/0、::/0 与
     * 域名 regexp:.*，outbound=-1 即 TAG_BYPASS），流量不走节点。
     */
    private fun setOutboundMode(mode: Int, label: String) {
        if (outboundMode == mode) return
        outboundMode = mode
        val running = serviceState.canStop
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    DataStore.globalMode = mode == 1
                    applyDirectRules(mode == 2)
                }
            }
            if (!alive()) return@launch
            renderPage()
            if (running) {
                confirm("出站模式已切到「$label」",
                    "连接运行中，重启连接后新模式才生效。现在重启？",
                    "重启连接") {
                    SagerNet.stopService()
                    scope.launch {
                        kotlinx.coroutines.delay(700)
                        if (alive()) SagerNet.startService()
                    }
                }
            } else {
                toast("出站模式：$label（下次连接生效）")
            }
        }
    }

    private fun applyDirectRules(enable: Boolean) {
        val dao = SagerDatabase.rulesDao
        val all = dao.allRules()
        val mine = all.filter { it.name.startsWith(DIRECT_RULE_PREFIX) }
        if (enable && mine.isEmpty()) {
            val top = (all.minOfOrNull { it.userOrder } ?: 0L) - 2
            dao.createRule(RuleEntity(
                name = "$DIRECT_RULE_PREFIX·IP", userOrder = top, enabled = true,
                ip = "0.0.0.0/0\n::/0", outbound = -1L,
            ))
            dao.createRule(RuleEntity(
                name = "$DIRECT_RULE_PREFIX·域名", userOrder = top + 1,
                enabled = true, domains = "regexp:.*", outbound = -1L,
            ))
            return
        }
        for (rule in mine) {
            if (rule.enabled != enable) {
                rule.enabled = enable
                dao.updateRule(rule)
            }
        }
    }

    /**
     * 按应用代理名单。底层键：DataStore.proxyApps 总开关；
     * DataStore.bypass=true 时 individual 名单是“绕过名单”（名单内直连，
     * 其余走节点）；bypass=false 时是“只走名单”（只有名单内走节点）。
     * 名单存 DataStore.individual（包名换行分隔），VpnService 建 TUN 时读取。
     */
    private fun showPerAppSheet(query: String = "") {
        sheet("按应用代理名单") { box, close ->
            box.addView(v.text(
                "绕过模式：名单内应用直连、其余走节点；" +
                    "只走模式：只有名单内应用走节点。改完重启连接生效。",
                13f, t.textSub))
            box.addView(v.spacer(10))
            val modeRow = v.hbox()
            modeRow.addView(v.chip("绕过名单", DataStore.bypass) {
                DataStore.bypass = true; close(); showPerAppSheet(query)
            })
            modeRow.addView(v.chip("只走名单", !DataStore.bypass) {
                DataStore.bypass = false; close(); showPerAppSheet(query)
            })
            box.addView(modeRow)
            box.addView(v.spacer(10))
            val search = EditText(this).apply {
                hint = "搜应用名 / 包名"
                setText(query)
                setTextColor(t.text)
                setHintTextColor(t.textFaint)
                background = v.bg(t.cardAlt, 14, t.stroke)
                setPadding(v.dp(14), v.dp(10), v.dp(14), v.dp(10))
            }
            box.addView(search)
            box.addView(v.spacer(8))
            box.addView(v.ghostButton("搜索") {
                close(); showPerAppSheet(search.text.toString().trim())
            })
            box.addView(v.spacer(10))
            val host = v.vbox()
            host.addView(v.text("正在读取已安装应用…", 13f, t.textSub))
            box.addView(host)
            scope.launch {
                val selected = DataStore.individual.split("\n")
                    .filter { it.isNotBlank() }.toMutableSet()
                val apps = withContext(Dispatchers.IO) {
                    runCatching {
                        packageManager.getInstalledApplications(0)
                            .filter { it.packageName != packageName }
                            .map { info ->
                                Triple(
                                    runCatching {
                                        packageManager.getApplicationLabel(info)
                                            .toString()
                                    }.getOrDefault(info.packageName),
                                    info.packageName,
                                    info.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                                )
                            }
                            .filter {
                                query.isBlank() ||
                                    it.first.lowercase().contains(query.lowercase()) ||
                                    it.second.lowercase().contains(query.lowercase())
                            }
                            .sortedWith(compareBy(
                                { if (it.second in selected) 0 else 1 },
                                { if (it.third) 1 else 0 },
                                { it.first.lowercase() },
                            ))
                    }.getOrDefault(emptyList())
                }
                if (!alive() || host.parent == null) return@launch
                host.removeAllViews()
                host.addView(v.text(
                    "已选 ${selected.size} 个 · 共 ${apps.size} 个应用" +
                        if (apps.size > 200) "（仅显示前 200，用搜索缩小范围）" else "",
                    12f, t.textFaint))
                host.addView(v.spacer(6))
                for ((label, pkg, system) in apps.take(200)) {
                    val row = v.hbox()
                    row.setPadding(v.dp(4), v.dp(9), v.dp(4), v.dp(9))
                    val check = v.text(if (pkg in selected) "☑" else "☐", 17f,
                        if (pkg in selected) t.accent else t.textFaint, true)
                    row.addView(check)
                    row.addView(v.hSpacer(10))
                    val texts = v.vbox()
                    texts.addView(v.text(
                        label + if (system) "（系统）" else "", 14f)
                        .apply { maxLines = 1 })
                    texts.addView(v.text(pkg, 11f, t.textFaint)
                        .apply { maxLines = 1 })
                    row.addView(texts, LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    row.isClickable = true
                    row.setOnClickListener {
                        if (pkg in selected) selected.remove(pkg)
                        else selected.add(pkg)
                        DataStore.individual = selected.joinToString("\n")
                        check.text = if (pkg in selected) "☑" else "☐"
                        check.setTextColor(
                            if (pkg in selected) t.accent else t.textFaint)
                    }
                    host.addView(row)
                }
                if (apps.isEmpty()) {
                    host.addView(v.text("没找到应用", 13f, t.textSub))
                }
            }
        }
    }

    // ------------------------------------------------------------ 配置（订阅）/ 分组管理

    private fun showConfigSheet() {
        sheet("配置（订阅管理）") { box, close ->
            val subs = groups.filter {
                it.type == io.nekohasekai.sagernet.GroupType.SUBSCRIPTION
            }
            if (subs.isEmpty()) {
                box.addView(v.text("还没有订阅，首页右上角 ＋ 导入订阅链接",
                    14f, t.textSub))
                return@sheet
            }
            for (g in subs) {
                val sub = g.subscription
                val card = v.card(14, t.radiusNode)
                val count = profiles.count { it.groupId == g.id }
                card.addView(v.text(g.name ?: "未命名订阅", 15f, t.text, true))
                card.addView(v.spacer(4))
                val linkHost = runCatching {
                    URL(sub?.link ?: "").host
                }.getOrDefault("")
                card.addView(v.text(
                    "$count 个节点" +
                        (if (linkHost.isNotBlank()) " · $linkHost" else "") +
                        (sub?.lastUpdated?.takeIf { it > 0 }?.let {
                            " · 更新于 ${fmtTime(it * 1000L)}"
                        } ?: ""),
                    12f, t.textSub))
                val remain = sub?.bytesRemaining
                val used = sub?.bytesUsed
                val expiry = sub?.expiryDate
                if (remain != null || used != null || (expiry != null && expiry > 0)) {
                    card.addView(v.spacer(4))
                    card.addView(v.text(buildString {
                        if (used != null) append("已用 ${ClViews.fmtBytes(used)}")
                        if (remain != null) {
                            if (isNotEmpty()) append(" · ")
                            append("剩余 ${ClViews.fmtBytes(remain)}")
                        }
                        if (expiry != null && expiry > 0) {
                            if (isNotEmpty()) append(" · ")
                            append("到期 ${fmtTime(expiry * 1000L)}")
                        }
                    }, 12f, t.blue))
                }
                card.addView(v.spacer(10))
                val row1 = v.hbox()
                row1.addView(v.primaryButton("更新") {
                    close()
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            runCatching { GroupUpdater.startUpdate(g, true) }
                        }
                        toast("订阅更新中")
                        reloadData()
                    }
                }, LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                row1.addView(v.hSpacer(8))
                row1.addView(v.ghostButton("改名") {
                    close()
                    showTextEditSheet("订阅组名", g.name ?: "") { name ->
                        if (name.isNotBlank()) {
                            g.name = name
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    runCatching { GroupManager.updateGroup(g) }
                                }
                                reloadData { showConfigSheet() }
                            }
                        }
                    }
                }, LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                row1.addView(v.hSpacer(8))
                row1.addView(v.ghostButton("改链接") {
                    close()
                    showTextEditSheet("订阅链接", sub?.link ?: "") { link ->
                        if (link.isNotBlank() && sub != null) {
                            sub.link = link
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    runCatching { GroupManager.updateGroup(g) }
                                }
                                toast("链接已保存，点更新拉取")
                                reloadData { showConfigSheet() }
                            }
                        }
                    }
                }, LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                card.addView(row1)
                card.addView(v.spacer(6))
                card.addView(v.switchRow("自动更新",
                    "间隔 ${sub?.autoUpdateDelay ?: 360} 分钟（点右侧数字改）",
                    sub?.autoUpdate == true) { on ->
                    if (sub != null) {
                        sub.autoUpdate = on
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                runCatching { GroupManager.updateGroup(g) }
                            }
                        }
                    }
                })
                val row2 = v.hbox()
                row2.addView(v.ghostButton("改自动更新间隔") {
                    close()
                    showTextEditSheet("自动更新间隔（分钟）",
                        "${sub?.autoUpdateDelay ?: 360}") { text ->
                        val minutes = text.toIntOrNull()
                        if (minutes != null && minutes > 0 && sub != null) {
                            sub.autoUpdateDelay = minutes
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    runCatching { GroupManager.updateGroup(g) }
                                }
                                toast("间隔已设为 $minutes 分钟")
                                reloadData { showConfigSheet() }
                            }
                        } else toast("填一个正整数分钟数")
                    }
                }, LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                row2.addView(v.hSpacer(8))
                row2.addView(v.ghostButton("删除订阅组", t.danger) {
                    close()
                    confirm("删除订阅组",
                        "将删除「${g.name ?: ""}」及其 $count 个节点，确定？",
                        "删除") {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                runCatching { GroupManager.deleteGroup(g.id) }
                            }
                            toast("已删除订阅组")
                            reloadData { showConfigSheet() }
                        }
                    }
                }, LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                card.addView(row2)
                box.addView(card)
                box.addView(v.spacer(10))
            }
            box.addView(v.ghostButton("更新全部订阅") {
                close(); updateSubscriptions()
            })
        }
    }

    private fun showGroupManageSheet() {
        sheet("分组管理") { box, close ->
            box.addView(v.primaryButton("新建分组") {
                close()
                showTextEditSheet("新分组名", "") { name ->
                    if (name.isBlank()) { toast("先起个名"); return@showTextEditSheet }
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            runCatching {
                                GroupManager.createGroup(ProxyGroup(
                                    name = name,
                                    type = io.nekohasekai.sagernet.GroupType.BASIC,
                                ))
                            }
                        }
                        toast("已新建分组「$name」")
                        reloadData { showGroupManageSheet() }
                    }
                }
            })
            box.addView(v.spacer(12))
            if (groups.isEmpty()) {
                box.addView(v.text("暂无分组", 14f, t.textSub))
            }
            for (g in groups) {
                val count = profiles.count { it.groupId == g.id }
                val card = v.card(12, t.radiusNode)
                card.addView(v.text(
                    (g.name ?: "未分组") +
                        if (g.type ==
                            io.nekohasekai.sagernet.GroupType.SUBSCRIPTION)
                            "（订阅）" else "",
                    15f, t.text, true))
                card.addView(v.text("$count 个节点", 12f, t.textSub))
                card.addView(v.spacer(8))
                val row = v.hbox()
                row.addView(v.ghostButton("改名") {
                    close()
                    showTextEditSheet("分组名", g.name ?: "") { name ->
                        if (name.isNotBlank()) {
                            g.name = name
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    runCatching { GroupManager.updateGroup(g) }
                                }
                                reloadData { showGroupManageSheet() }
                            }
                        }
                    }
                }, LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                row.addView(v.hSpacer(8))
                row.addView(v.ghostButton("删除分组", t.danger) {
                    close()
                    confirm("删除分组",
                        "将删除「${g.name ?: ""}」及其 $count 个节点，确定？",
                        "删除") {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                runCatching { GroupManager.deleteGroup(g.id) }
                            }
                            toast("已删除分组")
                            reloadData { showGroupManageSheet() }
                        }
                    }
                }, LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                card.addView(row)
                box.addView(card)
                box.addView(v.spacer(10))
            }
        }
    }

    // ------------------------------------------------------------ 路由规则 / 日志

    private fun outboundLabel(outbound: Long): String = when (outbound) {
        0L -> "走节点"
        -1L -> "直连"
        -2L -> "拦截"
        else -> profiles.firstOrNull { it.id == outbound }
            ?.let { runCatching { it.displayName() }.getOrDefault("指定节点") }
            ?: "指定节点"
    }

    private fun showRouteRulesSheet() {
        sheet("路由规则") { box, close ->
            box.addView(v.text(
                "规则模式下按顺序匹配：自定义规则在前，未命中走内置规则集" +
                    "（国内直连、国外走节点）。全局模式忽略规则全走节点；" +
                    "直连模式置顶全匹配直连。域名写法：example.com=后缀匹配，" +
                    "full: 全匹配，keyword: 关键词，regexp: 正则，geosite: 规则集。",
                13f, t.textSub))
            box.addView(v.spacer(12))
            // 规则测试器
            box.addView(v.sectionTitle("规则测试器"))
            val testInput = EditText(this).apply {
                hint = "输入域名，如 www.google.com"
                setTextColor(t.text)
                setHintTextColor(t.textFaint)
                background = v.bg(t.cardAlt, 14, t.stroke)
                setPadding(v.dp(14), v.dp(12), v.dp(14), v.dp(12))
            }
            box.addView(testInput)
            box.addView(v.spacer(8))
            val testResult = v.text("", 13f, t.textSub)
            box.addView(v.primaryButton("测试走向") {
                val domain = testInput.text.toString().trim().lowercase()
                    .removePrefix("https://").removePrefix("http://")
                    .substringBefore("/")
                if (domain.isBlank()) {
                    testResult.text = "先输入域名"
                    return@primaryButton
                }
                testResult.text = "判断中…"
                scope.launch {
                    val rules = withContext(Dispatchers.IO) {
                        runCatching { SagerDatabase.rulesDao.allRules() }
                            .getOrDefault(emptyList())
                    }
                    if (!alive() || testResult.parent == null) return@launch
                    testResult.text = judgeDomain(domain, rules)
                }
            })
            box.addView(v.spacer(6))
            box.addView(testResult)
            box.addView(v.spacer(14))
            box.addView(v.sectionTitle("自定义规则"))
            val host = v.vbox()
            host.addView(v.text("正在读取规则…", 13f, t.textSub))
            box.addView(host)
            box.addView(v.spacer(10))
            box.addView(v.primaryButton("新增规则") {
                close(); showAddRuleSheet()
            })
            scope.launch {
                val rules = withContext(Dispatchers.IO) {
                    runCatching { SagerDatabase.rulesDao.allRules() }
                        .getOrDefault(emptyList())
                }
                if (!alive() || host.parent == null) return@launch
                host.removeAllViews()
                if (rules.isEmpty()) {
                    host.addView(v.text("暂无自定义规则", 13f, t.textSub))
                }
                for (rule in rules) {
                    val card = v.card(12, t.radiusNode)
                    card.addView(v.text(rule.displayName(), 14f, t.text, true))
                    val summary = buildString {
                        if (rule.domains.isNotBlank())
                            append("域名：${rule.domains.replace("\n", ", ")}")
                        if (rule.ip.isNotBlank()) {
                            if (isNotEmpty()) append("\n")
                            append("IP：${rule.ip.replace("\n", ", ")}")
                        }
                        if (rule.ruleset.isNotBlank()) {
                            if (isNotEmpty()) append("\n")
                            append("规则集：${rule.ruleset}")
                        }
                        if (isEmpty()) append("（无匹配条件）")
                    }
                    card.addView(v.text(summary, 12f, t.textSub))
                    card.addView(v.text("走向：${outboundLabel(rule.outbound)}",
                        12f, t.blue, true))
                    card.addView(v.switchRow("启用", null, rule.enabled) { on ->
                        rule.enabled = on
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                runCatching {
                                    SagerDatabase.rulesDao.updateRule(rule)
                                }
                            }
                        }
                    })
                    if (!rule.name.startsWith(DIRECT_RULE_PREFIX)) {
                        card.addView(v.ghostButton("删除规则", t.danger) {
                            close()
                            confirm("删除规则",
                                "确定删除「${rule.displayName()}」？", "删除") {
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        runCatching {
                                            SagerDatabase.rulesDao
                                                .deleteRule(rule)
                                        }
                                    }
                                    toast("已删除规则")
                                    showRouteRulesSheet()
                                }
                            }
                        })
                    } else {
                        card.addView(v.text(
                            "直连模式标记规则，在分流页切换出站模式管理",
                            11f, t.textFaint))
                    }
                    host.addView(card)
                    host.addView(v.spacer(10))
                }
            }
        }
    }

    /** 按现有规则顺序判断域名走向；判断不了的（geosite/IP 规则/内置规则集）明示。 */
    private fun judgeDomain(domain: String, rules: List<RuleEntity>): String {
        if (outboundMode == 1) return "$domain → 走节点（全局模式，忽略规则）"
        if (outboundMode == 2) return "$domain → 直连（直连模式）"
        var sawUnjudgeable = false
        for (rule in rules) {
            if (!rule.enabled) continue
            if (rule.ruleset.isNotBlank() ||
                rule.domains.contains("geosite:")) {
                sawUnjudgeable = true
                continue
            }
            if (rule.domains.isBlank()) {
                if (rule.ip.isNotBlank()) sawUnjudgeable = true
                continue
            }
            val patterns = rule.domains.split("\n", ",")
                .map { it.trim().lowercase() }.filter { it.isNotBlank() }
            val hit = patterns.any { p ->
                when {
                    p.startsWith("full:") -> domain == p.removePrefix("full:")
                    p.startsWith("domain:") -> {
                        val suf = p.removePrefix("domain:")
                        domain == suf || domain.endsWith(".$suf")
                    }
                    p.startsWith("keyword:") ->
                        domain.contains(p.removePrefix("keyword:"))
                    p.startsWith("regexp:") -> runCatching {
                        Regex(p.removePrefix("regexp:")).containsMatchIn(domain)
                    }.getOrDefault(false)
                    else -> domain == p || domain.endsWith(".$p")
                }
            }
            if (hit) {
                return "$domain → ${outboundLabel(rule.outbound)}" +
                    "（命中自定义规则「${rule.displayName()}」）"
            }
        }
        return "$domain → 未命中自定义规则，由内置规则集决定" +
            if (sawUnjudgeable) "（含 geosite/IP 规则，本机无法预判）"
            else "（本机无法预判内置规则集结果）"
    }

    private fun showAddRuleSheet() {
        sheet("新增规则") { box, close ->
            val nameInput = EditText(this).apply {
                hint = "规则名，如：公司内网直连"
                setTextColor(t.text); setHintTextColor(t.textFaint)
                background = v.bg(t.cardAlt, 14, t.stroke)
                setPadding(v.dp(14), v.dp(12), v.dp(14), v.dp(12))
            }
            box.addView(nameInput)
            box.addView(v.spacer(10))
            val domainInput = EditText(this).apply {
                hint = "域名，一行一个，如 example.com"
                setTextColor(t.text); setHintTextColor(t.textFaint)
                background = v.bg(t.cardAlt, 14, t.stroke)
                setPadding(v.dp(14), v.dp(12), v.dp(14), v.dp(12))
                minLines = 3; gravity = Gravity.TOP
            }
            box.addView(domainInput)
            box.addView(v.spacer(10))
            var outbound = 0L
            val outRow = v.hbox()
            val chips = mutableListOf<TextView>()
            for ((label, value) in listOf(
                "走节点" to 0L, "直连" to -1L, "拦截" to -2L)) {
                val chip = v.chip(label, value == outbound) {
                    outbound = value
                    // 重新打开以刷新选中态，保留已填内容
                    val n = nameInput.text.toString()
                    val d = domainInput.text.toString()
                    close(); showAddRuleSheet(n, d, outbound)
                }
                chips.add(chip)
                outRow.addView(chip)
            }
            box.addView(outRow)
            box.addView(v.spacer(14))
            box.addView(v.primaryButton("保存规则") {
                val domains = domainInput.text.toString().trim()
                if (domains.isBlank()) {
                    toast("先填域名"); return@primaryButton
                }
                val name = nameInput.text.toString().trim()
                    .ifBlank { "自定义规则" }
                close()
                scope.launch {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val dao = SagerDatabase.rulesDao
                            dao.createRule(RuleEntity(
                                name = name,
                                userOrder = dao.nextOrder() ?: 0L,
                                enabled = true,
                                domains = domains,
                                outbound = outbound,
                            ))
                        }
                    }
                    toast("规则已保存（重启连接生效）")
                    showRouteRulesSheet()
                }
            })
        }
    }

    private fun showAddRuleSheet(name: String, domains: String, outbound: Long) {
        // 带预填的重开（切换走向时保留输入）；实现复用无参版后回填不可达，
        // 故此处独立构建一份相同表单。
        sheet("新增规则") { box, close ->
            val nameInput = EditText(this).apply {
                hint = "规则名"
                setText(name)
                setTextColor(t.text); setHintTextColor(t.textFaint)
                background = v.bg(t.cardAlt, 14, t.stroke)
                setPadding(v.dp(14), v.dp(12), v.dp(14), v.dp(12))
            }
            box.addView(nameInput)
            box.addView(v.spacer(10))
            val domainInput = EditText(this).apply {
                hint = "域名，一行一个"
                setText(domains)
                setTextColor(t.text); setHintTextColor(t.textFaint)
                background = v.bg(t.cardAlt, 14, t.stroke)
                setPadding(v.dp(14), v.dp(12), v.dp(14), v.dp(12))
                minLines = 3; gravity = Gravity.TOP
            }
            box.addView(domainInput)
            box.addView(v.spacer(10))
            val outRow = v.hbox()
            for ((label, value) in listOf(
                "走节点" to 0L, "直连" to -1L, "拦截" to -2L)) {
                outRow.addView(v.chip(label, value == outbound) {
                    close()
                    showAddRuleSheet(nameInput.text.toString(),
                        domainInput.text.toString(), value)
                })
            }
            box.addView(outRow)
            box.addView(v.spacer(14))
            box.addView(v.primaryButton("保存规则") {
                val d = domainInput.text.toString().trim()
                if (d.isBlank()) { toast("先填域名"); return@primaryButton }
                val n = nameInput.text.toString().trim().ifBlank { "自定义规则" }
                close()
                scope.launch {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val dao = SagerDatabase.rulesDao
                            dao.createRule(RuleEntity(
                                name = n,
                                userOrder = dao.nextOrder() ?: 0L,
                                enabled = true, domains = d, outbound = outbound,
                            ))
                        }
                    }
                    toast("规则已保存（重启连接生效）")
                    showRouteRulesSheet()
                }
            })
        }
    }

    /** 日志展示前脱敏（大肥鱼审查）：key=value、URL 用户信息、查询参数里的凭据不进 UI。 */
    private fun redactLogLine(input: String): String {
        var value = input
        value = value.replace(
            Regex("""(?i)\b(password|passwd|token|uuid|secret|psk)\s*[:=]\s*[^\s,;]+"""),
            "$1=<redacted>")
        value = value.replace(
            Regex("""(?i)(://)[^/@\s]+:[^/@\s]+@"""), "$1<redacted>@")
        value = value.replace(
            Regex("""(?i)([?&](?:token|password|passwd|secret|uuid)=)[^&\s]+"""),
            "$1<redacted>")
        return value
    }

    private fun showLogSheet() {
        sheet("日志") { box, close ->
            box.addView(v.sectionTitle("核心日志"))
            box.addView(v.text(
                "sing-box 核心日志走内核内部通道，本界面暂无可读的日志文件接口，" +
                    "这里不假装展示。下面是助手操作日志（真实记录）。",
                13f, t.textSub))
            box.addView(v.spacer(12))
            box.addView(v.sectionTitle("助手操作日志"))
            val logs = runCatching { AssistantLog.list(30) }
                .getOrDefault(emptyList())
            if (logs.isEmpty()) {
                box.addView(v.text("暂无远程操作记录", 13f, t.textSub))
            } else {
                val logCard = v.card(6)
                logs.forEachIndexed { idx, e ->
                    val row = v.vbox()
                    row.setPadding(v.dp(14), v.dp(10), v.dp(14), v.dp(10))
                    row.addView(v.text(redactLogLine(e.summary), 13f)
                        .apply { maxLines = 2 })
                    row.addView(v.text(
                        "${fmtTime(e.ts)} · ${e.kind} · ${e.result}",
                        11f, t.textFaint))
                    logCard.addView(row)
                    if (idx < logs.size - 1) logCard.addView(v.divider())
                }
                box.addView(logCard)
            }
            box.addView(v.spacer(14))
            box.addView(v.sectionTitle("回收站（撤销删除）"))
            val recycleCount = runCatching {
                val f = File(filesDir, "assistant-recycle.json")
                if (f.exists()) JSONArray(f.readText()).length() else 0
            }.getOrDefault(0)
            box.addView(v.text(
                if (recycleCount > 0)
                    "回收站里有 $recycleCount 个被删除的节点，可恢复。"
                else "回收站为空，没有可恢复的节点。",
                13f, t.textSub))
            if (recycleCount > 0) {
                box.addView(v.spacer(10))
                box.addView(v.primaryButton("恢复回收站全部节点") {
                    close()
                    restoreRecycle()
                })
            }
        }
    }

    /** 本地恢复回收站：读单链重新导入，恢复成功的条目移出回收站。不展示/不记录链接内容。 */
    private fun restoreRecycle() {
        scope.launch {
            val restored = withContext(Dispatchers.IO) {
                runCatching {
                    val f = File(filesDir, "assistant-recycle.json")
                    if (!f.exists()) return@runCatching 0
                    val arr = JSONArray(f.readText())
                    val remain = JSONArray()
                    var n = 0
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i)
                        val link = item?.optString("link").orEmpty()
                        val beans = if (link.isNotBlank()) {
                            runCatching { RawUpdater.parseRaw(link) }
                                .getOrNull()
                        } else null
                        if (!beans.isNullOrEmpty()) {
                            for (bean in beans) {
                                runCatching {
                                    ProfileManager.createProfile(
                                        DataStore.selectedGroup, bean)
                                }
                            }
                            n++
                        } else if (item != null) {
                            remain.put(item)
                        }
                    }
                    f.writeText(remain.toString())
                    n
                }.getOrDefault(0)
            }
            toast(if (restored > 0) "已恢复 $restored 个节点"
                else "没有可恢复的节点（链式节点无单链无法恢复）")
            reloadData()
        }
    }

    // ------------------------------------------------------------ 网络体检 / 工具 / 关于

    private fun showNetCheckSheet() {
        sheet("网络体检") { box, close ->
            box.addView(v.text(
                "真发请求检测：本地网络 → DNS → 出口 IP → 连通性。" +
                    "连接开着时出口 IP 是节点出口，关着时是本地出口。",
                13f, t.textSub))
            box.addView(v.spacer(12))
            val steps = listOf(
                "本地网络", "DNS 解析", "出口 IP", "连通性（测速 URL）", "当前节点",
                "系统 DNS / 轨道",
            )
            val stepViews = steps.map { label ->
                val row = v.hbox()
                row.setPadding(v.dp(4), v.dp(8), v.dp(4), v.dp(8))
                row.addView(v.text(label, 14f, t.text, true),
                    LinearLayout.LayoutParams(v.dp(120),
                        ViewGroup.LayoutParams.WRAP_CONTENT))
                val value = v.text("待检测", 13f, t.textFaint)
                row.addView(value, LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                box.addView(row)
                value
            }
            box.addView(v.spacer(12))
            box.addView(v.primaryButton("开始体检") {
                runNetCheck(stepViews)
            })
        }
    }

    private fun runNetCheck(stepViews: List<TextView>) {
        fun setStep(i: Int, text: String, ok: Boolean?) {
            runOnUiThread {
                if (!alive()) return@runOnUiThread
                val tv = stepViews.getOrNull(i) ?: return@runOnUiThread
                if (tv.parent == null) return@runOnUiThread
                tv.text = text
                tv.setTextColor(when (ok) {
                    true -> t.accent
                    false -> t.danger
                    null -> t.textSub
                })
            }
        }
        for (i in stepViews.indices) setStep(i, "检测中…", null)
        scope.launch {
            withContext(Dispatchers.IO) {
                // 1 本地网络
                val net = runCatching { NodeProbe.networkFingerprint() }.getOrNull()
                setStep(0, when (net?.type) {
                    "wifi" -> "WiFi 已连接"
                    "mobile" -> "移动网络已连接"
                    null -> "读取失败"
                    else -> "已连接（${net.type}）"
                }, net != null)
                // 2 DNS
                val dnsStart = System.currentTimeMillis()
                val dnsOk = runCatching {
                    InetAddress.getByName("dns.google").hostAddress
                }.getOrNull()
                val dnsMs = System.currentTimeMillis() - dnsStart
                setStep(1, if (dnsOk != null) "解析成功 · ${dnsMs}ms"
                    else "解析失败", dnsOk != null)
                // 3 出口 IP
                val exitIp = runCatching {
                    val conn = URL("https://api.ipify.org")
                        .openConnection() as HttpURLConnection
                    conn.connectTimeout = 8000
                    conn.readTimeout = 8000
                    conn.inputStream.bufferedReader().readText().trim()
                }.getOrNull()
                setStep(2, exitIp?.takeIf { it.isNotBlank() }
                    ?.let { "$it（${if (serviceState.connected) "节点出口" else "本地出口"}）" }
                    ?: "获取失败（网络不通或被拦截）", !exitIp.isNullOrBlank())
                // 4 连通性
                val testUrl = DataStore.connectionTestURL
                val connStart = System.currentTimeMillis()
                val code = runCatching {
                    val conn = URL(testUrl).openConnection() as HttpURLConnection
                    conn.connectTimeout = 8000
                    conn.readTimeout = 8000
                    conn.requestMethod = "HEAD"
                    conn.responseCode
                }.getOrNull()
                val connMs = System.currentTimeMillis() - connStart
                setStep(3, if (code != null) "HTTP $code · ${connMs}ms"
                    else "请求失败", code != null)
                // 5 当前节点
                val current = currentProfile()
                setStep(4, when {
                    current == null -> "未选节点"
                    current.status == 3 -> "当前节点上次测速失效，建议换节点"
                    current.status == 1 && current.ping > 0 ->
                        "${runCatching { current.displayName() }.getOrDefault("节点")} · ${current.ping}ms"
                    else -> "${runCatching { current.displayName() }.getOrDefault("节点")} · 未测速"
                }, current != null && current.status != 3)
                // 6 系统 DNS / 轨道（大肥鱼审查）：读系统 LinkProperties 的
                // DNS 服务器与路由表快照，不冒充逐跳 traceroute。
                val sysDns = runCatching {
                    val cm = getSystemService(Context.CONNECTIVITY_SERVICE)
                        as? android.net.ConnectivityManager
                    val network = cm?.activeNetwork
                    val props = network?.let { cm.getLinkProperties(it) }
                    val servers = props?.dnsServers
                        ?.mapNotNull { it.hostAddress }?.distinct().orEmpty()
                    val caps = network?.let { cm?.getNetworkCapabilities(it) }
                    val transports = listOf(
                        android.net.NetworkCapabilities.TRANSPORT_VPN to "VPN",
                        android.net.NetworkCapabilities.TRANSPORT_WIFI to "Wi-Fi",
                        android.net.NetworkCapabilities.TRANSPORT_CELLULAR to "移动网络",
                        android.net.NetworkCapabilities.TRANSPORT_ETHERNET to "以太网",
                    ).filter { caps?.hasTransport(it.first) == true }
                        .joinToString(" / ") { it.second }
                    val routeCount = props?.routes?.size ?: 0
                    buildString {
                        append(if (servers.isEmpty()) "系统 DNS 未返回"
                            else "DNS ${servers.joinToString()}")
                        if (transports.isNotEmpty()) append(" · $transports")
                        append(" · 系统路由 $routeCount 条")
                    }
                }.getOrNull()
                setStep(5, sysDns ?: "读取失败", sysDns != null)
            }
        }
    }

    private fun showToolsSheet() {
        sheet("工具") { box, close ->
            box.addView(v.sectionTitle("测速"))
            val speedCard = v.card(6)
            speedCard.addView(v.navRow("测速 URL", DataStore.connectionTestURL) {
                close()
                showTextEditSheet("测速 URL", DataStore.connectionTestURL) {
                    if (it.startsWith("http")) {
                        DataStore.connectionTestURL = it
                        toast("测速 URL 已保存")
                    } else toast("填 http/https 开头的地址")
                    showToolsSheet()
                }
            })
            speedCard.addView(v.divider())
            speedCard.addView(v.navRow("延迟测试（TCP）") {
                close(); showDelayTestSheet()
            })
            speedCard.addView(v.divider())
            speedCard.addView(v.navRow("网络时间差（NTP 近似）") {
                close(); showNtpSheet()
            })
            box.addView(speedCard)
            box.addView(v.spacer(14))
            box.addView(v.sectionTitle("节点分享"))
            val shareCard = v.card(6)
            shareCard.addView(v.navRow("复制当前节点链接") {
                val p = currentProfile()
                if (p == null) toast("未选节点") else copyLink(p)
            })
            shareCard.addView(v.divider())
            shareCard.addView(plainRow("二维码生成",
                "暂未接入，先用复制链接分享"))
            box.addView(shareCard)
            box.addView(v.spacer(14))
            box.addView(v.sectionTitle("诊断"))
            val diagCard = v.card(6)
            diagCard.addView(v.navRow("网络体检") {
                close(); showNetCheckSheet()
            })
            diagCard.addView(v.divider())
            diagCard.addView(v.navRow("日志") { close(); showLogSheet() })
            box.addView(diagCard)
        }
    }

    private fun showDelayTestSheet() {
        sheet("延迟测试（TCP）") { box, close ->
            box.addView(v.text("真发 TCP 连接测往返耗时（连接开着时经节点）。",
                13f, t.textSub))
            box.addView(v.spacer(10))
            val result = v.text("点下面按钮开始", 14f, t.textSub)
            box.addView(result)
            box.addView(v.spacer(12))
            box.addView(v.primaryButton("开始测试") {
                result.text = "测试中…"
                scope.launch {
                    val lines = withContext(Dispatchers.IO) {
                        listOf(
                            "223.5.5.5:53" to ("223.5.5.5" to 53),
                            "1.1.1.1:443" to ("1.1.1.1" to 443),
                            "8.8.8.8:53" to ("8.8.8.8" to 53),
                        ).map { (label, hp) ->
                            val start = System.currentTimeMillis()
                            val ok = runCatching {
                                Socket().use {
                                    it.connect(InetSocketAddress(hp.first, hp.second), 5000)
                                }
                                true
                            }.getOrDefault(false)
                            val ms = System.currentTimeMillis() - start
                            if (ok) "$label · ${ms}ms" else "$label · 不通"
                        }
                    }
                    if (alive() && result.parent != null) {
                        result.text = lines.joinToString("\n")
                    }
                }
            })
        }
    }

    private fun showNtpSheet() {
        sheet("网络时间差") { box, close ->
            box.addView(v.text(
                "用 HTTPS 响应头 Date 与本机时间对比（秒级精度，非标准 NTP 协议）。" +
                    "差太多会影响节点 TLS 与订阅更新。",
                13f, t.textSub))
            box.addView(v.spacer(10))
            val result = v.text("点下面按钮开始", 14f, t.textSub)
            box.addView(result)
            box.addView(v.spacer(12))
            box.addView(v.primaryButton("开始检测") {
                result.text = "检测中…"
                scope.launch {
                    val text = withContext(Dispatchers.IO) {
                        runCatching {
                            val conn = URL("https://www.google.com")
                                .openConnection() as HttpURLConnection
                            conn.connectTimeout = 8000
                            conn.readTimeout = 8000
                            conn.requestMethod = "HEAD"
                            val serverDate = conn.getHeaderFieldDate("Date", 0L)
                            if (serverDate <= 0L) "没拿到服务器时间"
                            else {
                                val diffSec = (System.currentTimeMillis() -
                                    serverDate) / 1000
                                "本机比服务器${if (diffSec >= 0) "快" else "慢"} " +
                                    "${kotlin.math.abs(diffSec)} 秒" +
                                    if (kotlin.math.abs(diffSec) > 60)
                                        "（偏差过大，建议开系统自动校时）"
                                    else "（正常）"
                            }
                        }.getOrDefault("请求失败，检查网络")
                    }
                    if (alive() && result.parent != null) result.text = text
                }
            })
        }
    }

    private fun showAboutSheet() {
        sheet("文档与关于") { box, close ->
            val version = runCatching {
                packageManager.getPackageInfo(packageName, 0).versionName
            }.getOrDefault("-")
            val info = v.card(6)
            info.addView(plainRow("澄流版本", version))
            info.addView(v.divider())
            info.addView(plainRow("内核", "sing-box"))
            info.addView(v.divider())
            info.addView(plainRow("界面", "澄流自研"))
            box.addView(info)
            box.addView(v.spacer(14))
            box.addView(v.sectionTitle("使用说明"))
            box.addView(v.text(
                "1. 首页右上角 ＋ 导入订阅或节点链接（暂不支持扫码）。\n" +
                    "2. 点节点卡切换，点状态卡右侧按钮连接/断开。\n" +
                    "3. 分流页切出站模式：规则（国内直连）/全局（全走节点）/" +
                    "直连（全不走节点），运行中切换会提示重启。\n" +
                    "4. 按应用代理在分流页设置名单与绕过/只走模式。\n" +
                    "5. 助手页可提要求，助手推送的节点会标蓝点；" +
                    "全部远程操作留日志、删除进回收站可恢复。\n" +
                    "6. 测速在首页分组行右侧，测速榜在首页 ⋯ 菜单。",
                13f, t.textSub))
            box.addView(v.spacer(14))
            box.addView(v.sectionTitle("许可"))
            box.addView(v.text(
                "本应用基于 NekoBox / sing-box 等开源组件构建，" +
                    "各组件许可见其上游仓库（GPL 等）。节点与订阅数据只存本机。",
                13f, t.textSub))
        }
    }

    companion object {
        private const val REQ_IMPORT_FILE = 4101
        private const val REQ_IMPORT_PRESET = 4102
        private const val DEFAULT_SERVER_URL = "https://chengliu.hxh053010.ccwu.cc"
        private const val DIRECT_RULE_PREFIX = "澄流直连模式"
    }
}
