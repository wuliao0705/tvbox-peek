package io.nekohasekai.sagernet.ui

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import io.nekohasekai.sagernet.GroupType
import io.nekohasekai.sagernet.Key
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.assistant.AssistantStore
import io.nekohasekai.sagernet.assistant.NodeProbe
import io.nekohasekai.sagernet.bg.BaseService
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.onMainDispatcher
import io.nekohasekai.sagernet.ktx.readableMessage
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 澄流首页 P1（规格 §4.1 一屏三段 + §5 纸飞机 + §10 状态卡三样式）。
 *
 * - 顶栏：澄流字标 + 当前网络徽标（[NodeProbe.networkFingerprint] 类型，
 *   WiFi/移动/有线/未知，不显示 SSID 明文）；搜索唤出嵌入列表搜索行；
 *   ＋导入走 MainActivity.displayFragmentWithId(R.id.nav_import_sheet)。
 * - 状态卡：状态文案 + 本次上传/下载大数字（全部节点 rx/tx 累计的会话增量，
 *   基线为本页首次采样；DB 计数粒度决定刷新节奏，不编数）+ 64dp 绿色圆形
 *   纸飞机（ic_cl_plane）；整卡/按钮点按开关，长按重启核心
 *   [SagerNet.reloadService]；连接中呼吸光晕 alpha 动画，
 *   [ChengliuAppearance.reduceMotion] 时关动画只留静态光晕。
 *   三样式 standard/mini/big 由 [applyStatusCardStyle] 真改尺寸/显隐/居中。
 * - 当前节点卡：国家码块 + 名 + 来源徽标（助手推送/订阅名/我导入的）+
 *   测速小钮（[NodeProbe.probeAll] 单 id）+ 延迟/上传/下载三列
 *   （速度为计数增量/采样间隔）；失效红边 + 「点此换最快」
 *   （[NodeProbe.selectBest] force=true，用户明确操作）；点卡进详情
 *   ChengliuNodeDetailSheet（B 线 API）。
 * - 助手推送提醒卡：有助手推送节点且推送数与已关闭记录不同时显示，
 *   关闭存 SharedPreferences（新推送数变化后会再出现）。
 * - 下半部嵌入 [ChengliuNodesFragment] child fragment（embedded=true），
 *   分组 chips/闪电测速/节点卡/空状态/测速榜入口都在其中。
 */
class ChengliuHomeFragment : ToolbarFragment(R.layout.fragment_chengliu_home) {

    /** 兼容旧接入点：设置后快捷跳转回调这里（"nodes"/"route"/"assistant"）。 */
    var onNavigate: ((String) -> Unit)? = null

