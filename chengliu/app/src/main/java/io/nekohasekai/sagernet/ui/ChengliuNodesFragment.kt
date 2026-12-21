package io.nekohasekai.sagernet.ui

import android.content.res.ColorStateList
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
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
 * 澄流节点列表 P1（规格 §4.1 下半部 + §10.1 节点布局三档）。
 *
 * - 首页下半部以 child fragment 嵌入（arguments embedded=true）：隐藏标题/排名行，
 *   搜索行默认隐藏、由首页顶栏搜索钮 [toggleSearch] 唤出；独立打开时全显示。
 * - 布局三档真变：[ChengliuAppearance.nodeLayout] grid2=双列卡 / single=单列卡
 *   （多显地址行）/ compact=紧凑列表行（item_chengliu_node_compact）。
 * - 分组横滑 chips：全部/助手推送/我导入的/各分组；无收藏数据，不做假收藏。
 *   右侧闪电钮测当前筛选组（[NodeProbe.probeAll] 指定 profileIds）。
 * - 点卡切换（已连接热切换 toast；失效卡先确认）；点延迟只测该节点
 *   （probeAll 单 id）；长按菜单：详情（ChengliuNodeDetailSheet，B 线 API）/
 *   测速/复制链接/编辑/二维码/删除（确认 + snackbar 撤销；App 内暂无回收站，
 *   撤销靠原 bean 重建，见报告降级说明）。
 * - 列表底部测速榜入口卡（nav_speed_rank），底部 96dp 安全距防悬浮底栏遮挡。
 */
class ChengliuNodesFragment : ToolbarFragment(R.layout.fragment_chengliu_nodes) {

    private enum class Filter { ALL, PUSH, MINE, GROUP }
    private enum class RankMode { CURRENT_NETWORK, LATENCY }

    private val embedded: Boolean
        get() = arguments?.getBoolean(ARG_EMBEDDED, false) == true

    private var filter = Filter.ALL
    private var filterGroupId = 0L
    private var rankMode = RankMode.CURRENT_NETWORK
    private var query = ""
    private var testingGroup = false
    private val testingIds = mutableSetOf<Long>()
    private var layoutMode = ChengliuAppearance.NODE_GRID2

    private var groups: List<ProxyGroup> = emptyList()
    private var profiles: List<ProxyEntity> = emptyList()
    private var pushIds: Set<Long> = emptySet()
    private var rankOrder: Map<Long, Int> = emptyMap()
    private var networkType: String = "unknown"

