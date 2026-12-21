package io.nekohasekai.sagernet.ui

import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.Formatter
import android.view.View
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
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
import io.nekohasekai.sagernet.group.RawUpdater
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.SubscriptionFoundException
import io.nekohasekai.sagernet.ktx.onMainDispatcher
import io.nekohasekai.sagernet.ktx.readableMessage
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 澄流首页（UI 改造 B 线）。视觉对齐 chengliu-preview.html #page-home。
 *
 * 真实数据口径（不造假）：
 * - 开关：[SagerNet.stopService] / [VpnRequestActivity.StartService]（与 MainActivity FAB 同路，
 *   VPN 授权弹窗走系统流程）；状态读 [DataStore.serviceState]，可见期间 1s 轮询刷新。
 * - 当前节点：[DataStore.selectedProxy] -> [ProfileManager.getProfile]；来源标记靠
 *   [AssistantStore.nodeIdOf] 映射（有映射=助手推送，无=我导入的）。
 * - 延迟：节点 status==1 时的 ping（测速回写值）；统计格点按走
 *   [MainActivity.urlTest] 测当前连接（与 StatsBar 同路），未连接/未测显示 --。
 * - 出口 IP：App 内无出口查询接口（CommandDispatcher 亦标注 exitIp 未测），如实显示 --。
 * - 流量：全部节点 rx/tx 累计（无今日分桶数据，标签写「累计流量」不冒充今日）。
 * - 模式：现有只有 [DataStore.globalMode] 布尔（规则/全局），无直连设置，
 *   故分段只有两档，不做假的直连档。
 * - 快捷入口：测速=[NodeProbe.probeAll]（回写 status/ping、更新当前网络榜；
 *   report=false 不回传助手；注意 probeAll 内含 autoRepair 自动切换既有行为）；
 *   导入=剪贴板 [RawUpdater.parseRaw] 落库 / 扫码 [ScannerActivity]；
 *   分流/提要求/换节点走 [onNavigate] 回调，未设置时回退 MainActivity 现有
 *   displayFragmentWithId / displayFragment 机制。
 */
class ChengliuHomeFragment : ToolbarFragment(R.layout.fragment_chengliu_home) {

    /** A 线底栏接入点：设置后快捷入口/换节点都回调这里（"nodes"/"route"/"assistant"）。 */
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
    private var testingAll = false
    private var testingLatency = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        toolbar.navigationIcon?.setTint(
            ContextCompat.getColor(requireContext(), R.color.cl_text)
        )
        view.findViewById<ImageButton>(R.id.clh_power).setOnClickListener { togglePower() }
        view.findViewById<View>(R.id.clh_change_node).setOnClickListener { navigate(NAV_NODES) }
        view.findViewById<View>(R.id.clh_current_row).setOnClickListener { navigate(NAV_NODES) }
        view.findViewById<View>(R.id.clh_mode_rule).setOnClickListener { setMode(global = false) }
        view.findViewById<View>(R.id.clh_mode_global).setOnClickListener { setMode(global = true) }
        view.findViewById<View>(R.id.clh_quick_test).setOnClickListener { testAll() }
        view.findViewById<View>(R.id.clh_quick_import).setOnClickListener { showImportDialog() }
        view.findViewById<View>(R.id.clh_quick_route).setOnClickListener { navigate(NAV_ROUTE) }
        view.findViewById<View>(R.id.clh_quick_ask).setOnClickListener { navigate(NAV_ASSISTANT) }
        view.findViewById<View>(R.id.clh_stat_latency_cell).setOnClickListener { testLatency() }
        refresh()
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    private fun navigate(target: String) {
        val callback = onNavigate
        if (callback != null) {
            callback(target)
            return
        }
        val main = activity as? MainActivity ?: return
        when (target) {
            NAV_NODES -> main.displayFragmentWithId(R.id.nav_nodes)
            NAV_ROUTE -> main.displayFragmentWithId(R.id.nav_route)
            NAV_ASSISTANT -> main.displayFragmentWithId(R.id.nav_chat)
        }
    }