    private val connect = registerForActivityResult(VpnRequestActivity.StartService()) { denied ->
        if (denied) toast(getString(R.string.vpn_permission_denied))
        refresh()
    }

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 1000L)
        }
    }

    private var testingCurrent = false
    private var switchingFastest = false
    private var haloAnimator: ObjectAnimator? = null

    // 会话流量基线与速度采样（全部节点 rx/tx 累计增量）
    private var baseRx = -1L
    private var baseTx = -1L
    private var prevRx = -1L
    private var prevTx = -1L
    private var prevSampleMs = 0L
    private var upRate = -1L
    private var downRate = -1L
    private var netBadgeType = "unknown"
    private var netBadgeAtMs = 0L

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // 下半部嵌入节点列表
        if (childFragmentManager.findFragmentByTag(TAG_NODES) == null) {
            childFragmentManager.beginTransaction()
                .replace(R.id.clh2_nodes_container, ChengliuNodesFragment.embeddedInstance(), TAG_NODES)
                .commitNowAllowingStateLoss()
        }
        view.findViewById<View>(R.id.clh2_search_btn).setOnClickListener {
            nodesFragment()?.toggleSearch()
        }
        view.findViewById<View>(R.id.clh2_import_btn).setOnClickListener {
            (activity as? MainActivity)?.displayFragmentWithId(R.id.nav_import_sheet)
        }
        val toggle = View.OnClickListener { togglePower() }
        view.findViewById<View>(R.id.clh2_status_card).setOnClickListener(toggle)
        view.findViewById<View>(R.id.clh2_plane_btn).setOnClickListener(toggle)
        val restart = View.OnLongClickListener {
            restartCore()
            true
        }
        view.findViewById<View>(R.id.clh2_status_card).setOnLongClickListener(restart)
        view.findViewById<View>(R.id.clh2_plane_btn).setOnLongClickListener(restart)
        view.findViewById<View>(R.id.clh2_current_card).setOnClickListener {
            val id = DataStore.selectedProxy
            if (id != 0L) {
                // B 线 API：节点详情 sheet
                ChengliuNodeDetailSheet.show(parentFragmentManager, id)
            } else {
                toast(getString(R.string.clh_pick_node_first))
            }
        }
        view.findViewById<View>(R.id.clh2_current_test).setOnClickListener { testCurrent() }
        view.findViewById<View>(R.id.clh2_current_dead).setOnClickListener { switchFastest() }
        view.findViewById<View>(R.id.clh2_push_view).setOnClickListener {
            dismissPushCard(view)
            nodesFragment()?.showPushFilter()
        }
        view.findViewById<View>(R.id.clh2_push_close).setOnClickListener {
            dismissPushCard(view)
        }
        applyStatusCardStyle(view)
        ChengliuAppearance.paint(view)
        view.setBackgroundColor(ChengliuAppearance.palette(requireContext()).bg) // 0.3.1 节点区底色跟随主题
        refresh()
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        stopHalo()
        super.onPause()
    }

    override fun onDestroyView() {
        stopHalo()
        super.onDestroyView()
    }

    private fun nodesFragment(): ChengliuNodesFragment? =
        childFragmentManager.findFragmentByTag(TAG_NODES) as? ChengliuNodesFragment

    // ---- 状态卡三样式（规格 §10.1：标准/迷你/大按钮居中，布局真变） ----
    private fun applyStatusCardStyle(root: View) {
        val ctx = requireContext()
        val card = root.findViewById<LinearLayout>(R.id.clh2_status_card)
        val left = root.findViewById<LinearLayout>(R.id.clh2_status_left)
        val bigRow = root.findViewById<LinearLayout>(R.id.clh2_big_row)
        val statusText = root.findViewById<TextView>(R.id.clh2_status_text)
        val statusSub = root.findViewById<TextView>(R.id.clh2_status_sub)
        val upBig = root.findViewById<TextView>(R.id.clh2_up_big)
        val downBig = root.findViewById<TextView>(R.id.clh2_down_big)
        val wrap = root.findViewById<FrameLayout>(R.id.clh2_plane_wrap)
        val halo = root.findViewById<View>(R.id.clh2_plane_halo)
        val plane = root.findViewById<ImageButton>(R.id.clh2_plane_btn)

        fun setPlane(wrapDp: Int, planeDp: Int, paddingDp: Int) {
            wrap.layoutParams = (wrap.layoutParams as LinearLayout.LayoutParams).apply {
                width = dp(wrapDp)
                height = dp(wrapDp)
            }
            halo.layoutParams = FrameLayout.LayoutParams(dp(wrapDp), dp(wrapDp))
            plane.layoutParams = FrameLayout.LayoutParams(dp(planeDp), dp(planeDp)).apply {
                gravity = Gravity.CENTER
            }
            plane.setPadding(dp(paddingDp), dp(paddingDp), dp(paddingDp), dp(paddingDp))
        }

        when (ChengliuAppearance.statusCard(ctx)) {
            ChengliuAppearance.CARD_MINI -> {
                card.orientation = LinearLayout.HORIZONTAL
                card.gravity = Gravity.CENTER_VERTICAL
                card.minimumHeight = dp(64)
                card.setPadding(dp(16), dp(10), dp(12), dp(10))
                left.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                left.gravity = Gravity.NO_GRAVITY
                statusText.gravity = Gravity.NO_GRAVITY
                statusSub.gravity = Gravity.NO_GRAVITY
                bigRow.visibility = View.GONE
                setPlane(56, 48, 14)
                (wrap.layoutParams as LinearLayout.LayoutParams).apply {
                    marginStart = dp(10)
                    topMargin = 0
                    gravity = Gravity.NO_GRAVITY
                }
            }
            ChengliuAppearance.CARD_BIG -> {
                card.orientation = LinearLayout.VERTICAL
                card.gravity = Gravity.CENTER_HORIZONTAL
                card.minimumHeight = dp(232)
                card.setPadding(dp(18), dp(20), dp(18), dp(20))
                left.layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
                left.gravity = Gravity.CENTER_HORIZONTAL
                statusText.gravity = Gravity.CENTER
                statusSub.gravity = Gravity.CENTER
                bigRow.visibility = View.VISIBLE
                bigRow.gravity = Gravity.CENTER
                upBig.textSize = 30f
                downBig.textSize = 30f
                setPlane(104, 88, 26)
                (wrap.layoutParams as LinearLayout.LayoutParams).apply {
                    marginStart = 0
                    topMargin = dp(16)
                    gravity = Gravity.CENTER_HORIZONTAL
                }
            }
            else -> { // standard
                card.orientation = LinearLayout.HORIZONTAL
                card.gravity = Gravity.CENTER_VERTICAL
                card.minimumHeight = dp(108)
                card.setPadding(dp(18), dp(14), dp(14), dp(14))
                left.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                left.gravity = Gravity.NO_GRAVITY
                statusText.gravity = Gravity.NO_GRAVITY
                statusSub.gravity = Gravity.NO_GRAVITY
                bigRow.visibility = View.VISIBLE
                bigRow.gravity = Gravity.NO_GRAVITY
                upBig.textSize = 26f
                downBig.textSize = 26f
                setPlane(76, 64, 19)
                (wrap.layoutParams as LinearLayout.LayoutParams).apply {
                    marginStart = dp(10)
                    topMargin = 0
                    gravity = Gravity.NO_GRAVITY
                }
            }
        }
        card.requestLayout()
    }

    private fun togglePower() {
        val plane = view?.findViewById<View>(R.id.clh2_plane_btn)
        if (!ChengliuAppearance.reduceMotion(requireContext())) {
            plane?.animate()?.scaleX(0.94f)?.scaleY(0.94f)?.setDuration(90)
                ?.withEndAction {
                    plane.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                }?.start()
        }
        if (DataStore.serviceState.canStop) {
            SagerNet.stopService()
            refresh()
            return
        }
        if (DataStore.selectedProxy == 0L) {
            toast(getString(R.string.clh_pick_node_first))
            return
        }
        connect.launch(null)
    }

    private fun restartCore() {
        if (DataStore.serviceState.canStop) {
            SagerNet.reloadService()
            toast(getString(R.string.clh2_restart_core))
            refresh()
        } else {
            toast(getString(R.string.clh2_restart_need_connect))
        }
    }

    private fun testCurrent() {
        val id = DataStore.selectedProxy
        if (id == 0L) {
            toast(getString(R.string.clh_pick_node_first))
            return
        }
        if (testingCurrent) return
        testingCurrent = true
        val button = view?.findViewById<TextView>(R.id.clh2_current_test)
        button?.isEnabled = false
        button?.alpha = 0.55f
        button?.text = getString(R.string.clh_latency_testing)
        runOnDefaultDispatcher {
            try {
                NodeProbe.probeAll(profileIds = listOf(id), report = false)
                onMainDispatcher {
                    testingCurrent = false
                    button?.isEnabled = true
                    button?.alpha = 1f
                    button?.text = getString(R.string.clh2_test)
                    refresh()
                    nodesFragment()?.refreshNodes()
                }
            } catch (e: Exception) {
                Logs.w(e)
                onMainDispatcher {
                    testingCurrent = false
                    button?.isEnabled = true
                    button?.alpha = 1f
                    button?.text = getString(R.string.clh2_test)
                    toast(getString(R.string.clh_test_failed, e.readableMessage))
                }
            }
        }
    }

    private fun switchFastest() {
        if (switchingFastest) return
        switchingFastest = true
        runOnDefaultDispatcher {
            try {
                val out = NodeProbe.selectBest(force = true)
                onMainDispatcher {
                    switchingFastest = false
                    if (out.optBoolean("ok")) {
                        toast(getString(R.string.clh2_switched_fastest))
                    } else {
                        toast(
                            getString(
                                R.string.clh2_switch_failed,
                                out.optString("summary", out.optString("reason"))
                            )
                        )
                    }
                    refresh()
                    nodesFragment()?.refreshNodes()
                }
            } catch (e: Exception) {
                Logs.w(e)
                onMainDispatcher {
                    switchingFastest = false
                    toast(getString(R.string.clh2_switch_failed, e.readableMessage))
                }
            }
        }
    }

    private var lastPushCount = 0

    private fun dismissPushCard(root: View) {
        requireContext()
            .getSharedPreferences(PREFS_HOME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_DISMISSED_PUSH_COUNT, lastPushCount)
            .apply()
        root.findViewById<View>(R.id.clh2_push_card).visibility = View.GONE
    }

    private data class Snapshot(
        val current: ProxyEntity?,
        val currentSrcLabel: String?,
        val currentIsPush: Boolean,
        val pushCount: Int,
        val rx: Long,
        val tx: Long,
    )

    private fun refresh() {
        val root = view ?: return
        bindStatus(root)
        lifecycleScope.launch {
            val snap = withContext(Dispatchers.IO) {
                val all = SagerDatabase.proxyDao.getAll()
                val pushIds = AssistantStore.nodeProfileMap().values.toSet()
                val current = ProfileManager.getProfile(DataStore.selectedProxy)
                val group = current?.let {
                    SagerDatabase.groupDao.allGroups().firstOrNull { g -> g.id == it.groupId }
                }
                Snapshot(
                    current = current,
                    currentSrcLabel = when {
                        current == null -> null
                        current.id in pushIds -> null // 用字符串资源在主线程填
                        group?.type == GroupType.SUBSCRIPTION -> group.displayName()
                        else -> null
                    },
                    currentIsPush = current != null && current.id in pushIds,
                    pushCount = all.count { it.id in pushIds },
                    rx = all.sumOf { it.rx },
                    tx = all.sumOf { it.tx },
                )
            }
            if (view !== root) return@launch
            sampleTraffic(snap)
            bindTraffic(root, snap)
            bindCurrent(root, snap)
            bindPushCard(root, snap)
        }
    }

    private fun sampleTraffic(snap: Snapshot) {
        if (baseRx < 0) {
            baseRx = snap.rx
            baseTx = snap.tx
        }
        val now = System.currentTimeMillis()
        if (prevRx >= 0 && now > prevSampleMs) {
            val dtSec = (now - prevSampleMs) / 1000.0
            downRate = ((snap.rx - prevRx).coerceAtLeast(0) / dtSec).toLong()
            upRate = ((snap.tx - prevTx).coerceAtLeast(0) / dtSec).toLong()
        }
        prevRx = snap.rx
        prevTx = snap.tx
        prevSampleMs = now
    }

    private fun bindStatus(root: View) {
        val ctx = requireContext()
        val palette = ChengliuAppearance.palette(ctx)
        val state = DataStore.serviceState
        val on = state.canStop
        val plane = root.findViewById<ImageButton>(R.id.clh2_plane_btn)
        plane.setBackgroundResource(
            if (on) R.drawable.ic_clh2_plane_on_bg else R.drawable.ic_clh2_plane_off_bg
        )
        plane.imageTintList = ColorStateList.valueOf(
            if (on) palette.onAccent else palette.muted
        )
        root.findViewById<TextView>(R.id.clh2_status_text).text = getString(
            when (state) {
                BaseService.State.Connected -> R.string.clh2_state_connected_hint
                BaseService.State.Connecting -> R.string.clh_state_connecting
                BaseService.State.Stopping -> R.string.clh_state_stopping
                else -> R.string.clh2_state_off_hint
            }
        )
        val mode = getString(
            if (DataStore.globalMode) R.string.clh_sub_mode_global else R.string.clh_sub_mode_rule
        )
        val tun = getString(
            if (DataStore.serviceMode == Key.MODE_VPN) R.string.clh_sub_tun else R.string.clh_sub_proxy
        )
        root.findViewById<TextView>(R.id.clh2_status_sub).text = "$mode · $tun"
        // 网络指纹含 WiFi 信息读取 + 哈希，5 秒缓存一次，不必每秒算
        val nowMs = System.currentTimeMillis()
        if (nowMs - netBadgeAtMs > 5000L) {
            netBadgeAtMs = nowMs
            netBadgeType = NodeProbe.networkFingerprint().type
        }
        root.findViewById<TextView>(R.id.clh2_net_badge).text = getString(
            when (netBadgeType) {
                "wifi" -> R.string.clh2_net_wifi
                "mobile" -> R.string.clh2_net_mobile
                "ethernet" -> R.string.clh2_net_ethernet
                else -> R.string.clh2_net_unknown
            }
        )
        bindHalo(root, state == BaseService.State.Connecting)
    }

    private fun bindHalo(root: View, connecting: Boolean) {
        val halo = root.findViewById<View>(R.id.clh2_plane_halo)
        if (!connecting) {
            stopHalo()
            halo.visibility = View.GONE
            halo.alpha = 1f
            return
        }
        halo.visibility = View.VISIBLE
        if (ChengliuAppearance.reduceMotion(requireContext())) {
            stopHalo()
            halo.alpha = 0.6f
            return
        }
        if (haloAnimator?.isRunning == true) return
        haloAnimator = ObjectAnimator.ofFloat(halo, View.ALPHA, 0.25f, 1f).apply {
            duration = 900L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            start()
        }
    }

    private fun stopHalo() {
        haloAnimator?.cancel()
        haloAnimator = null
    }

    private fun bindTraffic(root: View, snap: Snapshot) {
        val ctx = requireContext()
        root.findViewById<TextView>(R.id.clh2_up_big).text =
            Formatter.formatFileSize(ctx, (snap.tx - baseTx).coerceAtLeast(0))
        root.findViewById<TextView>(R.id.clh2_down_big).text =
            Formatter.formatFileSize(ctx, (snap.rx - baseRx).coerceAtLeast(0))
        val connected = DataStore.serviceState.canStop
        root.findViewById<TextView>(R.id.clh2_cur_up).text =
            if (connected && upRate >= 0) {
                getString(R.string.speed, Formatter.formatFileSize(ctx, upRate))
            } else {
                getString(R.string.clh_unknown)
            }
        root.findViewById<TextView>(R.id.clh2_cur_down).text =
            if (connected && downRate >= 0) {
                getString(R.string.speed, Formatter.formatFileSize(ctx, downRate))
            } else {
                getString(R.string.clh_unknown)
            }
    }

    private fun bindCurrent(root: View, snap: Snapshot) {
        val ctx = requireContext()
        val palette = ChengliuAppearance.palette(ctx)
        val card = root.findViewById<View>(R.id.clh2_current_card)
        val cc = root.findViewById<TextView>(R.id.clh2_current_cc)
        val name = root.findViewById<TextView>(R.id.clh2_current_name)
        val src = root.findViewById<TextView>(R.id.clh2_current_src)
        val sub = root.findViewById<TextView>(R.id.clh2_current_sub)
        val lat = root.findViewById<TextView>(R.id.clh2_cur_lat)
        val deadHint = root.findViewById<View>(R.id.clh2_current_dead)
        val current = snap.current
        if (current == null) {
            card.setBackgroundResource(R.drawable.ic_clh_card_bg)
            cc.text = getString(R.string.clh_unknown)
            name.text = getString(R.string.clh_no_node)
            src.visibility = View.GONE
            sub.text = getString(R.string.clh_no_node_sub)
            lat.text = getString(R.string.clh_unknown)
            lat.setTextColor(palette.muted)
            deadHint.visibility = View.GONE
            return
        }
        val displayName = runCatching { current.displayName() }.getOrDefault("")
        cc.text = countryCode(displayName)
        name.text = displayName.ifBlank { getString(R.string.clh_no_node) }
        src.visibility = View.VISIBLE
        src.text = when {
            snap.currentIsPush -> getString(R.string.clh_src_push)
            snap.currentSrcLabel != null -> snap.currentSrcLabel
            else -> getString(R.string.clh_src_mine)
        }
        src.setBackgroundResource(
            if (snap.currentIsPush) R.drawable.ic_clh_src_push_bg else R.drawable.ic_clh_src_mine_bg
        )
        src.setTextColor(if (snap.currentIsPush) palette.accentBright else palette.muted)
        val address = runCatching { current.displayAddress() }.getOrDefault("")
        sub.text = listOf(current.displayType(), address)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
        val latText = ChengliuAppearance.latencyText(ctx, current.ping, current.status)
        lat.text = if (current.status == 1 &&
            ChengliuAppearance.latencyStyle(ctx) != ChengliuAppearance.LATENCY_SIGNAL
        ) {
            getString(R.string.available, current.ping)
        } else {
            latText
        }
        lat.setTextColor(ChengliuAppearance.latencyColor(ctx, current.ping, current.status))
        val dead = current.status == 2 || current.status == 3
        card.setBackgroundResource(
            if (dead) R.drawable.ic_clh2_card_dead_bg else R.drawable.ic_clh_card_bg
        )
        deadHint.visibility = if (dead) View.VISIBLE else View.GONE
    }

    private fun bindPushCard(root: View, snap: Snapshot) {
        lastPushCount = snap.pushCount
        val dismissed = requireContext()
            .getSharedPreferences(PREFS_HOME, Context.MODE_PRIVATE)
            .getInt(KEY_DISMISSED_PUSH_COUNT, -1)
        val card = root.findViewById<View>(R.id.clh2_push_card)
        if (snap.pushCount > 0 && snap.pushCount != dismissed) {
            root.findViewById<TextView>(R.id.clh2_push_text).text =
                getString(R.string.clh2_push_reminder, snap.pushCount)
            card.visibility = View.VISIBLE
        } else {
            card.visibility = View.GONE
        }
    }

    private fun toast(text: String) {
        val main = activity as? MainActivity
        if (main != null) main.snackbar(text).show()
        else Toast.makeText(requireContext(), text, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    companion object {
        const val NAV_NODES = "nodes"
        const val NAV_ROUTE = "route"
        const val NAV_ASSISTANT = "assistant"
        private const val TAG_NODES = "chengliu_home_nodes"
        private const val PREFS_HOME = "chengliu_home"
        private const val KEY_DISMISSED_PUSH_COUNT = "dismissed_push_count"

        /** 从节点名识别国家标记；识别不出如实显示 --，不猜。 */
        fun countryCode(name: String): String {
            val n = name.lowercase()
            return when {
                listOf("日本", "东京", "大阪", "japan", "tokyo", " jp", "jp ").any { it in n } ||
                    n.startsWith("jp") -> "JP"
                listOf("韩国", "首尔", "korea", "seoul", " kr", "kr ").any { it in n } ||
                    n.startsWith("kr") -> "KR"
                listOf("香港", "hong kong", "hongkong", " hk", "hk ").any { it in n } ||
                    n.startsWith("hk") -> "HK"
                listOf("台湾", "台北", "taiwan", "taipei", " tw", "tw ").any { it in n } ||
                    n.startsWith("tw") -> "TW"
                listOf("新加坡", "singapore", " sg", "sg ").any { it in n } ||
                    n.startsWith("sg") -> "SG"
                listOf("美国", "洛杉矶", "america", "united states", " us", "us ").any { it in n } ||
                    n.startsWith("us") -> "US"
                listOf("英国", "伦敦", "london", " uk", "uk ").any { it in n } ||
                    n.startsWith("uk") -> "UK"
                listOf("德国", "法兰克福", "germany", "frankfurt", " de", "de ").any { it in n } ||
                    n.startsWith("de") -> "DE"
                else -> "--"
            }
        }
    }
}
