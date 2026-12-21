package io.nekohasekai.sagernet.ui

import android.Manifest.permission.POST_NOTIFICATIONS
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.RemoteException
import android.view.KeyEvent
import android.view.MenuItem
import android.view.View
import androidx.activity.addCallback
import androidx.annotation.IdRes
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.preference.PreferenceDataStore
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.navigation.NavigationView
import com.google.android.material.snackbar.Snackbar
import io.nekohasekai.sagernet.BuildConfig
import io.nekohasekai.sagernet.GroupType
import io.nekohasekai.sagernet.Key
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.aidl.ISagerNetService
import io.nekohasekai.sagernet.aidl.SpeedDisplayData
import io.nekohasekai.sagernet.aidl.TrafficDataBatch
import io.nekohasekai.sagernet.bg.BaseService
import io.nekohasekai.sagernet.bg.SagerConnection
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.GroupManager
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyGroup
import io.nekohasekai.sagernet.database.SubscriptionBean
import io.nekohasekai.sagernet.database.preference.OnPreferenceDataStoreChangeListener
import io.nekohasekai.sagernet.databinding.LayoutMainBinding
import io.nekohasekai.sagernet.fmt.AbstractBean
import io.nekohasekai.sagernet.fmt.KryoConverters
import io.nekohasekai.sagernet.fmt.PluginEntry
import io.nekohasekai.sagernet.group.GroupInterfaceAdapter
import io.nekohasekai.sagernet.group.GroupUpdater
import io.nekohasekai.sagernet.ktx.alert
import io.nekohasekai.sagernet.ktx.isPlay
import io.nekohasekai.sagernet.ktx.isPreview
import io.nekohasekai.sagernet.ktx.launchCustomTab
import io.nekohasekai.sagernet.ktx.onMainDispatcher
import io.nekohasekai.sagernet.ktx.parseProxies
import io.nekohasekai.sagernet.ktx.readableMessage
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import io.nekohasekai.sagernet.ui.MessageStore
import io.nekohasekai.sagernet.ktx.Logs
import moe.matsuri.nb4a.utils.Util

