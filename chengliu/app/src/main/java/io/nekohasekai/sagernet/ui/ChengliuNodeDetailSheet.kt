package io.nekohasekai.sagernet.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.assistant.AssistantStore
import io.nekohasekai.sagernet.assistant.NodeProbe
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.fmt.v2ray.StandardV2RayBean
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.onMainDispatcher
import io.nekohasekai.sagernet.ktx.readableMessage
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * 澄流节点详情 sheet（P2，设计规格 §4.5）。
 *
 * 真实数据口径（不造假）：
 * - 旗面国家码复用 [ChengliuHomeFragment.countryCode]（识别不出 --）；
 *   协议 [ProxyEntity.displayType]；传输仅 VMess/VLESS/Trojan
 *   （[StandardV2RayBean.type]/security）有真字段，其余如实 --；
 *   来源靠 [AssistantStore.nodeIdOf] 判助手推送。
 * - WiFi/移动双榜：[NodeProbe] 分榜文件 filesDir/assistant-scores.json
 *   是真数据（按网络指纹 type 分开存），按 profileId 在 wifi/mobile
 *   两类榜里找本节点成绩；没有就如实「暂无分榜数据」。
 * - 出口 IP：App 内无出口检测接口，点按也如实 --，不编数。
 * - 连接走 [NodeProbe.switchTo]（写 selectedProxy/selectedGroup，
 *   已连接则 reload，与节点页同路）；测速 [NodeProbe.probeAll]
 *   单节点（report=false）；复制链接 [ProxyEntity.toStdLink]，
 *   无标准链接的协议复制名称+地址并注明；删除二次确认后
 *   [ProfileManager.deleteProfile]（无回收站 API，如实说明不可恢复）。
 * - 收藏无数据模型，不做假按钮。
 */
class ChengliuNodeDetailSheet : BottomSheetDialogFragment() {

