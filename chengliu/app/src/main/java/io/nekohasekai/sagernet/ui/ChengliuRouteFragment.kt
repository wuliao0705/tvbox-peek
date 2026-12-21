package io.nekohasekai.sagernet.ui

import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import io.nekohasekai.sagernet.GroupType
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.ProxyGroup
import io.nekohasekai.sagernet.database.SagerDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 澄流分流页（P2，设计规格 §4.2）。
 *
 * 真实数据口径（不造假）：
 * - 出站模式：现有只有 [DataStore.globalMode] 布尔（规则/全局），无直连开关
 *   （DataStore.bypass 是按应用代理的绕过模式，不是直连出站），故「直连」
 *   点击如实 toast「直连档待核心支持」并保持原选中态，不写假状态。
 * - 策略组：[SagerDatabase.groupDao] 全部分组 + 组内节点数/最快延迟
 *   （status==1 的 ping 最小值）；当前选中节点落在哪个组就标哪个组。
 *   点组跳分组页（nav_group）。组类型只有手动/订阅两种真类型，不编
 *   「自动选优/故障转移」徽标。
 * - 规则管理跳旧 RouteFragment（nav_route），右值=已启用规则数；
 *   按应用代理开 [AppManagerActivity]，右值=[DataStore.proxyApps]/
 *   [DataStore.bypass] 真状态；DNS 右值=[DataStore.remoteDns] 的 host，
 *   点击跳设置页（nav_settings）；局域网共享是真开关
 *   [DataStore.allowAccess]（ConfigBuilder 据此绑 0.0.0.0/127.0.0.1），
 *   改后与设置页同路提示重载。
 */
