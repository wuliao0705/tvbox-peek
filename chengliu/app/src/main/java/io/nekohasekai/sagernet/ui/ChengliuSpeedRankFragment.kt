package io.nekohasekai.sagernet.ui

import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.google.android.material.card.MaterialCardView
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.assistant.NodeProbe
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.ktx.readableMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Locale

/**
 * 澄流测速榜（规格 §4.5）：WiFi/移动双 tab、排名列表、「连最快」大按钮、全部测速。
 *
 * 数据口径（如实，不造假）：[NodeProbe] 只公开「当前网络」分榜 [NodeProbe.ranking]
 * （按综合分降序，含延迟/综合分/dead；抖动只在 probeAll 本轮 results 里，
 * 带宽 MVP 未测恒 null）。故双 tab 中非当前网络的榜如实标注暂无数据，
 * 抖动在本页刚测完后从 results 合并显示，其余时候显示 --。
 * 连接走与首页同一条路：[NodeProbe.switchTo] 选节点 + 未运行时
 * [VpnRequestActivity.StartService] 拉起（VPN 授权走系统流程）。
 */
class ChengliuSpeedRankFragment : ToolbarFragment(R.layout.fragment_chengliu_speed_rank) {

    private lateinit var tabsRow: LinearLayout
    private lateinit var currentNetText: TextView
    private lateinit var emptyText: TextView
    private lateinit var listRoot: LinearLayout
    private lateinit var progress: ProgressBar
    private lateinit var probeButton: View
    private lateinit var fastestButton: View

    /** 当前展示的 tab："wifi" / "mobile"，默认跟随当前网络。 */
    private var tab: String = "wifi"
    private var probing = false

    /** 本页刚测完的抖动（profileId -> jitterMs），榜单 API 本身不带抖动。 */
    private val freshJitter = mutableMapOf<Long, Double>()

    private val connect = registerForActivityResult(VpnRequestActivity.StartService()) { denied ->
        if (denied) toast(getString(R.string.vpn_permission_denied))
        refresh()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        tabsRow = view.findViewById(R.id.cla_rank_tabs)
        currentNetText = view.findViewById(R.id.cla_rank_current_net)
        emptyText = view.findViewById(R.id.cla_rank_empty)
        listRoot = view.findViewById(R.id.cla_rank_list)
        progress = view.findViewById(R.id.cla_rank_progress)
        probeButton = view.findViewById(R.id.cla_rank_probe_all)
        fastestButton = view.findViewById(R.id.cla_rank_connect_fastest)

        tab = when (NodeProbe.networkFingerprint().type) {
            "mobile" -> "mobile"
            else -> "wifi"
        }
        probeButton.setOnClickListener { probeAll() }
        fastestButton.setOnClickListener { connectFastest() }
        refresh()
        ChengliuAppearance.paint(view)
    }

    override fun onResume() {
        super.onResume()
        if (::listRoot.isInitialized) refresh()
    }

    private fun netLabel(type: String): String = getString(
        when (type) {
            "wifi" -> R.string.cla_rank_net_wifi
            "mobile" -> R.string.cla_rank_net_mobile
            "ethernet" -> R.string.cla_rank_net_ethernet
            else -> R.string.cla_rank_net_unknown
        }
    )