    private var profileId: Long = 0L
    private var profile: ProxyEntity? = null
    private var testing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        profileId = arguments?.getLong(ARG_PROFILE_ID) ?: 0L
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.layout_chengliu_node_detail, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.findViewById<View>(R.id.clr_detail_connect).setOnClickListener { connect() }
        view.findViewById<View>(R.id.clr_detail_test).setOnClickListener { test() }
        view.findViewById<View>(R.id.clr_detail_copy).setOnClickListener { copyLink() }
        view.findViewById<View>(R.id.clr_detail_delete).setOnClickListener { confirmDelete() }
        view.findViewById<View>(R.id.clr_detail_exit_row).setOnClickListener {
            // 无出口检测接口：点按如实提示，不编 IP
            toast(getString(R.string.clr_detail_exit_ip_none))
        }
        ChengliuAppearance.paint(view)
        reload()
    }

    private data class Snapshot(
        val profile: ProxyEntity?,
        val isPush: Boolean,
        val groupName: String?,
        val wifiBoard: String?,
        val mobileBoard: String?,
    )

    private fun reload() {
        val root = view ?: return
        // 后台线程里不能调 Fragment.getString，先在主线程取好双榜文案
        val boardFmt = getString(R.string.clr_detail_board_value)
        val latencyFmt = getString(R.string.clr_detail_latency_value)
        val unknownText = getString(R.string.clh_unknown)
        lifecycleScope.launch {
            val snap = withContext(Dispatchers.IO) {
                val found = ProfileManager.getProfile(profileId)
                Snapshot(
                    profile = found,
                    isPush = found != null && AssistantStore.nodeIdOf(found.id) != null,
                    groupName = found?.let {
                        SagerDatabase.groupDao.getById(it.groupId)?.displayName()
                    },
                    wifiBoard = boardText("wifi", boardFmt, latencyFmt, unknownText),
                    mobileBoard = boardText("mobile", boardFmt, latencyFmt, unknownText),
                )
            }
            if (view !== root) return@launch
            profile = snap.profile
            if (snap.profile == null) {
                toast(getString(R.string.clr_detail_not_found))
                dismissAllowingStateLoss()
                return@launch
            }
            bind(root, snap)
            ChengliuAppearance.paint(root)
        }
    }

    private fun bind(root: View, snap: Snapshot) {
        val node = snap.profile ?: return
        val ctx = requireContext()
        val palette = ChengliuAppearance.palette(ctx)
        val name = runCatching { node.displayName() }.getOrDefault("")
        val address = runCatching { node.displayAddress() }.getOrDefault("")
        val protocol = runCatching { node.displayType() }.getOrDefault("")
        root.findViewById<TextView>(R.id.clr_detail_cc).text =
            ChengliuHomeFragment.countryCode(name)
        root.findViewById<TextView>(R.id.clr_detail_name).text = name
        val src = root.findViewById<TextView>(R.id.clr_detail_src)
        src.text = getString(
            if (snap.isPush) R.string.clr_detail_src_push else R.string.clr_detail_src_mine
        )
        src.setBackgroundResource(
            if (snap.isPush) R.drawable.ic_clh_src_push_bg else R.drawable.ic_clh_src_mine_bg
        )
        src.setTextColor(if (snap.isPush) palette.accentBright else palette.muted)
        root.findViewById<TextView>(R.id.clr_detail_sub).text =
            listOf(protocol, address).filter { it.isNotBlank() }.joinToString(" · ")
        root.findViewById<TextView>(R.id.clr_detail_protocol).text =
            protocol.ifBlank { getString(R.string.clh_unknown) }
        root.findViewById<TextView>(R.id.clr_detail_transport).text = transportText(node)
        root.findViewById<TextView>(R.id.clr_detail_source).text = getString(
            if (snap.isPush) R.string.clr_detail_src_push else R.string.clr_detail_src_mine
        )
        root.findViewById<TextView>(R.id.clr_detail_address).text =
            address.ifBlank { getString(R.string.clh_unknown) }
        root.findViewById<TextView>(R.id.clr_detail_group).text =
            snap.groupName ?: getString(R.string.clh_unknown)
        bindLatency(root, node)
        root.findViewById<TextView>(R.id.clr_detail_board_wifi).text =
            snap.wifiBoard ?: getString(R.string.clr_detail_board_none)
        root.findViewById<TextView>(R.id.clr_detail_board_mobile).text =
            snap.mobileBoard ?: getString(R.string.clr_detail_board_none)
        val connectBtn = root.findViewById<TextView>(R.id.clr_detail_connect)
        val isCurrent = node.id == DataStore.selectedProxy
        connectBtn.text = getString(
            if (isCurrent) R.string.clr_detail_current else R.string.clr_detail_connect
        )
        connectBtn.alpha = if (isCurrent) 0.55f else 1f
    }

    private fun bindLatency(root: View, node: ProxyEntity) {
        val ctx = requireContext()
        val latency = root.findViewById<TextView>(R.id.clr_detail_latency)
        val status = root.findViewById<TextView>(R.id.clr_detail_status)
        when (node.status) {
            1 -> {
                val text = ChengliuAppearance.latencyText(ctx, node.ping, node.status)
                latency.text = if (
                    ChengliuAppearance.latencyStyle(ctx) ==
                    ChengliuAppearance.LATENCY_NUMBER
                ) {
                    getString(R.string.clr_detail_latency_value, node.ping)
                } else {
                    text
                }
                status.text = getString(R.string.clr_detail_status_ok)
            }
            2, 3 -> {
                latency.text = getString(R.string.clh_unknown)
                status.text = getString(R.string.clr_detail_status_timeout)
            }
            else -> {
                latency.text = getString(R.string.clh_unknown)
                status.text = getString(R.string.clr_detail_status_untested)
            }
        }
        latency.setTextColor(
            ChengliuAppearance.latencyColor(ctx, node.ping, node.status)
        )
    }

    /** 传输：只有 StandardV2RayBean 系有 type/security 真字段，其余 --。 */
    private fun transportText(node: ProxyEntity): String {
        val bean = runCatching { node.requireBean() }.getOrNull()
        if (bean is StandardV2RayBean) {
            val parts = listOf(bean.type, bean.security)
                .map { it?.trim().orEmpty() }
                .filter { it.isNotBlank() && it != "none" }
            if (parts.isNotEmpty()) return parts.joinToString(" + ").uppercase()
        }
        return getString(R.string.clh_unknown)
    }

    /**
     * 双榜成绩：读 NodeProbe 分榜文件（filesDir/assistant-scores.json，
     * 结构 networks{key:{type,entries{nodeId:{profileId,score,probes,
     * last{latencyMs}}}}}），在指定 type 的榜里找本节点。
     * 多个同 type 网络（不同 SSID/运营商）取轮次最多的一份。
     */
    private fun boardText(
        type: String,
        boardFmt: String,
        latencyFmt: String,
        unknownText: String
    ): String? {
        return try {
            val file = File(requireContext().filesDir, SCORES_FILE)
            if (!file.exists()) return null
            val networks = JSONObject(file.readText()).optJSONObject("networks")
                ?: return null
            var best: JSONObject? = null
            val keys = networks.keys()
            while (keys.hasNext()) {
                val net = networks.optJSONObject(keys.next()) ?: continue
                if (net.optString("type") != type) continue
                val entries = net.optJSONObject("entries") ?: continue
                val entryKeys = entries.keys()
                while (entryKeys.hasNext()) {
                    val entry = entries.optJSONObject(entryKeys.next()) ?: continue
                    if (entry.optLong("profileId") != profileId) continue
                    if (entry.optInt("probes") > (best?.optInt("probes") ?: -1)) {
                        best = entry
                    }
                }
            }
            val entry = best ?: return null
            val latency = entry.optJSONObject("last")
                ?.takeIf { it.has("latencyMs") && !it.isNull("latencyMs") }
                ?.optDouble("latencyMs")
            String.format(
                boardFmt,
                String.format("%.1f", entry.optDouble("score")),
                latency?.let { String.format(latencyFmt, it.toInt()) } ?: unknownText,
                entry.optInt("probes")
            )
        } catch (e: Exception) {
            Logs.w(e)
            null
        }
    }

    private fun connect() {
        val node = profile ?: return
        if (node.id == DataStore.selectedProxy) return
        runOnDefaultDispatcher {
            val result = NodeProbe.switchTo(node.id, startIfStopped = false)
            onMainDispatcher {
                if (result.optBoolean("ok")) {
                    toast(
                        getString(
                            R.string.clr_detail_selected,
                            runCatching { node.displayName() }.getOrDefault("")
                        )
                    )
                    reload()
                } else {
                    toast(
                        getString(
                            R.string.clr_detail_select_failed,
                            result.optString("reason")
                        )
                    )
                }
            }
        }
    }

    private fun test() {
        val node = profile ?: return
        if (testing) return
        testing = true
        val testBtn = view?.findViewById<TextView>(R.id.clr_detail_test)
        testBtn?.text = getString(R.string.clr_detail_testing)
        testBtn?.alpha = 0.55f
        runOnDefaultDispatcher {
            try {
                val out = NodeProbe.probeAll(
                    profileIds = listOf(node.id), report = false
                )
                val first = out.optJSONArray("results")?.optJSONObject(0)
                val summary = when {
                    first == null -> getString(R.string.clr_detail_status_untested)
                    first.optBoolean("success") -> getString(
                        R.string.clr_detail_latency_value,
                        first.optDouble("latencyMs").toInt()
                    )
                    else -> getString(R.string.clr_detail_status_timeout)
                }
                onMainDispatcher {
                    testing = false
                    toast(getString(R.string.clr_detail_test_done, summary))
                    reload()
                }
            } catch (e: Exception) {
                Logs.w(e)
                onMainDispatcher {
                    testing = false
                    toast(getString(R.string.clr_import_failed, e.readableMessage))
                    reload()
                }
            }
        }
    }

    private fun copyLink() {
        val node = profile ?: return
        try {
            val link = if (node.haveLink()) node.toStdLink() else ""
            if (link.isNotBlank()) {
                val ok = SagerNet.trySetPrimaryClip(link)
                toast(
                    getString(
                        if (ok) R.string.clr_detail_copy_done
                        else R.string.action_export_err
                    )
                )
            } else {
                // 无标准链接的协议：复制名称+地址并注明，不冒充链接
                val text = listOf(
                    runCatching { node.displayName() }.getOrDefault(""),
                    runCatching { node.displayAddress() }.getOrDefault(""),
                ).filter { it.isNotBlank() }.joinToString(" ")
                val ok = SagerNet.trySetPrimaryClip(text)
                toast(
                    getString(
                        if (ok) R.string.clr_detail_copy_fallback
                        else R.string.action_export_err
                    )
                )
            }
        } catch (e: Exception) {
            Logs.w(e)
            toast(e.readableMessage)
        }
    }

    private fun confirmDelete() {
        val node = profile ?: return
        val name = runCatching { node.displayName() }.getOrDefault("")
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.clr_detail_delete)
            .setMessage(getString(R.string.clr_detail_delete_confirm, name))
            .setPositiveButton(R.string.clr_detail_delete) { _, _ ->
                runOnDefaultDispatcher {
                    ProfileManager.deleteProfile(node.groupId, node.id)
                    onMainDispatcher {
                        toast(getString(R.string.clr_detail_deleted, name))
                        dismissAllowingStateLoss()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun toast(text: String) {
        val main = activity as? MainActivity
        if (main != null) main.snackbar(text).show()
        else context?.let { Toast.makeText(it, text, Toast.LENGTH_SHORT).show() }
    }

    companion object {
        private const val ARG_PROFILE_ID = "profile_id"

        /** NodeProbe 分榜文件名（assistant/NodeProbe.kt SCORES_FILE）。 */
        private const val SCORES_FILE = "assistant-scores.json"

        fun show(fm: FragmentManager, profileId: Long) {
            ChengliuNodeDetailSheet().apply {
                arguments = Bundle().apply { putLong(ARG_PROFILE_ID, profileId) }
            }.show(fm, "chengliu_node_detail")
        }
    }
}