    private lateinit var adapter: NodeAdapter

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (embedded) {
            view.findViewById<View>(R.id.clh_title_row).visibility = View.GONE
            view.findViewById<View>(R.id.clh_search_row).visibility = View.GONE
            view.findViewById<View>(R.id.clh_rank_row).visibility = View.GONE
        }
        adapter = NodeAdapter()
        view.findViewById<RecyclerView>(R.id.clh_node_list).adapter = adapter
        applyLayoutManager(view)
        view.findViewById<EditText>(R.id.clh_search).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString()?.trim().orEmpty()
                render()
            }
        })
        view.findViewById<View>(R.id.clh_test_all).setOnClickListener { testGroup() }
        view.findViewById<View>(R.id.clh_rank_current).setOnClickListener {
            rankMode = RankMode.CURRENT_NETWORK
            render()
        }
        view.findViewById<View>(R.id.clh_rank_latency).setOnClickListener {
            rankMode = RankMode.LATENCY
            render()
        }
        view.findViewById<View>(R.id.clh_empty_import).setOnClickListener {
            (activity as? MainActivity)?.displayFragmentWithId(R.id.nav_import_sheet)
        }
        view.findViewById<View>(R.id.clh_empty_ask).setOnClickListener {
            (activity as? MainActivity)?.displayFragmentWithId(R.id.nav_assistant)
        }
        ChengliuAppearance.paint(view)
        view.setBackgroundColor(ChengliuAppearance.palette(requireContext()).bg) // 0.3.1 节点区底色跟随主题
        reload()
    }

    override fun onResume() {
        super.onResume()
        val root = view ?: return
        // 外观中心改了节点布局后回到本页也要真变（Activity recreate 之外兜底）
        if (ChengliuAppearance.nodeLayout(requireContext()) != layoutMode) {
            applyLayoutManager(root)
            adapter.notifyDataSetChanged()
        }
        if (::adapter.isInitialized) reload()
    }

    /** 首页顶栏搜索钮：唤出/收起搜索行。 */
    fun toggleSearch() {
        val root = view ?: return
        val row = root.findViewById<View>(R.id.clh_search_row)
        if (row.visibility == View.VISIBLE) {
            row.visibility = View.GONE
            root.findViewById<EditText>(R.id.clh_search).setText("")
        } else {
            row.visibility = View.VISIBLE
            root.findViewById<EditText>(R.id.clh_search).requestFocus()
        }
    }

    /** 首页推送提醒卡「查看」：切到助手推送筛选。 */
    fun showPushFilter() {
        filter = Filter.PUSH
        render()
    }

    /** 外部（首页换最快/测速后）要求刷新列表。 */
    fun refreshNodes() {
        if (view != null && ::adapter.isInitialized) reload()
    }

    private fun applyLayoutManager(root: View) {
        layoutMode = ChengliuAppearance.nodeLayout(requireContext())
        val list = root.findViewById<RecyclerView>(R.id.clh_node_list)
        list.layoutManager = if (layoutMode == ChengliuAppearance.NODE_GRID2) {
            GridLayoutManager(requireContext(), 2).apply {
                spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                    override fun getSpanSize(position: Int): Int =
                        if (adapter.isFullSpan(position)) 2 else 1
                }
            }
        } else {
            LinearLayoutManager(requireContext())
        }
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
            if (view == null) return@launch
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
        if (!embedded) renderRankBar(root)
        val list = sorted(filtered())
        val rows = ArrayList<Row>()
        if (!embedded && filter != Filter.GROUP && groups.size > 1) {
            val byGroup = list.groupBy { it.groupId }
            for (group in groups) {
                val members = byGroup[group.id].orEmpty()
                if (members.isEmpty()) continue
                rows.add(Row.Header(group.displayName(), members.size))
                members.forEach { rows.add(Row.Node(it)) }
            }
            list.filter { p -> groups.none { it.id == p.groupId } }
                .forEach { rows.add(Row.Node(it)) }
        } else {
            list.forEach { rows.add(Row.Node(it)) }
        }
        if (list.isNotEmpty()) rows.add(Row.SpeedRank)
        adapter.submit(rows)
        root.findViewById<View>(R.id.clh_empty).visibility =
            if (profiles.isEmpty()) View.VISIBLE else View.GONE
        root.findViewById<View>(R.id.clh_empty_filter).visibility =
            if (profiles.isNotEmpty() && list.isEmpty()) View.VISIBLE else View.GONE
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
                gravity = Gravity.CENTER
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
            chip(group.displayName(), filter == Filter.GROUP && filterGroupId == group.id) {
                filter = Filter.GROUP
                filterGroupId = group.id
                render()
            }
        }
        ChengliuAppearance.paint(container)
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
        bindSeg(root.findViewById(R.id.clh_rank_current), rankMode == RankMode.CURRENT_NETWORK)
        bindSeg(root.findViewById(R.id.clh_rank_latency), rankMode == RankMode.LATENCY)
    }

    private fun bindSeg(text: TextView, selected: Boolean) {
        text.setBackgroundResource(if (selected) R.drawable.ic_clh_seg_on_bg else 0)
        val p = ChengliuAppearance.palette(requireContext())
        text.setTextColor(if (selected) p.accentBright else p.muted)
    }

    /** 闪电钮：测当前筛选组（全部/推送/我的/某分组，含搜索过滤后的集合）。 */
    private fun testGroup() {
        if (testingGroup) return
        val ids = filtered().map { it.id }
        if (ids.isEmpty()) {
            toast(getString(R.string.clh_no_nodes_to_test))
            return
        }
        testingGroup = true
        val button = view?.findViewById<View>(R.id.clh_test_all)
        button?.isEnabled = false
        button?.alpha = 0.55f
        toast(getString(R.string.clh_testing_all))
        val appCtx = requireContext().applicationContext
        runOnDefaultDispatcher {
            try {
                val out = NodeProbe.probeAll(profileIds = ids, report = false)
                val results = out.optJSONArray("results")
                val total = results?.length() ?: 0
                var ok = 0
                if (results != null) {
                    for (i in 0 until results.length()) {
                        if (results.optJSONObject(i)?.optBoolean("success") == true) ok++
                    }
                }
                onMainDispatcher {
                    testingGroup = false
                    button?.isEnabled = true
                    button?.alpha = 1f
                    toast(appCtx.getString(R.string.clh_test_done, total, ok))
                    if (!isAdded) return@onMainDispatcher
                    reload()
                }
            } catch (e: Exception) {
                Logs.w(e)
                onMainDispatcher {
                    testingGroup = false
                    button?.isEnabled = true
                    button?.alpha = 1f
                    toast(appCtx.getString(R.string.clh_test_failed, e.readableMessage ?: ""))
                }
            }
        }
    }

    /** 点延迟：只测该节点（probeAll 单 id，不干扰当前连接）。 */
    private fun testOne(profile: ProxyEntity) {
        if (profile.id in testingIds) return
        testingIds.add(profile.id)
        adapter.notifyDataSetChanged()
        toast(
            getString(
                R.string.clh2_testing_one,
                runCatching { profile.displayName() }.getOrDefault("")
            )
        )
        runOnDefaultDispatcher {
            try {
                NodeProbe.probeAll(profileIds = listOf(profile.id), report = false)
                onMainDispatcher {
                    testingIds.remove(profile.id)
                    reload()
                }
            } catch (e: Exception) {
                Logs.w(e)
                onMainDispatcher {
                    testingIds.remove(profile.id)
                    toast(requireContext().applicationContext.getString(R.string.clh_test_failed, e.readableMessage ?: ""))
                    adapter.notifyDataSetChanged()
                }
            }
        }
    }

    private fun selectNode(profile: ProxyEntity) {
        val dead = profile.status == 2 || profile.status == 3
        if (dead && profile.id != DataStore.selectedProxy) {
            AlertDialog.Builder(requireContext())
                .setTitle(R.string.clh2_dead_confirm_title)
                .setMessage(
                    getString(
                        R.string.clh2_dead_confirm_msg,
                        runCatching { profile.displayName() }.getOrDefault("")
                    )
                )
                .setPositiveButton(R.string.yes) { _, _ -> doSelect(profile) }
                .setNegativeButton(R.string.no, null)
                .show()
            return
        }
        doSelect(profile)
    }

    private fun doSelect(profile: ProxyEntity) {
        val wasConnected = DataStore.serviceState.canStop
        runOnDefaultDispatcher {
            val result = NodeProbe.switchTo(profile.id, startIfStopped = false)
            onMainDispatcher {
                val name = runCatching { profile.displayName() }.getOrDefault("")
                if (result.optBoolean("ok")) {
                    toast(
                        getString(
                            if (wasConnected) R.string.clh2_hot_switched
                            else R.string.clh_selected_node,
                            name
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
        popup.menu.add(0, MENU_DETAIL, 0, R.string.clh2_menu_detail)
        popup.menu.add(0, MENU_TEST, 1, R.string.clh2_menu_test)
        if (profile.type != ProxyEntity.TYPE_CHAIN) {
            popup.menu.add(0, MENU_SHARE_LINK, 2, R.string.clh_menu_share_link)
            popup.menu.add(0, MENU_SHARE_QR, 3, R.string.clh_menu_share_qr)
        }
        popup.menu.add(0, MENU_EDIT, 4, R.string.clh_menu_edit)
        popup.menu.add(0, MENU_DELETE, 5, R.string.clh_menu_delete)
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                // B 线 API：节点详情 sheet
                MENU_DETAIL -> ChengliuNodeDetailSheet.show(parentFragmentManager, profile.id)
                MENU_TEST -> testOne(profile)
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
                onMainDispatcher {
                    reload()
                    val name = runCatching { profile.displayName() }.getOrDefault("")
                    val main = activity as? MainActivity
                    if (main != null) {
                        main.snackbar(getString(R.string.clh2_deleted, name))
                            .setAction(R.string.clh2_undo) { restoreNode(profile, name) }
                            .show()
                    } else {
                        toast(getString(R.string.clh2_deleted, name))
                    }
                }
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

    /** 删除撤销：用原 bean 重建（新 id；助手映射不恢复，如实降级）。 */
    private fun restoreNode(profile: ProxyEntity, name: String) {
        runOnDefaultDispatcher {
            try {
                ProfileManager.createProfile(profile.groupId, profile.requireBean())
                onMainDispatcher {
                    toast(getString(R.string.clh2_restored, name))
                    reload()
                }
            } catch (e: Exception) {
                Logs.w(e)
                onMainDispatcher { toast(e.readableMessage) }
            }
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
        object SpeedRank : Row()
    }

    private inner class NodeAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var rows: List<Row> = emptyList()

        fun submit(newRows: List<Row>) {
            rows = newRows
            notifyDataSetChanged()
        }

        fun isFullSpan(position: Int): Boolean =
            rows.getOrNull(position)?.let { it !is Row.Node } == true

        override fun getItemViewType(position: Int): Int = when (rows[position]) {
            is Row.Header -> TYPE_HEADER
            is Row.SpeedRank -> TYPE_SPEED_RANK
            is Row.Node ->
                if (layoutMode == ChengliuAppearance.NODE_COMPACT) TYPE_NODE_COMPACT
                else TYPE_NODE
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return when (viewType) {
                TYPE_HEADER -> {
                    val tv = TextView(parent.context).apply {
                        textSize = 14.5f
                        setTypeface(typeface, android.graphics.Typeface.BOLD)
                        setTextColor(ContextCompat.getColor(context, R.color.cl_text))
                        setPadding(dp(5), dp(16), dp(5), dp(2))
                        layoutParams = RecyclerView.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    }
                    object : RecyclerView.ViewHolder(tv) {}
                }
                TYPE_SPEED_RANK -> {
                    val card = LinearLayout(parent.context).apply {
                        orientation = LinearLayout.VERTICAL
                        setBackgroundResource(R.drawable.ic_clh_card_bg)
                        setPadding(dp(16), dp(14), dp(16), dp(14))
                        isClickable = true
                        isFocusable = true
                        layoutParams = RecyclerView.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply {
                            setMargins(dp(5), dp(10), dp(5), dp(5))
                        }
                        setOnClickListener {
                            (activity as? MainActivity)
                                ?.displayFragmentWithId(R.id.nav_speed_rank)
                        }
                    }
                    val title = TextView(parent.context).apply {
                        text = getString(R.string.clh2_speed_rank)
                        textSize = 15f
                        setTypeface(typeface, android.graphics.Typeface.BOLD)
                        setTextColor(ContextCompat.getColor(context, R.color.cl_text))
                    }
                    val sub = TextView(parent.context).apply {
                        text = getString(R.string.clh2_speed_rank_sub)
                        textSize = 12f
                        setTextColor(ContextCompat.getColor(context, R.color.cl_muted))
                        setPadding(0, dp(3), 0, 0)
                    }
                    card.addView(title)
                    card.addView(sub)
                    object : RecyclerView.ViewHolder(card) {}
                }
                TYPE_NODE_COMPACT -> NodeHolder(
                    inflater.inflate(R.layout.item_chengliu_node_compact, parent, false)
                )
                else -> NodeHolder(
                    inflater.inflate(R.layout.item_chengliu_node, parent, false)
                )
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val row = rows[position]) {
                is Row.Header -> {
                    (holder.itemView as TextView).text =
                        "${row.title}  ${getString(R.string.clh_group_count, row.count)}"
                    ChengliuAppearance.paint(holder.itemView)
                }
                is Row.SpeedRank -> ChengliuAppearance.paint(holder.itemView)
                is Row.Node -> (holder as NodeHolder).bind(row.profile)
            }
        }

        override fun getItemCount(): Int = rows.size
    }

    private inner class NodeHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val root: View = view.findViewById(R.id.clh_node_root)
        private val cc: TextView = view.findViewById(R.id.clh_node_cc)
        private val pushDot: View = view.findViewById(R.id.clh_node_push_dot)
        private val name: TextView = view.findViewById(R.id.clh_node_name)
        private val protocol: TextView = view.findViewById(R.id.clh_node_protocol)
        private val src: TextView = view.findViewById(R.id.clh_node_src)
        private val sub: TextView? = view.findViewById(R.id.clh_node_sub)
        private val latRow: View = view.findViewById(R.id.clh_node_lat_row)
        private val bolt: ImageView = view.findViewById(R.id.clh_node_bolt)
        private val lat: TextView = view.findViewById(R.id.clh_node_lat)
        private val latSub: TextView = view.findViewById(R.id.clh_node_lat_sub)
        private val check: FrameLayout = view.findViewById(R.id.clh_node_check)

        fun bind(profile: ProxyEntity) {
            val ctx = requireContext()
            val displayName = runCatching { profile.displayName() }.getOrDefault("")
            val isPush = profile.id in pushIds
            val selected = profile.id == DataStore.selectedProxy
            val dead = profile.status == 2 || profile.status == 3

            // 三档间距真变：双列 10dp 卡间距 / 单列 / 紧凑更密
            (root.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
                when (layoutMode) {
                    ChengliuAppearance.NODE_GRID2 -> lp.setMargins(dp(5), dp(5), dp(5), dp(5))
                    ChengliuAppearance.NODE_COMPACT -> lp.setMargins(dp(5), dp(3), dp(5), dp(3))
                    else -> lp.setMargins(dp(5), dp(5), dp(5), dp(5))
                }
                root.layoutParams = lp
            }

            cc.text = ChengliuHomeFragment.countryCode(displayName)
            pushDot.visibility = if (isPush) View.VISIBLE else View.GONE
            name.text = displayName
            name.maxLines = if (layoutMode == ChengliuAppearance.NODE_COMPACT) 1 else 2
            protocol.text = profile.displayType()
            val group = groups.firstOrNull { it.id == profile.groupId }
            src.text = when {
                isPush -> getString(R.string.clh_src_push)
                group?.type == GroupType.SUBSCRIPTION -> group.displayName()
                else -> getString(R.string.clh_src_mine)
            }
            // 单列卡多显地址行，双列/紧凑隐藏（紧凑布局无此 view）
            sub?.let {
                val address = runCatching { profile.displayAddress() }.getOrDefault("")
                it.text = address
                it.visibility =
                    if (layoutMode == ChengliuAppearance.NODE_SINGLE && address.isNotBlank()) {
                        View.VISIBLE
                    } else {
                        View.GONE
                    }
            }

            val latColor = ChengliuAppearance.latencyColor(ctx, profile.ping, profile.status)
            if (profile.id in testingIds) {
                lat.text = "…"
                latSub.text = getString(R.string.clh_latency_testing)
            } else {
                lat.text = ChengliuAppearance.latencyText(ctx, profile.ping, profile.status)
                latSub.text = when {
                    dead -> ""
                    profile.status == 1 ->
                        if (ChengliuAppearance.latencyStyle(ctx) ==
                            ChengliuAppearance.LATENCY_SIGNAL
                        ) "" else getString(R.string.clh2_ms)
                    else -> getString(R.string.clh_node_untested)
                }
            }
            lat.setTextColor(latColor)
            bolt.imageTintList = ColorStateList.valueOf(latColor)

            root.setBackgroundResource(
                if (selected) R.drawable.ic_clh_node_sel_bg else R.drawable.ic_clh_node_bg
            )
            check.visibility = if (selected) View.VISIBLE else View.INVISIBLE
            root.alpha = if (dead) 0.55f else 1f
            root.setOnClickListener { selectNode(profile) }
            root.setOnLongClickListener {
                showNodeMenu(root, profile)
                true
            }
            latRow.setOnClickListener { testOne(profile) }
            ChengliuAppearance.paint(root)
            // paint 后恢复延迟色阶（token 色不在旧色板映射表内，本不会被改，双保险）
            lat.setTextColor(latColor)
            bolt.imageTintList = ColorStateList.valueOf(latColor)
        }
    }

    companion object {
        private const val ARG_EMBEDDED = "embedded"
        private const val TYPE_HEADER = 0
        private const val TYPE_NODE = 1
        private const val TYPE_NODE_COMPACT = 2
        private const val TYPE_SPEED_RANK = 3
        private const val MENU_DETAIL = 1
        private const val MENU_TEST = 2
        private const val MENU_SHARE_LINK = 3
        private const val MENU_SHARE_QR = 4
        private const val MENU_EDIT = 5
        private const val MENU_DELETE = 6

        /** 首页下半部嵌入实例。 */
        fun embeddedInstance(): ChengliuNodesFragment = ChengliuNodesFragment().apply {
            arguments = Bundle().apply { putBoolean(ARG_EMBEDDED, true) }
        }
    }
}