class ChengliuRouteFragment : ToolbarFragment(R.layout.fragment_chengliu_route) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        toolbar.navigationIcon?.setTint(
            ContextCompat.getColor(requireContext(), R.color.cl_text)
        )
        view.findViewById<View>(R.id.clr_mode_rule).setOnClickListener { setMode(global = false) }
        view.findViewById<View>(R.id.clr_mode_global).setOnClickListener { setMode(global = true) }
        view.findViewById<View>(R.id.clr_mode_direct).setOnClickListener {
            // 无直连核心开关：如实提示，选中态保持规则/全局原样
            toast(
                getString(
                    R.string.clr_mode_direct_unsupported,
                    getString(
                        if (DataStore.globalMode) R.string.clr_mode_global
                        else R.string.clr_mode_rule
                    )
                )
            )
            bindMode(view)
        }
        view.findViewById<View>(R.id.clr_entry_rules).setOnClickListener {
            (activity as? MainActivity)?.displayFragmentWithId(R.id.nav_route)
        }
        view.findViewById<View>(R.id.clr_entry_apps).setOnClickListener {
            startActivity(Intent(requireContext(), AppManagerActivity::class.java))
        }
        view.findViewById<View>(R.id.clr_entry_dns).setOnClickListener {
            (activity as? MainActivity)?.displayFragmentWithId(R.id.nav_settings)
        }
        val lanSwitch = view.findViewById<SwitchCompat>(R.id.clr_entry_lan_switch)
        lanSwitch.isChecked = DataStore.allowAccess
        lanSwitch.setOnCheckedChangeListener { _, checked ->
            if (DataStore.allowAccess == checked) return@setOnCheckedChangeListener
            DataStore.allowAccess = checked
            if (DataStore.serviceState.canStop) {
                val main = activity as? MainActivity
                val text = getString(
                    R.string.clr_lan_applied,
                    getString(if (checked) R.string.clr_value_on else R.string.clr_value_off)
                )
                if (main != null) {
                    main.snackbar(text)
                        .setAction(R.string.apply) { SagerNet.reloadService() }
                        .show()
                } else {
                    SagerNet.reloadService()
                }
            }
        }
        ChengliuAppearance.paint(view)
        refresh()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun setMode(global: Boolean) {
        if (DataStore.globalMode == global) return
        DataStore.globalMode = global
        view?.let { bindMode(it) }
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

    private fun bindMode(root: View) {
        val global = DataStore.globalMode
        bindSeg(root.findViewById(R.id.clr_mode_rule), !global)
        bindSeg(root.findViewById(R.id.clr_mode_global), global)
        bindSeg(root.findViewById(R.id.clr_mode_direct), false)
        root.findViewById<TextView>(R.id.clr_mode_desc).text = getString(
            if (global) R.string.clr_mode_global_desc else R.string.clr_mode_rule_desc
        )
    }

    private fun bindSeg(text: TextView, selected: Boolean) {
        text.setBackgroundResource(if (selected) R.drawable.ic_clh_seg_on_bg else 0)
        val palette = ChengliuAppearance.palette(requireContext())
        text.setTextColor(if (selected) palette.accentBright else palette.muted)
    }

    private data class GroupRow(
        val group: ProxyGroup,
        val count: Int,
        val fastestPing: Int?,
        val fastestStatus: Int,
        val currentName: String?,
    )

    private fun refresh() {
        val root = view ?: return
        bindMode(root)
        // 入口右值里不读 DB 的先同步刷
        root.findViewById<TextView>(R.id.clr_entry_apps_value).text =
            if (!DataStore.proxyApps) getString(R.string.clr_value_off)
            else getString(R.string.clr_value_on) + " · " + getString(
                if (DataStore.bypass) R.string.clr_apps_bypass else R.string.clr_apps_proxy
            )
        root.findViewById<TextView>(R.id.clr_entry_dns_value).text =
            runCatching { Uri.parse(DataStore.remoteDns).host }.getOrNull()
                ?.takeIf { it.isNotBlank() } ?: DataStore.remoteDns
        root.findViewById<TextView>(R.id.clr_entry_lan_sub).text =
            getString(R.string.clr_entry_lan_sub, DataStore.mixedPort)
        val lanSwitch = root.findViewById<SwitchCompat>(R.id.clr_entry_lan_switch)
        if (lanSwitch.isChecked != DataStore.allowAccess) {
            lanSwitch.isChecked = DataStore.allowAccess
        }
        lifecycleScope.launch {
            val (rows, enabledRules) = withContext(Dispatchers.IO) {
                val selected = ProfileManager.getProfile(DataStore.selectedProxy)
                val groups = SagerDatabase.groupDao.allGroups()
                val rows = groups.map { group ->
                    val profiles = SagerDatabase.proxyDao.getByGroup(group.id)
                    val fastest = profiles.filter { it.status == 1 }.minByOrNull { it.ping }
                    GroupRow(
                        group = group,
                        count = profiles.size,
                        fastestPing = fastest?.ping,
                        fastestStatus = fastest?.status ?: 0,
                        currentName = selected
                            ?.takeIf { it.groupId == group.id }
                            ?.let { runCatching { it.displayName() }.getOrDefault("") }
                            ?.takeIf { it.isNotBlank() },
                    )
                }
                rows to SagerDatabase.rulesDao.enabledRules().size
            }
            if (view !== root) return@launch
            root.findViewById<TextView>(R.id.clr_entry_rules_value).text =
                getString(R.string.clr_entry_rules_value, enabledRules)
            bindGroups(root, rows)
            ChengliuAppearance.paint(root)
        }
    }

    private fun bindGroups(root: View, rows: List<GroupRow>) {
        val container = root.findViewById<LinearLayout>(R.id.clr_groups_container)
        val empty = root.findViewById<TextView>(R.id.clr_groups_empty)
        container.removeAllViews()
        empty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        val ctx = requireContext()
        val palette = ChengliuAppearance.palette(ctx)
        rows.forEachIndexed { index, row ->
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.ic_clh_card_bg)
                setPadding(dp(16), dp(14), dp(16), dp(14))
                minimumHeight = dp(64)
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { if (index > 0) topMargin = dp(10) }
                setOnClickListener {
                    (activity as? MainActivity)?.displayFragmentWithId(R.id.nav_group)
                }
            }
            val texts = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                )
            }
            val titleRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            titleRow.addView(TextView(ctx).apply {
                text = runCatching { row.group.displayName() }.getOrDefault("")
                setTextColor(palette.text)
                textSize = 15f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            titleRow.addView(TextView(ctx).apply {
                text = getString(
                    if (row.group.type == GroupType.SUBSCRIPTION) {
                        R.string.clr_group_type_subscription
                    } else {
                        R.string.clr_group_type_basic
                    }
                )
                setTextColor(palette.muted)
                textSize = 10.5f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setBackgroundResource(R.drawable.ic_clh_src_mine_bg)
                setPadding(dp(7), dp(2), dp(7), dp(2))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(6) }
            })
            texts.addView(titleRow)
            texts.addView(TextView(ctx).apply {
                text = listOf(
                    getString(R.string.clr_group_count, row.count),
                    row.currentName?.let { getString(R.string.clr_group_current, it) }
                        ?: getString(R.string.clr_group_current_none),
                ).joinToString(" · ")
                setTextColor(palette.muted)
                textSize = 12f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(3) }
            })
            card.addView(texts)
            val fastestText = if (row.fastestPing != null) {
                ChengliuAppearance.latencyText(ctx, row.fastestPing, row.fastestStatus) +
                    if (ChengliuAppearance.latencyStyle(ctx) ==
                        ChengliuAppearance.LATENCY_NUMBER
                    ) " ms" else ""
            } else {
                getString(R.string.clh_unknown)
            }
            card.addView(TextView(ctx).apply {
                text = getString(R.string.clr_group_fastest, fastestText)
                setTextColor(
                    if (row.fastestPing != null) {
                        ChengliuAppearance.latencyColor(ctx, row.fastestPing, row.fastestStatus)
                    } else {
                        palette.muted
                    }
                )
                textSize = 12.5f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            })
            card.addView(ImageView(ctx).apply {
                setImageResource(R.drawable.ic_clm_chevron)
                imageTintList = ColorStateList.valueOf(palette.faint)
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply {
                    marginStart = dp(4)
                }
            })
            container.addView(card)
        }
    }

    private fun toast(text: String) {
        val main = activity as? MainActivity
        if (main != null) main.snackbar(text).show()
        else Toast.makeText(requireContext(), text, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
