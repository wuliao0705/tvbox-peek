package io.nekohasekai.sagernet.ui

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.nekohasekai.sagernet.GroupType
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.assistant.AssistantStore
import io.nekohasekai.sagernet.assistant.NodeProbe
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.database.ProxyGroup
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.onMainDispatcher
import io.nekohasekai.sagernet.ktx.readableMessage
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import io.nekohasekai.sagernet.ktx.showAllowingStateLoss
import io.nekohasekai.sagernet.widget.QRCodeDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 澄流节点页（UI 改造 B 线）。视觉对齐 chengliu-preview.html #page-nodes。
 *
 * 真实数据口径（不造假）：
 * - 列表：[SagerDatabase.proxyDao.getAll] + [SagerDatabase.groupDao.allGroups]，
 *   按分组分段展示；来源标记靠 [AssistantStore.nodeProfileMap]（有映射=助手推送）。
 * - 选中：[NodeProbe.switchTo]（写 selectedProxy/selectedGroup，代理在跑则 reload，
 *   与 ConfigurationFragment.selectProfile 同口径）；不自动启动服务。
 * - 全部测速：[NodeProbe.probeAll]（report=false 不回传助手；回写 status/ping、
 *   更新当前网络榜；内含 autoRepair 自动切换既有行为）。
 * - 排名：NodeProbe 只公开「当前网络」榜单 [NodeProbe.ranking]（按 score 降序），
 *   没有按 WiFi/移动分别取榜的公开 API，故切换为「当前网络榜 / 按延迟排」，
 *   说明行标注当前网络类型（wifi/mobile/…）；当前网络无测量数据时如实标注并
 *   退回按上次延迟排，不编造跨网络排名。
 * - 长按/更多菜单：编辑（[ProxyEntity.settingIntent]）、复制分享链接
 *   （[ProxyEntity.toStdLink]）、分享二维码（[QRCodeDialog]）、删除
 *   （[ProfileManager.deleteProfile]，带确认开关 [DataStore.confirmProfileDelete]）。
 *   未接：拖拽排序、批量操作、订阅更新、通用链接/配置文件导出（仍在旧配置页）。
 */
class ChengliuNodesFragment : ToolbarFragment(R.layout.fragment_chengliu_nodes) {

    private enum class Filter { ALL, PUSH, MINE, GROUP }
    private enum class RankMode { CURRENT_NETWORK, LATENCY }

    private var filter = Filter.ALL
    private var filterGroupId = 0L
    private var rankMode = RankMode.CURRENT_NETWORK
    private var query = ""
    private var testingAll = false

    private var groups: List<ProxyGroup> = emptyList()
    private var profiles: List<ProxyEntity> = emptyList()
    private var pushIds: Set<Long> = emptySet()
    /** 当前网络榜 profileId -> 名次（0 起）；空=当前网络还没测过。 */
    private var rankOrder: Map<Long, Int> = emptyMap()
    private var networkType: String = "unknown"