    private fun refresh() {
        if (!::listRoot.isInitialized || !isAdded) return
        val ctx = requireContext()
        val p = ChengliuAppearance.palette(ctx)
        val currentType = NodeProbe.networkFingerprint().type
        currentNetText.text = getString(R.string.cla_rank_current_net, netLabel(currentType))

        // 双 tab（选中态 accentSoft + accent 字，与外观中心分段一致）
        tabsRow.removeAllViews()
        listOf(
            "wifi" to R.string.cla_rank_wifi,
            "mobile" to R.string.cla_rank_mobile,
        ).forEachIndexed { index, (value, labelRes) ->
            val selected = value == tab
            tabsRow.addView(TextView(ctx).apply {
                setText(labelRes)
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                if (selected) setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(if (selected) p.accent else p.muted)
                setPadding(dp(6), dp(11), dp(6), dp(11))
                background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(if (selected) p.accentSoft else p.card)
                    setStroke(dp(1), if (selected) p.accent else p.border)
                }
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
                ).apply { if (index > 0) marginStart = dp(8) }
                setOnClickListener {
                    tab = value
                    refresh()
                }
            })
        }

        listRoot.removeAllViews()
        if (tab != currentType) {
            // NodeProbe 只公开当前网络榜，另一榜如实标注暂无数据
            emptyText.text = getString(R.string.cla_rank_empty_other, netLabel(currentType))
            emptyText.visibility = View.VISIBLE
            return
        }
        val ranking = NodeProbe.ranking()
        if (ranking.length() == 0) {
            emptyText.setText(R.string.cla_rank_empty_current)
            emptyText.visibility = View.VISIBLE
            return
        }
        emptyText.visibility = View.GONE
        for (i in 0 until ranking.length()) {
            val entry = ranking.optJSONObject(i) ?: continue
            listRoot.addView(rankRow(i + 1, entry))
        }
        view?.let { ChengliuAppearance.paint(it) }
    }

    private fun rankRow(rank: Int, entry: JSONObject): View {
        val ctx = requireContext()
        val row = LayoutInflater.from(ctx)
            .inflate(R.layout.item_chengliu_rank, listRoot, false)
        val profileId = entry.optLong("profileId")
        val name = entry.optString("name")
        val dead = entry.optBoolean("dead")
        val latency = if (entry.isNull("latencyMs")) null
        else entry.optDouble("latencyMs").takeIf { !it.isNaN() }
        val selected = profileId != 0L && profileId == DataStore.selectedProxy

        row.findViewById<TextView>(R.id.cla_rank_no).text = rank.toString()
        row.findViewById<TextView>(R.id.cla_rank_cc).text =
            ChengliuHomeFragment.countryCode(name)
        row.findViewById<TextView>(R.id.cla_rank_name).text = name
        row.findViewById<TextView>(R.id.cla_rank_badge).apply {
            visibility = if (selected || dead) View.VISIBLE else View.GONE
            setText(if (dead) R.string.cla_rank_dead else R.string.cla_rank_selected)
        }
        val jitter = freshJitter[profileId]
        row.findViewById<TextView>(R.id.cla_rank_meta).text = listOf(
            getString(
                R.string.cla_rank_score,
                String.format(Locale.US, "%.1f", entry.optDouble("score")),
            ),
            getString(
                R.string.cla_rank_jitter,
                if (jitter != null) {
                    String.format(Locale.US, "%.0fms", jitter)
                } else {
                    "--"
                },
            ),
            getString(R.string.cla_rank_bandwidth),
        ).joinToString(" · ")

        val status = when {
            dead -> 2
            latency != null -> 1
            else -> 0
        }
        val ping = latency?.toInt() ?: 0
        row.findViewById<TextView>(R.id.cla_rank_latency).apply {
            text = ChengliuAppearance.latencyText(ctx, ping, status)
            setTextColor(ChengliuAppearance.latencyColor(ctx, ping, status))
        }
        if (selected) {
            (row as? MaterialCardView)?.apply {
                val p = ChengliuAppearance.palette(ctx)
                strokeColor = p.accent
                strokeWidth = dp(2)
            }
        }
        row.alpha = if (dead) 0.55f else 1f
        row.setOnClickListener { switchTo(profileId, name, connect = false) }
        return row
    }

    private fun probeAll(onDone: (() -> Unit)? = null) {
        if (probing) return
        probing = true
        progress.visibility = View.VISIBLE
        probeButton.isEnabled = false
        (probeButton as? TextView)?.setText(R.string.cla_rank_probing)
        toast(getString(R.string.cla_rank_probing))
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val out = withContext(Dispatchers.IO) {
                    NodeProbe.probeAll(report = false)
                }
                val results = out.optJSONArray("results")
                val total = results?.length() ?: 0
                var ok = 0
                if (results != null) {
                    for (i in 0 until results.length()) {
                        val r = results.optJSONObject(i) ?: continue
                        if (r.optBoolean("success")) ok++
                        val pid = r.optLong("profileId")
                        if (pid > 0 && !r.isNull("jitterMs")) {
                            freshJitter[pid] = r.optDouble("jitterMs")
                        }
                    }
                }
                if (!isAdded) return@launch
                toast(getString(R.string.cla_rank_probe_done, total, ok))
                refresh()
                onDone?.invoke()
            } catch (e: Exception) {
                if (isAdded) {
                    toast(getString(R.string.cla_rank_probe_fail, e.readableMessage))
                }
            } finally {
                probing = false
                if (isAdded && view != null) {
                    progress.visibility = View.GONE
                    probeButton.isEnabled = true
                    (probeButton as? TextView)?.setText(R.string.cla_rank_probe_all)
                }
            }
        }
    }

    /** 连最快：当前网络榜首（非 dead）选上，未运行则同首页路拉起连接。 */
    private fun connectFastest() {
        val currentType = NodeProbe.networkFingerprint().type
        if (tab != currentType) tab = currentType.takeIf { it == "wifi" || it == "mobile" } ?: tab
        val best = bestEntry()
        if (best == null) {
            // 榜单为空/全 dead：先全量测一轮再连（与 NodeProbe.selectBest 同口径）
            toast(getString(R.string.cla_rank_no_fastest))
            probeAll {
                val after = bestEntry()
                if (after != null) {
                    switchTo(after.optLong("profileId"), after.optString("name"), connect = true)
                }
            }
            return
        }
        switchTo(best.optLong("profileId"), best.optString("name"), connect = true)
    }

    private fun bestEntry(): JSONObject? {
        val ranking = NodeProbe.ranking()
        for (i in 0 until ranking.length()) {
            val entry = ranking.optJSONObject(i) ?: continue
            if (!entry.optBoolean("dead") && entry.optLong("profileId") > 0) return entry
        }
        return null
    }

    private fun switchTo(profileId: Long, name: String, connect: Boolean) {
        if (profileId <= 0) return
        viewLifecycleOwner.lifecycleScope.launch {
            val out = withContext(Dispatchers.IO) {
                NodeProbe.switchTo(profileId, startIfStopped = false)
            }
            if (!isAdded || view == null) return@launch
            if (!out.optBoolean("ok")) {
                toast(getString(R.string.cla_rank_switch_fail))
                return@launch
            }
            if (connect) {
                toast(getString(R.string.cla_rank_connecting, name))
                // 已在跑时 switchTo 已 reload；未跑同首页走 StartService 授权路
                if (!DataStore.serviceState.canStop) this@ChengliuSpeedRankFragment.connect.launch(null)
            } else {
                toast(getString(R.string.cla_rank_switched, name))
            }
            refresh()
        }
    }

    private fun toast(text: String) {
        Toast.makeText(requireContext(), text, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()
}