    private fun togglePower() {
        if (DataStore.serviceState.canStop) {
            SagerNet.stopService()
            refresh()
            return
        }
        if (DataStore.selectedProxy == 0L) {
            toast(getString(R.string.clh_pick_node_first))
            navigate(NAV_NODES)
            return
        }
        connect.launch(null)
    }

    private fun setMode(global: Boolean) {
        if (DataStore.globalMode == global) return
        DataStore.globalMode = global
        refresh()
        if (DataStore.serviceState.canStop) {
            val main = activity as? MainActivity
            if (main != null) {
                main.snackbar(getString(R.string.clh_mode_applied_reload))
                    .setAction(R.string.apply) { SagerNet.reloadService() }
                    .show()
            } else {
                SagerNet.reloadService()
            }
        }
    }

    private fun testAll() {
        if (testingAll) return
        testingAll = true
        toast(getString(R.string.clh_testing_all))
        runOnDefaultDispatcher {
            try {
                val out = NodeProbe.probeAll(report = false)
                val results = out.optJSONArray("results")
                val total = results?.length() ?: 0
                var ok = 0
                if (results != null) {
                    for (i in 0 until results.length()) {
                        if (results.optJSONObject(i)?.optBoolean("success") == true) ok++
                    }
                }
                onMainDispatcher {
                    testingAll = false
                    if (total == 0) toast(getString(R.string.clh_no_nodes_to_test))
                    else toast(getString(R.string.clh_test_done, total, ok))
                    refresh()
                }
            } catch (e: Exception) {
                Logs.w(e)
                onMainDispatcher {
                    testingAll = false
                    toast(getString(R.string.clh_test_failed, e.readableMessage))
                }
            }
        }
    }

    private fun testLatency() {
        val main = activity as? MainActivity ?: return
        if (!DataStore.serviceState.connected || testingLatency) {
            refresh()
            return
        }
        testingLatency = true
        view?.findViewById<TextView>(R.id.clh_stat_latency_sub)?.text =
            getString(R.string.clh_latency_testing)
        runOnDefaultDispatcher {
            try {
                val elapsed = main.urlTest()
                onMainDispatcher {
                    testingLatency = false
                    view?.findViewById<TextView>(R.id.clh_stat_latency)?.text =
                        getString(R.string.available, elapsed)
                    view?.findViewById<TextView>(R.id.clh_stat_latency_sub)?.text =
                        getString(R.string.clh_latency_hint)
                }
            } catch (e: Exception) {
                Logs.w(e)
                onMainDispatcher {
                    testingLatency = false
                    toast(getString(R.string.clh_test_failed, e.readableMessage))
                    refresh()
                }
            }
        }
    }