    private lateinit var adapter: NodeAdapter

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        toolbar.navigationIcon?.setTint(
            ContextCompat.getColor(requireContext(), R.color.cl_text)
        )
        adapter = NodeAdapter()
        view.findViewById<RecyclerView>(R.id.clh_node_list).apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = this@ChengliuNodesFragment.adapter
        }
        view.findViewById<EditText>(R.id.clh_search).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString()?.trim().orEmpty()
                render()
            }
        })
        view.findViewById<View>(R.id.clh_test_all).setOnClickListener { testAll() }
        view.findViewById<View>(R.id.clh_rank_current).setOnClickListener {
            rankMode = RankMode.CURRENT_NETWORK
            render()
        }
        view.findViewById<View>(R.id.clh_rank_latency).setOnClickListener {
            rankMode = RankMode.LATENCY
            render()
        }
        reload()
    }

    override fun onResume() {
        super.onResume()
        if (::adapter.isInitialized) reload()
    }

    private fun reload() {
        lifecycleScope.launch {
            val data = withContext(Dispatchers.IO) {
                val ranking = NodeProbe.ranking()
                val order = HashMap<Long, Int>()
                for (i in 0 until ranking.length()) {
                    val pid = ranking.optJSONObject(i)?.optLong("profileId") ?: 0L
                    if (pid > 0) order[pid] = i
                }
                Loaded(
                    groups = SagerDatabase.groupDao.allGroups(),
                    profiles = SagerDatabase.proxyDao.getAll(),
                    pushIds = AssistantStore.nodeProfileMap().values.toSet(),
                    rankOrder = order,
                    networkType = NodeProbe.networkFingerprint().type,
                )
            }
            groups = data.groups
            profiles = data.profiles
            pushIds = data.pushIds
            rankOrder = data.rankOrder
            networkType = data.networkType
            render()
        }
    }

    private data class Loaded(
        val groups: List<ProxyGroup>,
        val profiles: List<ProxyEntity>,
        val pushIds: Set<Long>,
        val rankOrder: Map<Long, Int>,
        val networkType: String,
    )

    private fun filtered(): List<ProxyEntity> {
        var list = profiles
        list = when (filter) {
            Filter.ALL -> list
            Filter.PUSH -> list.filter { it.id in pushIds }
            Filter.MINE -> list.filter { it.id !in pushIds }
            Filter.GROUP -> list.filter { it.groupId == filterGroupId }
        }
        if (query.isNotBlank()) {
            val q = query.lowercase()
            list = list.filter { p ->
                val name = runCatching { p.displayName() }.getOrDefault("")
                val address = runCatching { p.displayAddress() }.getOrDefault("")
                name.lowercase().contains(q) ||
                    p.displayType().lowercase().contains(q) ||
                    address.lowercase().contains(q) ||
                    ChengliuHomeFragment.countryCode(name).lowercase() == q
            }
        }
        return list
    }

    private fun sorted(list: List<ProxyEntity>): List<ProxyEntity> {
        val byLatency = compareBy<ProxyEntity> { if (it.status == 1) it.ping else Int.MAX_VALUE }
            .thenBy { it.userOrder }
        return when (rankMode) {
            RankMode.LATENCY -> list.sortedWith(byLatency)
            RankMode.CURRENT_NETWORK ->
                if (rankOrder.isEmpty()) list.sortedWith(byLatency)
                else list.sortedWith(
                    compareBy<ProxyEntity> { rankOrder[it.id] ?: Int.MAX_VALUE }
                        .then(byLatency)
                )
        }
    }

    private fun render() {
        val root = view ?: return
        renderChips(root)
        renderRankBar(root)
        val list = sorted(filtered())
        val rows = ArrayList<Row>()
        if (filter == Filter.GROUP || groups.size <= 1) {
            list.forEach { rows.add(Row.Node(it)) }
        } else {
            // 多分组时按组分段（组内保持当前排名顺序），无组节点归到其组名下
            val byGroup = list.groupBy { it.groupId }
            for (group in groups) {
                val members = byGroup[group.id].orEmpty()
                if (members.isEmpty()) continue
                rows.add(Row.Header(group.displayName(), members.size))
                members.forEach { rows.add(Row.Node(it)) }
            }
            val orphan = list.filter { p -> groups.none { it.id == p.groupId } }
            orphan.forEach { rows.add(Row.Node(it)) }
        }
        adapter.submit(rows)
        root.findViewById<TextView>(R.id.clh_empty).visibility =
            if (rows.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun renderChips(root: View) {
        val container = root.findViewById<LinearLayout>(R.id.clh_chips)
        container.removeAllViews()
        fun chip(label: String, selected: Boolean, onClick: () -> Unit) {
            val tv = TextView(requireContext()).apply {
                text = label
                textSize = 13f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding(dp(14), dp(7), dp(14), dp(7))
                minHeight = dp(34)
                gravity = android.view.Gravity.CENTER
                setBackgroundResource(
                    if (selected) R.drawable.ic_clh_chip_on_bg else R.drawable.ic_clh_chip_bg
                )
                setTextColor(
                    ContextCompat.getColor(
                        requireContext(),
                        if (selected) R.color.cl_accent_bright else R.color.cl_muted
                    )
                )
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(8) }
                setOnClickListener { onClick() }
            }
            container.addView(tv)
        }
        chip(getString(R.string.clh_filter_all), filter == Filter.ALL) {
            filter = Filter.ALL; render()
        }
        chip(getString(R.string.clh_filter_push), filter == Filter.PUSH) {
            filter = Filter.PUSH; render()
        }
        chip(getString(R.string.clh_filter_mine), filter == Filter.MINE) {
            filter = Filter.MINE; render()
        }
        for (group in groups) {
            chip(
                group.displayName(),
                filter == Filter.GROUP && filterGroupId == group.id
            ) {
                filter = Filter.GROUP
                filterGroupId = group.id
                render()
            }
        }
    }

    private fun renderRankBar(root: View) {
        val note = root.findViewById<TextView>(R.id.clh_rank_note)
        note.text = when (rankMode) {
            RankMode.LATENCY -> getString(R.string.clh_rank_latency_note)
            RankMode.CURRENT_NETWORK -> when {
                rankOrder.isEmpty() -> getString(R.string.clh_rank_no_data)
                networkType == "wifi" -> getString(R.string.clh_rank_net_wifi)
                networkType == "mobile" -> getString(R.string.clh_rank_net_mobile)
                else -> getString(R.string.clh_rank_net_other, networkType)
            }
        }
        bindSeg(
            root.findViewById(R.id.clh_rank_current),
            rankMode == RankMode.CURRENT_NETWORK
        )
        bindSeg(root.findViewById(R.id.clh_rank_latency), rankMode == RankMode.LATENCY)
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

    private fun testAll() {
        if (testingAll) return
        if (profiles.isEmpty()) {
            toast(getString(R.string.clh_no_nodes_to_test))
            return
        }
        testingAll = true
        val button = view?.findViewById<TextView>(R.id.clh_test_all)
        button?.isEnabled = false
        button?.alpha = 0.55f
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
                    button?.isEnabled = true
                    button?.alpha = 1f
                    toast(getString(R.string.clh_test_done, total, ok))
                    reload()
                }
            } catch (e: Exception) {
                Logs.w(e)
                onMainDispatcher {
                    testingAll = false
                    button?.isEnabled = true
                    button?.alpha = 1f
                    toast(getString(R.string.clh_test_failed, e.readableMessage))
                }
            }
        }
    }

    private fun selectNode(profile: ProxyEntity) {
        runOnDefaultDispatcher {
            val result = NodeProbe.switchTo(profile.id, startIfStopped = false)
            onMainDispatcher {
                if (result.optBoolean("ok")) {
                    toast(
                        getString(
                            R.string.clh_selected_node,
                            runCatching { profile.displayName() }.getOrDefault("")
                        )
                    )
                } else {
                    toast(getString(R.string.clh_test_failed, result.optString("reason")))
                }
                reload()
            }
        }
    }

    private fun showNodeMenu(anchor: View, profile: ProxyEntity) {
        val popup = PopupMenu(requireContext(), anchor)
        popup.menu.add(0, MENU_EDIT, 0, R.string.clh_menu_edit)
        if (profile.type != ProxyEntity.TYPE_CHAIN) {
            popup.menu.add(0, MENU_SHARE_LINK, 1, R.string.clh_menu_share_link)
            popup.menu.add(0, MENU_SHARE_QR, 2, R.string.clh_menu_share_qr)
        }
        popup.menu.add(0, MENU_DELETE, 3, R.string.clh_menu_delete)
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_EDIT -> editNode(profile)
                MENU_SHARE_LINK -> shareLink(profile)
                MENU_SHARE_QR -> shareQr(profile)
                MENU_DELETE -> confirmDelete(profile)
                else -> return@setOnMenuItemClickListener false
            }
            true
        }
        popup.show()
    }

    private fun editNode(profile: ProxyEntity) {
        try {
            val isSubscription = groups.firstOrNull { it.id == profile.groupId }
                ?.type == GroupType.SUBSCRIPTION
            startActivity(profile.settingIntent(requireContext(), isSubscription))
        } catch (e: Exception) {
            Logs.w(e)
            toast(e.readableMessage)
        }
    }

    private fun shareLink(profile: ProxyEntity) {
        try {
            val ok = SagerNet.trySetPrimaryClip(profile.toStdLink())
            toast(getString(if (ok) R.string.action_export_msg else R.string.action_export_err))
        } catch (e: Exception) {
            Logs.w(e)
            toast(e.readableMessage)
        }
    }

    private fun shareQr(profile: ProxyEntity) {
        try {
            QRCodeDialog(
                profile.toStdLink(),
                runCatching { profile.displayName() }.getOrDefault("")
            ).showAllowingStateLoss(parentFragmentManager)
        } catch (e: Exception) {
            Logs.w(e)
            toast(e.readableMessage)
        }
    }

    private fun confirmDelete(profile: ProxyEntity) {
        val delete = {
            runOnDefaultDispatcher {
                ProfileManager.deleteProfile(profile.groupId, profile.id)
                onMainDispatcher { reload() }
            }
        }
        if (DataStore.confirmProfileDelete) {
            AlertDialog.Builder(requireContext())
                .setTitle(R.string.delete_confirm_prompt)
                .setPositiveButton(R.string.yes) { _, _ -> delete() }
                .setNegativeButton(R.string.no, null)
                .show()
        } else {
            delete()
        }
    }

    private fun toast(text: String) {
        val main = activity as? MainActivity
        if (main != null) main.snackbar(text).show()
        else Toast.makeText(requireContext(), text, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private sealed class Row {
        data class Header(val title: String, val count: Int) : Row()
        data class Node(val profile: ProxyEntity) : Row()
    }

    private inner class NodeAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var rows: List<Row> = emptyList()

        fun submit(newRows: List<Row>) {
            rows = newRows
            notifyDataSetChanged()
        }

        override fun getItemViewType(position: Int): Int =
            if (rows[position] is Row.Header) TYPE_HEADER else TYPE_NODE

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            return if (viewType == TYPE_HEADER) {
                val tv = TextView(parent.context).apply {
                    textSize = 14.5f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(context, R.color.cl_text))
                    setPadding(dp(2), dp(16), dp(2), dp(2))
                    layoutParams = RecyclerView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                }
                object : RecyclerView.ViewHolder(tv) {}
            } else {
                val view = LayoutInflater.from(parent.context)
                    .inflate(R.layout.item_chengliu_node, parent, false)
                NodeHolder(view)
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val row = rows[position]) {
                is Row.Header -> (holder.itemView as TextView).text =
                    "${row.title}  ${getString(R.string.clh_group_count, row.count)}"
                is Row.Node -> (holder as NodeHolder).bind(row.profile)
            }
        }

        override fun getItemCount(): Int = rows.size
    }

    private inner class NodeHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val root: View = view.findViewById(R.id.clh_node_root)
        private val cc: TextView = view.findViewById(R.id.clh_node_cc)
        private val name: TextView = view.findViewById(R.id.clh_node_name)
        private val src: TextView = view.findViewById(R.id.clh_node_src)
        private val sub: TextView = view.findViewById(R.id.clh_node_sub)
        private val lat: TextView = view.findViewById(R.id.clh_node_lat)
        private val latSub: TextView = view.findViewById(R.id.clh_node_lat_sub)
        private val check: FrameLayout = view.findViewById(R.id.clh_node_check)
        private val checkIcon: ImageView = view.findViewById(R.id.clh_node_check_icon)
        private val more: ImageButton = view.findViewById(R.id.clh_node_more)

        fun bind(profile: ProxyEntity) {
            val displayName = runCatching { profile.displayName() }.getOrDefault("")
            val isPush = profile.id in pushIds
            val selected = profile.id == DataStore.selectedProxy
            cc.text = ChengliuHomeFragment.countryCode(displayName)
            name.text = displayName
            src.text = getString(if (isPush) R.string.clh_src_push else R.string.clh_src_mine)
            src.setBackgroundResource(
                if (isPush) R.drawable.ic_clh_src_push_bg else R.drawable.ic_clh_src_mine_bg
            )
            src.setTextColor(
                ContextCompat.getColor(
                    requireContext(),
                    if (isPush) R.color.cl_accent_bright else R.color.cl_muted
                )
            )
            val address = runCatching { profile.displayAddress() }.getOrDefault("")
            val groupName = groups.firstOrNull { it.id == profile.groupId }
                ?.displayName().orEmpty()
            sub.text = listOf(profile.displayType(), groupName, address)
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(" · ")
            when {
                profile.status == 1 -> {
                    lat.text = profile.ping.toString()
                    latSub.text = getString(R.string.clh_latency_label)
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
                    root.alpha = 1f
                }
                profile.status == 2 || profile.status == 3 -> {
                    lat.text = getString(R.string.clh_unknown)
                    latSub.text = getString(R.string.clh_node_dead)
                    lat.setTextColor(ContextCompat.getColor(requireContext(), R.color.cl_bad))
                    root.alpha = 0.55f
                }
                else -> {
                    lat.text = getString(R.string.clh_unknown)
                    latSub.text = getString(R.string.clh_node_untested)
                    lat.setTextColor(ContextCompat.getColor(requireContext(), R.color.cl_muted))
                    root.alpha = 1f
                }
            }
            root.setBackgroundResource(
                if (selected) R.drawable.ic_clh_node_sel_bg else R.drawable.ic_clh_node_bg
            )
            check.setBackgroundResource(
                if (selected) R.drawable.ic_clh_check_on_bg else R.drawable.ic_clh_check_off_bg
            )
            checkIcon.visibility = if (selected) View.VISIBLE else View.INVISIBLE
            root.setOnClickListener { selectNode(profile) }
            root.setOnLongClickListener {
                showNodeMenu(root, profile)
                true
            }
            more.setOnClickListener { showNodeMenu(it, profile) }
        }
    }

    private companion object {
        const val TYPE_HEADER = 0
        const val TYPE_NODE = 1
        const val MENU_EDIT = 1
        const val MENU_SHARE_LINK = 2
        const val MENU_SHARE_QR = 3
        const val MENU_DELETE = 4
    }
}