class MainActivity : ThemedActivity(),
    SagerConnection.Callback,
    OnPreferenceDataStoreChangeListener,
    NavigationView.OnNavigationItemSelectedListener {

    companion object {
        private const val KEY_BOTTOM_TAB = "chengliu_bottom_tab"
    }

    lateinit var binding: LayoutMainBinding
    lateinit var navigation: NavigationView
    private var currentMainFragment: Fragment? = null

    /** 当前底部 tab（nav_home/nav_nodes/nav_chat/nav_mine），次级页面不改变它。 */
    private var currentBottomTabId: Int = R.id.nav_home

    /** 初始化期间屏蔽底部导航监听，避免恢复状态时把已恢复的 fragment 换掉。 */
    private var bottomNavReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MessageStore.setCurrentActivity(this)
        val animateInitialControls = savedInstanceState == null

        binding = LayoutMainBinding.inflate(layoutInflater)
        binding.fab.initProgress(binding.fabProgress)
        if (themeResId !in intArrayOf(
                R.style.Theme_SagerNet_Black
            )
        ) {
            navigation = binding.navView
            binding.drawerLayout.removeView(binding.navViewBlack)
        } else {
            navigation = binding.navViewBlack
            binding.drawerLayout.removeView(binding.navView)
        }
        navigation.setNavigationItemSelectedListener(this)
        setupBottomNav()

        if (savedInstanceState == null) {
            // 默认界面 = 底部导航「首页」，不再是旧抽屉的配置页
            displayFragmentWithId(R.id.nav_home)
        } else {
            currentMainFragment =
                supportFragmentManager.findFragmentById(R.id.fragment_holder)
            currentBottomTabId = savedInstanceState.getInt(KEY_BOTTOM_TAB, R.id.nav_home)
            bottomTabIdFor(currentMainFragment)?.let { currentBottomTabId = it }
            binding.bottomNav.selectedItemId = currentBottomTabId
        }
        bottomNavReady = true
        onBackPressedDispatcher.addCallback {
            val current = supportFragmentManager.findFragmentById(R.id.fragment_holder)
            if (current is ChengliuHomeFragment) {
                moveTaskToBack(true)
            } else {
                displayFragmentWithId(R.id.nav_home)
            }
        }

        binding.fab.setOnClickListener {
            if (DataStore.serviceState.canStop) SagerNet.stopService() else connect.launch(
                null
            )
        }
        binding.stats.setOnClickListener { if (DataStore.serviceState.connected) binding.stats.testConnection() }

        setContentView(binding.root)
        ChengliuAppearance.paint(binding.root)
        // 0.3.1 所有子页（含旧配置/分组/路由/设置）进页统一刷澄流主题，不再露原皮
        supportFragmentManager.registerFragmentLifecycleCallbacks(
            object : androidx.fragment.app.FragmentManager.FragmentLifecycleCallbacks() {
                override fun onFragmentViewCreated(
                    fm: androidx.fragment.app.FragmentManager,
                    f: androidx.fragment.app.Fragment,
                    v: android.view.View,
                    savedInstanceState: android.os.Bundle?,
                ) {
                    v.setBackgroundColor(ChengliuAppearance.palette(this@MainActivity).bg)
                    ChengliuAppearance.paint(v)
                }
            }, true,
        )
        currentMainFragment =
            supportFragmentManager.findFragmentById(R.id.fragment_holder)
                ?: currentMainFragment
        if (!animateInitialControls) {
            syncMainControls(showWhenConnected = false, animate = false)
        }
        changeState(
            BaseService.State.Idle,
            animate = false,
            animateControls = animateInitialControls,
        )
        connection.connect(this, this)
        DataStore.configurationStore.registerChangeListener(this)
        GroupManager.userInterface = GroupInterfaceAdapter(this)

        if (intent?.action == Intent.ACTION_VIEW) {
            onNewIntent(intent)
        }

        refreshNavMenu(DataStore.enableClashAPI)

        // sdk 33 notification
        if (Build.VERSION.SDK_INT >= 33) {
            val checkPermission =
                ContextCompat.checkSelfPermission(this@MainActivity, POST_NOTIFICATIONS)
            if (checkPermission != PackageManager.PERMISSION_GRANTED) {
                //动态申请
                ActivityCompat.requestPermissions(
                    this@MainActivity, arrayOf(POST_NOTIFICATIONS), 0
                )
            }
        }

        if (isPreview) {
            MaterialAlertDialogBuilder(this)
                .setTitle(BuildConfig.PRE_VERSION_NAME)
                .setMessage(R.string.preview_version_hint)
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }
    }

    private var edgeDownY = -1f

    /** 底栏隐藏样式：底部边缘上滑唤出，4 秒后自动收起（规格 §10.1）。 */
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (ChengliuAppearance.bottomBar(this) == ChengliuAppearance.BAR_HIDDEN &&
            ::binding.isInitialized
        ) {
            val density = resources.displayMetrics.density
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN ->
                    edgeDownY = if (ev.y > binding.root.height - 72f * density) ev.y else -1f
                android.view.MotionEvent.ACTION_MOVE -> {
                    if (edgeDownY > 0 && edgeDownY - ev.y > 56f * density &&
                        binding.bottomNav.visibility != android.view.View.VISIBLE
                    ) {
                        binding.bottomNav.visibility = android.view.View.VISIBLE
                        binding.bottomNav.postDelayed({
                            if (ChengliuAppearance.bottomBar(this) ==
                                ChengliuAppearance.BAR_HIDDEN
                            ) {
                                binding.bottomNav.visibility = android.view.View.GONE
                            }
                        }, 4000L)
                        edgeDownY = -1f
                    }
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onResume() {
        super.onResume()
        MessageStore.setCurrentActivity(this)

        if (DataStore.hideFromRecentApps) {
            applyHideFromRecentApps(DataStore.hideFromRecentApps)
        }
    }

    override fun onPostResume() {
        super.onPostResume()
        val restoredFragment =
            supportFragmentManager.findFragmentById(R.id.fragment_holder)
        if (restoredFragment != null && restoredFragment !== currentMainFragment) {
            currentMainFragment = restoredFragment
            syncNavChecked(restoredFragment)
            syncMainControls(
                fragment = restoredFragment,
                showWhenConnected = DataStore.serviceState == BaseService.State.Connected,
                animate = false,
            )
        }
    }

    fun applyHideFromRecentApps(hide: Boolean) {
        try {
            val activityManager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val tasks = activityManager.appTasks
            if (tasks.isNotEmpty()) {
                val task = tasks[0]
                task.setExcludeFromRecents(hide)
            }
        } catch (e: Exception) {
            Logs.w("Failed to set excludeFromRecents: ${e.message}")
        }
    }

    fun refreshNavMenu(clashApi: Boolean) {
        if (::navigation.isInitialized) {
            navigation.menu.findItem(R.id.nav_traffic)?.isVisible = clashApi
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_BOTTOM_TAB, currentBottomTabId)
    }

    /**
     * 底部四 tab 主导航：首页 ChengliuHomeFragment / 节点 ChengliuNodesFragment /
     * 提要求 AssistantChatFragment / 我的 ChengliuMineFragment。
     * 抽屉保留为次级入口（配置/分组/分流/设置/日志/工具/关于等）。
     */
    private fun setupBottomNav() {
        val bottomNav = binding.bottomNav
        // 外观中心：悬浮胶囊/贴底/隐藏 + 强调色贯穿（规格 §10）
        ChengliuAppearance.styleBottomNav(bottomNav)
        // 0.3.1 隐藏底栏时显示可见把手，点按唤出 6 秒，不再找不到助手页
        // 0.3.1 抽屉去 NekoBox 原皮：底色/文字/图标/选中面全跟澄流主题
        val pal = ChengliuAppearance.palette(this)
        val navStates = android.content.res.ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(pal.accent, pal.muted),
        )
        for (nv in listOf(binding.navView, binding.navViewBlack)) {
            nv.setBackgroundColor(pal.bg)
            nv.itemTextColor = navStates
            nv.itemIconTintList = navStates
            nv.itemShapeFillColor = android.content.res.ColorStateList.valueOf(pal.accentSoft)
        }
        val navHandle = binding.root.findViewById<android.view.View>(R.id.bottom_nav_handle)
        navHandle?.visibility = if (
            ChengliuAppearance.bottomBar(this) == ChengliuAppearance.BAR_HIDDEN
        ) android.view.View.VISIBLE else android.view.View.GONE
        navHandle?.setOnClickListener {
            bottomNav.visibility = android.view.View.VISIBLE
            bottomNav.postDelayed({
                if (ChengliuAppearance.bottomBar(this) == ChengliuAppearance.BAR_HIDDEN) {
                    bottomNav.visibility = android.view.View.GONE
                }
            }, 6000L)
        }
        binding.bottomNavDivider.visibility =
            if (ChengliuAppearance.bottomBar(this) == ChengliuAppearance.BAR_DOCKED) {
                android.view.View.VISIBLE
            } else {
                android.view.View.GONE
            }
        bottomNav.setOnItemSelectedListener { item ->
            if (!bottomNavReady) return@setOnItemSelectedListener true
            // 已在该 tab 时不重建 fragment，避免列表/聊天状态丢失
            if (item.itemId == currentBottomTabId &&
                bottomTabIdFor(currentMainFragment) == item.itemId
            ) {
                return@setOnItemSelectedListener true
            }
            displayFragmentWithId(item.itemId)
        }
        bottomNav.setOnItemReselectedListener { /* 重选当前 tab 不做事 */ }

        // 系统导航栏 inset 垫进底部导航，tab 不被手势条/三键栏压住
        val basePaddingBottom = bottomNav.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(bottomNav) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.updatePadding(bottom = basePaddingBottom + bars.bottom)
            insets
        }
        // fragment 区与流量条都抬到导航上方；导航实测高度变化（含 inset）时同步校准
        bottomNav.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            val rawHeight = bottom - top
            // 0.3.1 隐藏底栏时只留把手高度，内容区不再空着 64dp
            val height = if (ChengliuAppearance.bottomBar(this) ==
                ChengliuAppearance.BAR_HIDDEN &&
                bottomNav.visibility != android.view.View.VISIBLE
            ) (40 * resources.displayMetrics.density).toInt() else rawHeight
            if (height != oldBottom - oldTop) {
                binding.fragmentHolder.updateLayoutParams<android.view.ViewGroup.MarginLayoutParams> {
                    bottomMargin = height
                }
                binding.stats.updateLayoutParams<android.view.ViewGroup.MarginLayoutParams> {
                    bottomMargin = height
                }
                binding.bottomNavDivider.updateLayoutParams<android.view.ViewGroup.MarginLayoutParams> {
                    bottomMargin = height
                }
            }
        }
    }

    /** fragment 对应的底部 tab id；次级页面（抽屉打开的）返回 null。 */
    private fun bottomTabIdFor(fragment: Fragment?): Int? = when (fragment) {
        is ChengliuHomeFragment -> R.id.nav_home
        is ChengliuNodesFragment -> R.id.nav_home
        is ChengliuRouteFragment -> R.id.nav_split
        is AssistantChatFragment -> R.id.nav_assistant
        is ChengliuMineFragment -> R.id.nav_settings_tab
        else -> null
    }

    /** 同步底部导航与抽屉的选中态。次级页面保持上一个 tab 高亮。 */
    private fun syncNavChecked(fragment: Fragment) {
        val tabId = bottomTabIdFor(fragment)
        if (tabId != null) {
            currentBottomTabId = tabId
            if (binding.bottomNav.selectedItemId != tabId) {
                binding.bottomNav.selectedItemId = tabId
            }
        }
        // 抽屉选中态：提要求页与抽屉 nav_assistant_chat 是同一页，其余 tab 页清空抽屉选中
        val drawerId = if (fragment is AssistantChatFragment) R.id.nav_assistant_chat else null
        for (i in 0 until navigation.menu.size()) {
            val item = navigation.menu.getItem(i)
            if (item.hasSubMenu()) {
                val sub = item.subMenu!!
                for (j in 0 until sub.size()) {
                    sub.getItem(j).isChecked = sub.getItem(j).itemId == drawerId
                }
            } else {
                item.isChecked = item.itemId == drawerId
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)

        val uri = intent.data ?: return

        runOnDefaultDispatcher {
            // 深链清单见 chengliu-push/importer/README.md，各 scheme 取参数后走同一导入路
            when (uri.scheme) {
                // clash://install-config?url=&name=（FlClash 通用）、flclash 别名、
                // sing-box://import-remote-profile?url=#名称、surge:///install-config?url=
                "clash", "flclash", "sing-box", "surge" -> importSubscription(uri)
                // loon://import?sub=<订阅URL>
                "loon" -> importSubscriptionUrl(
                    uri.getQueryParameter("sub"),
                    uri.getQueryParameter("name"),
                )
                // shadowrocket://add/sub://<base64订阅URL>?remark=<名称>
                "shadowrocket" -> importSubscriptionUrl(
                    decodeShadowrocketSub(uri),
                    uri.getQueryParameter("remark"),
                )
                // quantumult-x:///add-resource?remote-resource=<JSON>
                "quantumult-x" -> importSubscriptionUrl(
                    decodeQuantumultXResource(uri.getQueryParameter("remote-resource")),
                    null,
                )
                "chengliu" -> when {
                    // chengliu://node?link=<单链>
                    uri.host == "node" -> {
                        val link = uri.getQueryParameter("link")
                        if (!link.isNullOrBlank()) importProfile(Uri.parse(link))
                    }
                    // chengliu://import?url=<订阅URL>
                    else -> importSubscription(uri)
                }
                "sn" -> if (uri.host == "subscription") {
                    importSubscription(uri)
                } else {
                    importProfile(uri)
                }
                else -> importProfile(uri)
            }
        }
    }

    /** 把已解出的订阅 URL 包成 clash 形态，复用 [importSubscription] 的确认与导入流程。 */
    private suspend fun importSubscriptionUrl(url: String?, name: String?) {
        if (url.isNullOrBlank()) return
        val builder = Uri.Builder()
            .scheme("clash")
            .authority("install-config")
            .appendQueryParameter("url", url)
        if (!name.isNullOrBlank()) builder.appendQueryParameter("name", name)
        importSubscription(builder.build())
    }

    private fun decodeShadowrocketSub(uri: Uri): String? {
        val raw = uri.toString()
        val marker = "sub://"
        val start = raw.indexOf(marker)
        if (start < 0) return null
        val encoded = raw.substring(start + marker.length).substringBefore('?')
            .substringBefore('#')
        if (encoded.isBlank()) return null
        return try {
            String(
                android.util.Base64.decode(
                    encoded,
                    android.util.Base64.DEFAULT or android.util.Base64.URL_SAFE,
                ),
                Charsets.UTF_8,
            ).trim().takeIf { it.startsWith("http") }
        } catch (e: Exception) {
            null
        }
    }

    private fun decodeQuantumultXResource(param: String?): String? {
        if (param.isNullOrBlank()) return null
        val trimmed = param.trim()
        if (trimmed.startsWith("http")) return trimmed
        return try {
            // {"server_remote":["<订阅URL>, tag=<名称>", ...]}
            val array = org.json.JSONObject(trimmed).optJSONArray("server_remote")
            val first = array?.optString(0).orEmpty()
            first.substringBefore(',').trim().takeIf { it.startsWith("http") }
        } catch (e: Exception) {
            null
        }
    }

    fun urlTest(): Int {
        if (!DataStore.serviceState.connected || connection.service == null) {
            error("not started")
        }
        return connection.service!!.urlTest()
    }

    suspend fun importSubscription(uri: Uri) {
        val group: ProxyGroup

        val url = uri.getQueryParameter("url")
        if (!url.isNullOrBlank()) {
            group = ProxyGroup(type = GroupType.SUBSCRIPTION)
            val subscription = SubscriptionBean()
            group.subscription = subscription

            // cleartext format
            subscription.link = url
            // sing-box 深链把名称放在 fragment：sing-box://import-remote-profile?url=#名称
            group.name = uri.getQueryParameter("name") ?: uri.fragment
        } else {
            val data = uri.encodedQuery.takeIf { !it.isNullOrBlank() } ?: return
            try {
                group = KryoConverters.deserialize(
                    ProxyGroup().apply { export = true }, Util.zlibDecompress(Util.b64Decode(data))
                ).apply {
                    export = false
                }
            } catch (e: Exception) {
                onMainDispatcher {
                    alert(e.readableMessage).show()
                }
                return
            }
        }

        val name = group.name.takeIf { !it.isNullOrBlank() } ?: group.subscription?.link
        ?: group.subscription?.token
        if (name.isNullOrBlank()) return

        group.name = group.name.takeIf { !it.isNullOrBlank() }
            ?: ("Subscription #" + System.currentTimeMillis())

        onMainDispatcher {

            displayFragmentWithId(R.id.nav_group)

            MaterialAlertDialogBuilder(this@MainActivity).setTitle(R.string.subscription_import)
                .setMessage(getString(R.string.subscription_import_message, name))
                .setPositiveButton(R.string.yes) { _, _ ->
                    runOnDefaultDispatcher {
                        finishImportSubscription(group)
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()

        }

    }

    private suspend fun finishImportSubscription(subscription: ProxyGroup) {
        GroupManager.createGroup(subscription)
        GroupUpdater.startUpdate(subscription, true)
    }

    suspend fun importProfile(uri: Uri) {
        val profile = try {
            parseProxies(uri.toString()).getOrNull(0) ?: error(getString(R.string.no_proxies_found))
        } catch (e: Exception) {
            onMainDispatcher {
                alert(e.readableMessage).show()
            }
            return
        }

        onMainDispatcher {
            MaterialAlertDialogBuilder(this@MainActivity).setTitle(R.string.profile_import)
                .setMessage(getString(R.string.profile_import_message, profile.displayName()))
                .setPositiveButton(R.string.yes) { _, _ ->
                    runOnDefaultDispatcher {
                        finishImportProfile(profile)
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }

    }

    private suspend fun finishImportProfile(profile: AbstractBean) {
        val targetId = DataStore.selectedGroupForImport()

        ProfileManager.createProfile(targetId, profile)

        onMainDispatcher {
            displayFragmentWithId(R.id.nav_configuration)

            snackbar(resources.getQuantityString(R.plurals.added, 1, 1)).show()
        }
    }

    override fun missingPlugin(profileName: String, pluginName: String) {
        val pluginEntity = PluginEntry.find(pluginName)

        // unknown exe or neko plugin
        if (pluginEntity == null) {
            snackbar(getString(R.string.plugin_unknown, pluginName)).show()
            return
        }

        // official exe

        MaterialAlertDialogBuilder(this).setTitle(R.string.missing_plugin)
            .setMessage(
                getString(
                    R.string.profile_requiring_plugin, profileName, pluginEntity.displayName
                )
            )
            .setPositiveButton(R.string.action_download) { _, _ ->
                showDownloadDialog(pluginEntity)
            }
            .setNeutralButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.action_learn_more) { _, _ ->
                launchCustomTab("https://matsuridayo.github.io/nb4a-plugin/")
            }
            .show()
    }

    private fun showDownloadDialog(pluginEntry: PluginEntry) {
        var index = 0
        var playIndex = -1
        var fdroidIndex = -1

        val items = mutableListOf<String>()
        if (pluginEntry.downloadSource.playStore) {
            items.add(getString(R.string.install_from_play_store))
            playIndex = index++
        }
        if (pluginEntry.downloadSource.fdroid) {
            items.add(getString(R.string.install_from_fdroid))
            fdroidIndex = index++
        }

        items.add(getString(R.string.download))
        val downloadIndex = index

        MaterialAlertDialogBuilder(this).setTitle(pluginEntry.name)
            .setItems(items.toTypedArray()) { _, which ->
                when (which) {
                    playIndex -> launchCustomTab("https://play.google.com/store/apps/details?id=${pluginEntry.packageName}")
                    fdroidIndex -> launchCustomTab("https://f-droid.org/packages/${pluginEntry.packageName}/")
                    downloadIndex -> launchCustomTab(pluginEntry.downloadSource.downloadLink)
                }
            }
            .show()
    }

    override fun onNavigationItemSelected(item: MenuItem): Boolean {
        if (item.isChecked) binding.drawerLayout.closeDrawers() else {
            return displayFragmentWithId(item.itemId)
        }
        return true
    }


    @SuppressLint("CommitTransaction")
    fun displayFragment(fragment: Fragment) {
        currentMainFragment = fragment
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragment_holder, fragment)
            .commitAllowingStateLoss()
        binding.drawerLayout.closeDrawers()
        syncNavChecked(fragment)
        syncMainControls(fragment, showWhenConnected = false, animate = true)
    }

    private fun syncMainControls(
        fragment: Any? = currentMainFragment
            ?: supportFragmentManager.findFragmentById(R.id.fragment_holder),
        showWhenConnected: Boolean,
        animate: Boolean,
    ) {
        // 首页自带大开关按钮，不再叠加 FAB/流量条，避免两个开关
        val showControls = fragment is ConfigurationFragment || DataStore.showBottomBar
        binding.stats.useExternalScrollDriver = fragment is ConfigurationFragment
        binding.stats.syncMainControls(
            showControls,
            DataStore.serviceState,
            showWhenConnected,
            animate,
        )
        binding.fab.animate().cancel()
        if (showControls) {
            binding.fab.show()
        } else {
            binding.fab.hideProgress()
            binding.fabProgress.hide()
            binding.fabProgress.visibility = View.INVISIBLE
            if (animate && binding.fab.isLaidOut) {
                binding.fab.hide()
            } else {
                binding.fab.visibility = View.INVISIBLE
            }
        }
    }

    private fun refreshConfigurationProfileState() {
        val fragment = currentMainFragment
            ?: supportFragmentManager.findFragmentById(R.id.fragment_holder)
        (fragment as? ConfigurationFragment)?.refreshProfileState()
    }

    fun driveBottomBar(scrollDy: Int) {
        binding.stats.onListScrolled(scrollDy)
    }

    /**
     * 统一导航入口：底部四 tab（nav_home/nav_nodes/nav_chat/nav_mine）与抽屉次级页面
     * （nav_configuration/nav_group/nav_route/nav_settings 等）都走这里，
     * 其他页面要跳转（如首页「换节点」去节点 tab）也调它。
     */
    fun displayFragmentWithId(@IdRes id: Int): Boolean {
        when (id) {
            R.id.nav_home -> displayFragment(ChengliuHomeFragment())
            R.id.nav_split -> displayFragment(ChengliuRouteFragment())
            R.id.nav_assistant -> displayFragment(AssistantChatFragment())
            R.id.nav_settings_tab -> displayFragment(ChengliuMineFragment())
            // 旧 id 别名：节点在首页下半部，提要求=助手，我的=设置
            R.id.nav_nodes -> displayFragment(ChengliuHomeFragment())
            R.id.nav_chat -> displayFragment(AssistantChatFragment())
            R.id.nav_mine -> displayFragment(ChengliuMineFragment())
            R.id.nav_appearance -> displayFragment(ChengliuAppearanceFragment())
            R.id.nav_speed_rank -> displayFragment(ChengliuSpeedRankFragment())
            R.id.nav_import_sheet -> {
                ChengliuImportSheet().show(supportFragmentManager, "chengliu_import")
                return true
            }

            R.id.nav_configuration -> {
                displayFragment(ConfigurationFragment())
            }

            R.id.nav_group -> displayFragment(GroupFragment())
            R.id.nav_route -> displayFragment(RouteFragment())
            R.id.nav_settings -> displayFragment(SettingsFragment())
            R.id.nav_assistant_chat -> displayFragment(AssistantChatFragment())
            R.id.nav_assistant_settings -> displayFragment(AssistantSettingsFragment())
            R.id.nav_traffic -> displayFragment(WebviewFragment())
            R.id.nav_tools -> displayFragment(ToolsFragment())
            R.id.nav_diagnostics -> startActivity(Intent(this, ChengliuDiagnosticsActivity::class.java))
            R.id.nav_logcat -> displayFragment(LogcatFragment())
            R.id.nav_faq -> {
                launchCustomTab("https://matsuridayo.github.io/")
                return false
            }

            R.id.nav_about -> displayFragment(AboutFragment())

            else -> return false
        }
        // 底部 tab id 不在抽屉菜单里、抽屉 id 不在底部菜单里，均须空安全
        navigation.menu.findItem(id)?.isChecked = true
        binding.bottomNav.menu.findItem(id)?.let { item ->
            currentBottomTabId = id
            if (!item.isChecked) binding.bottomNav.selectedItemId = id
        }
        return true
    }

    private fun changeState(
        state: BaseService.State,
        msg: String? = null,
        animate: Boolean = false,
        animateControls: Boolean = animate,
    ) {
        DataStore.serviceState = state
        refreshConfigurationProfileState()

        binding.fab.changeState(state, DataStore.serviceState, animate)
        binding.stats.changeState(state)
        syncMainControls(
            showWhenConnected = state == BaseService.State.Connected,
            animate = animateControls,
        )
        if (msg != null) snackbar(getString(R.string.vpn_error, msg)).show()
    }

    override fun snackbarInternal(text: CharSequence): Snackbar {
        return Snackbar.make(binding.coordinator, text, Snackbar.LENGTH_LONG).apply {
            anchorView = if (binding.fab.isShown) binding.fab else binding.bottomNav
        }
    }

    override fun stateChanged(state: BaseService.State, profileName: String?, msg: String?) {
        changeState(state, msg, true)
    }

    val connection = SagerConnection(SagerConnection.CONNECTION_ID_MAIN_ACTIVITY_FOREGROUND, true)
    override fun onServiceConnected(service: ISagerNetService) = changeState(
        try {
            BaseService.State.values()[service.state]
        } catch (_: RemoteException) {
            BaseService.State.Idle
        }
    )

    override fun onServiceDisconnected() = changeState(BaseService.State.Idle)
    override fun onBinderDied() {
        connection.disconnect(this)
        connection.connect(this, this)
    }

    private val connect = registerForActivityResult(VpnRequestActivity.StartService()) {
        if (it) snackbar(R.string.vpn_permission_denied).show()
    }

    // may NOT called when app is in background
    // ONLY do UI update here, write DB in bg process
    override fun cbSpeedUpdate(stats: SpeedDisplayData) {
        binding.stats.updateSpeed(stats.txRateProxy, stats.rxRateProxy)
    }

    override suspend fun cbTrafficUpdate(data: TrafficDataBatch) {
        ProfileManager.postUpdate(data.items)
    }

    override fun cbSelectorUpdate(id: Long) {
        val old = DataStore.selectedProxy
        DataStore.selectedProxy = id
        DataStore.currentProfile = id
        refreshConfigurationProfileState()
        runOnDefaultDispatcher {
            ProfileManager.postUpdate(old, true)
            ProfileManager.postUpdate(id, true)
        }
    }

    override fun onPreferenceDataStoreChanged(store: PreferenceDataStore, key: String) {
        when (key) {
            Key.SERVICE_MODE -> onBinderDied()
            Key.SHOW_BOTTOM_BAR -> syncMainControls(
                showWhenConnected = DataStore.showBottomBar,
                animate = true,
            )
            Key.PROXY_APPS, Key.BYPASS_MODE, Key.INDIVIDUAL -> {
                if (DataStore.serviceState.canStop) {
                    snackbar(getString(R.string.need_reload)).setAction(R.string.apply) {
                        SagerNet.reloadService()
                    }.show()
                }
            }
        }
    }

    override fun onStart() {
        connection.updateConnectionId(SagerConnection.CONNECTION_ID_MAIN_ACTIVITY_FOREGROUND)
        super.onStart()
    }

    override fun onStop() {
        connection.updateConnectionId(SagerConnection.CONNECTION_ID_MAIN_ACTIVITY_BACKGROUND)
        super.onStop()
    }

    override fun onDestroy() {
        super.onDestroy()
        GroupManager.userInterface = null
        DataStore.configurationStore.unregisterChangeListener(this)
        connection.disconnect(this)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (super.onKeyDown(keyCode, event)) return true
                binding.drawerLayout.open()
                navigation.requestFocus()
            }

            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (binding.drawerLayout.isOpen) {
                    binding.drawerLayout.close()
                    return true
                }
            }
        }

        if (super.onKeyDown(keyCode, event)) return true
        if (binding.drawerLayout.isOpen) return false

        val fragment =
            supportFragmentManager.findFragmentById(R.id.fragment_holder) as? ToolbarFragment
        return fragment?.onKeyDown(keyCode, event) == true
    }

}