    private fun showImportDialog() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.clh_import_title)
            .setItems(
                arrayOf(
                    getString(R.string.clh_import_clipboard),
                    getString(R.string.clh_import_qr),
                )
            ) { _, which ->
                when (which) {
                    0 -> importFromClipboard()
                    1 -> startActivity(Intent(requireContext(), ScannerActivity::class.java))
                }
            }
            .show()
    }

    /** 与 ConfigurationFragment 剪贴板导入同路：parseRaw -> createProfile；订阅链接交 MainActivity。 */
    private fun importFromClipboard() {
        val text = SagerNet.getClipboardText()
        if (text.isBlank()) {
            toast(getString(R.string.clipboard_empty))
            return
        }
        runOnDefaultDispatcher {
            try {
                val proxies = RawUpdater.parseRaw(text)
                if (proxies.isNullOrEmpty()) {
                    onMainDispatcher { toast(getString(R.string.no_proxies_found_in_clipboard)) }
                } else {
                    val targetId = DataStore.selectedGroupForImport()
                    for (proxy in proxies) ProfileManager.createProfile(targetId, proxy)
                    onMainDispatcher {
                        toast(getString(R.string.clh_imported_count, proxies.size))
                        refresh()
                    }
                }
            } catch (e: SubscriptionFoundException) {
                val uri: Uri = if (e.link.startsWith("sn://")) e.link.toUri() else Uri.parse(e.link)
                val main = activity as? MainActivity
                if (main != null) main.importSubscription(uri)
                else onMainDispatcher { toast(getString(R.string.clh_import_failed, e.readableMessage)) }
            } catch (e: Exception) {
                Logs.w(e)
                onMainDispatcher { toast(getString(R.string.clh_import_failed, e.readableMessage)) }
            }
        }
    }

    private data class Snapshot(
        val current: ProxyEntity?,
        val currentIsPush: Boolean,
        val total: Int,
        val pushCount: Int,
        val rx: Long,
        val tx: Long,
    )

    private fun refresh() {
        val root = view ?: return
        // 服务状态/模式不读 DB，先同步刷，保证开关反馈即时
        bindPower(root)
        bindMode(root)
        lifecycleScope.launch {
            val snap = withContext(Dispatchers.IO) {
                val all = SagerDatabase.proxyDao.getAll()
                val pushIds = AssistantStore.nodeProfileMap().values.toSet()
                val current = ProfileManager.getProfile(DataStore.selectedProxy)
                Snapshot(
                    current = current,
                    currentIsPush = current != null && current.id in pushIds,
                    total = all.size,
                    pushCount = all.count { it.id in pushIds },
                    rx = all.sumOf { it.rx },
                    tx = all.sumOf { it.tx },
                )
            }
            if (view !== root) return@launch
            bindCurrent(root, snap)
            bindStats(root, snap)
        }
    }

    private fun bindPower(root: View) {
        val state = DataStore.serviceState
        val power = root.findViewById<ImageButton>(R.id.clh_power)
        val on = state.canStop
        power.setBackgroundResource(
            if (on) R.drawable.ic_clh_power_on_bg else R.drawable.ic_clh_power_off_bg
        )
        power.imageTintList = ColorStateList.valueOf(
            ContextCompat.getColor(
                requireContext(),
                if (on) R.color.cl_accent else R.color.cl_muted
            )
        )
        // 发光：开启时抬高 + 青绿阴影（API 28+ 支持彩色阴影，低版本只有普通阴影）
        power.elevation = if (on) 24f else 0f
        if (Build.VERSION.SDK_INT >= 28) {
            val glow = ContextCompat.getColor(requireContext(), R.color.cl_accent)
            power.outlineAmbientShadowColor = glow
            power.outlineSpotShadowColor = glow
        }
        root.findViewById<TextView>(R.id.clh_power_state).text = getString(
            when (state) {
                BaseService.State.Connected -> R.string.clh_state_connected
                BaseService.State.Connecting -> R.string.clh_state_connecting
                BaseService.State.Stopping -> R.string.clh_state_stopping
                else -> R.string.clh_state_off
            }
        )
        val mode = getString(
            if (DataStore.globalMode) R.string.clh_sub_mode_global else R.string.clh_sub_mode_rule
        )
        val tun = getString(
            if (DataStore.serviceMode == Key.MODE_VPN) R.string.clh_sub_tun else R.string.clh_sub_proxy
        )
        root.findViewById<TextView>(R.id.clh_power_sub).text = "$mode · $tun"
    }

    private fun bindMode(root: View) {
        val global = DataStore.globalMode
        bindSeg(root.findViewById(R.id.clh_mode_rule), !global)
        bindSeg(root.findViewById(R.id.clh_mode_global), global)
    }

    private fun bindSeg(text: TextView, selected: Boolean) {
        text.setBackgroundResource(if (selected) R.drawable.ic_clh_seg_on_bg else 0)
        text.setTextColor(
            ContextCompat.getColor(
                requireContext(),
                if (selected) R.color.cl_accent_bright else R.color.cl_muted
            )
        )
    }

    private fun bindCurrent(root: View, snap: Snapshot) {
        val cc = root.findViewById<TextView>(R.id.clh_current_cc)
        val name = root.findViewById<TextView>(R.id.clh_current_name)
        val src = root.findViewById<TextView>(R.id.clh_current_src)
        val sub = root.findViewById<TextView>(R.id.clh_current_sub)
        val lat = root.findViewById<TextView>(R.id.clh_current_lat)
        val current = snap.current
        if (current == null) {
            cc.text = getString(R.string.clh_unknown)
            name.text = getString(R.string.clh_no_node)
            src.visibility = View.GONE
            sub.text = getString(R.string.clh_no_node_sub)
            lat.text = getString(R.string.clh_unknown)
            return
        }
        val displayName = runCatching { current.displayName() }.getOrDefault("")
        cc.text = countryCode(displayName)
        name.text = displayName.ifBlank { getString(R.string.clh_no_node) }
        src.visibility = View.VISIBLE
        src.text = getString(if (snap.currentIsPush) R.string.clh_src_push else R.string.clh_src_mine)
        src.setBackgroundResource(
            if (snap.currentIsPush) R.drawable.ic_clh_src_push_bg else R.drawable.ic_clh_src_mine_bg
        )
        src.setTextColor(
            ContextCompat.getColor(
                requireContext(),
                if (snap.currentIsPush) R.color.cl_accent_bright else R.color.cl_muted
            )
        )
        val address = runCatching { current.displayAddress() }.getOrDefault("")
        sub.text = listOf(current.displayType(), address)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
        bindLatency(lat, current)
    }

    private fun bindStats(root: View, snap: Snapshot) {
        // 出口 IP 无真实接口，保持 --（布局默认），不编数
        val latCell = root.findViewById<TextView>(R.id.clh_stat_latency)
        val latSub = root.findViewById<TextView>(R.id.clh_stat_latency_sub)
        if (!testingLatency) {
            val current = snap.current
            if (current != null && current.status == 1) {
                latCell.text = getString(R.string.available, current.ping)
                latSub.text = getString(R.string.clh_latency_hint)
            } else {
                latCell.text = getString(R.string.clh_unknown)
                latSub.text = getString(R.string.clh_latency_untested)
            }
        }
        val ctx = requireContext()
        root.findViewById<TextView>(R.id.clh_stat_traffic).text =
            Formatter.formatFileSize(ctx, snap.rx + snap.tx)
        root.findViewById<TextView>(R.id.clh_stat_traffic_sub).text = getString(
            R.string.clh_traffic_detail,
            Formatter.formatFileSize(ctx, snap.rx),
            Formatter.formatFileSize(ctx, snap.tx),
        )
        root.findViewById<TextView>(R.id.clh_stat_pool).text =
            getString(R.string.clh_pool_count, snap.total)
        root.findViewById<TextView>(R.id.clh_stat_pool_sub).text = getString(
            R.string.clh_pool_detail, snap.pushCount, snap.total - snap.pushCount
        )
    }

    private fun bindLatency(lat: TextView, profile: ProxyEntity) {
        when {
            profile.status == 1 -> {
                lat.text = profile.ping.toString()
                lat.setTextColor(
                    ContextCompat.getColor(
                        requireContext(),
                        when {
                            profile.ping <= 150 -> R.color.cl_accent
                            profile.ping <= 300 -> R.color.cl_warn
                            else -> R.color.cl_bad
                        }
                    )
                )
            }
            profile.status == 2 || profile.status == 3 -> {
                lat.text = getString(R.string.clh_unknown)
                lat.setTextColor(ContextCompat.getColor(requireContext(), R.color.cl_bad))
            }
            else -> {
                lat.text = getString(R.string.clh_unknown)
                lat.setTextColor(ContextCompat.getColor(requireContext(), R.color.cl_muted))
            }
        }
    }

    private fun toast(text: String) {
        val main = activity as? MainActivity
        if (main != null) main.snackbar(text).show()
        else Toast.makeText(requireContext(), text, Toast.LENGTH_SHORT).show()
    }

    companion object {
        const val NAV_NODES = "nodes"
        const val NAV_ROUTE = "route"
        const val NAV_ASSISTANT = "assistant"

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
