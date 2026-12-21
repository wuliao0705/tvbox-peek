package io.nekohasekai.sagernet.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.assistant.AssistantLink
import io.nekohasekai.sagernet.assistant.AssistantLog
import io.nekohasekai.sagernet.assistant.AssistantService
import io.nekohasekai.sagernet.assistant.AssistantStore
import io.nekohasekai.sagernet.ktx.readableMessage
import io.nekohasekai.sagernet.ktx.snackbar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 助手设置页（对齐预览「我的」页的助手权限 / 操作日志 / 一键撤销结构与文案）：
 * 后端地址、一次性配对码配对、连接状态、权限开关、操作日志与一键撤销。
 * 状态读写走 assistant 包的 [AssistantStore] / [AssistantLink] / [AssistantLog]。
 */
class AssistantSettingsFragment : ToolbarFragment(R.layout.layout_assistant_settings) {

    private lateinit var connectionDot: TextView
    private lateinit var connectionText: TextView
    private lateinit var pairState: TextView
    private lateinit var serverUrlInput: TextInputEditText
    private lateinit var pairCodeInput: TextInputEditText
    private lateinit var pairButton: MaterialButton
    private lateinit var pairResult: TextView
    private lateinit var syncSwitch: MaterialSwitch
    private lateinit var autoRepairSwitch: MaterialSwitch
    private lateinit var pinnedSwitch: MaterialSwitch
    private lateinit var logList: LinearLayout
    private lateinit var logEmpty: TextView
    private lateinit var logMore: TextView
    private lateinit var revokeButton: MaterialButton

    private var pairing = false
    private var revoking = false
    private var syncingSwitches = false

    private val stateListener = object : AssistantLink.StateListener {
        override fun onConnectionStateChanged(state: AssistantLink.ConnectionState) {
            view?.post {
                if (isAdded && view != null) refreshConnection()
            }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        toolbar.setTitle(R.string.menu_assistant_settings)

        connectionDot = view.findViewById(R.id.assistant_connection_dot)
        connectionText = view.findViewById(R.id.assistant_connection_text)
        pairState = view.findViewById(R.id.assistant_pair_state)
        serverUrlInput = view.findViewById(R.id.assistant_server_url)
        pairCodeInput = view.findViewById(R.id.assistant_pair_code)
        pairButton = view.findViewById(R.id.assistant_pair)
        pairResult = view.findViewById(R.id.assistant_pair_result)
        syncSwitch = view.findViewById(R.id.assistant_sync_user_nodes)
        autoRepairSwitch = view.findViewById(R.id.assistant_auto_repair)
        pinnedSwitch = view.findViewById(R.id.assistant_pinned)
        logList = view.findViewById(R.id.assistant_log_list)
        logEmpty = view.findViewById(R.id.assistant_log_empty)
        logMore = view.findViewById(R.id.assistant_log_more)
        revokeButton = view.findViewById(R.id.assistant_revoke)

        serverUrlInput.setText(AssistantStore.serverUrl)

        view.findViewById<View>(R.id.assistant_reconnect).setOnClickListener { reconnect() }
        view.findViewById<View>(R.id.assistant_save_server).setOnClickListener {
            if (saveServerUrl()) {
                snackbar(R.string.assistant_server_saved).show()
                if (AssistantStore.paired) AssistantService.start(requireContext())
                refreshConnection()
            }
        }
        pairButton.setOnClickListener { pair() }
        pairCodeInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                pair()
                true
            } else {
                false
            }
        }

        syncSwitch.setOnCheckedChangeListener { _, checked ->
            AssistantStore.syncUserNodes = checked
        }
        autoRepairSwitch.setOnCheckedChangeListener { _, checked ->
            AssistantStore.autoRepair = checked
        }
        pinnedSwitch.setOnCheckedChangeListener { _, checked ->
            AssistantStore.pinned = checked
            if (!syncingSwitches) {
                snackbar(
                    if (checked) R.string.assistant_pinned_on else R.string.assistant_pinned_off
                ).show()
            }
        }

        view.findViewById<View>(R.id.assistant_log_refresh).setOnClickListener {
            refreshLog()
            snackbar(R.string.assistant_log_refreshed).show()
        }
        revokeButton.setOnClickListener { confirmRevoke() }

        AssistantLink.addStateListener(stateListener)
        refreshState()
        refreshLog()
    }

    override fun onResume() {
        super.onResume()
        if (::connectionText.isInitialized) {
            refreshState()
            refreshLog()
        }
    }

    override fun onDestroyView() {
        AssistantLink.removeStateListener(stateListener)
        super.onDestroyView()
    }

    private fun refreshState() {
        refreshConnection()
        val paired = AssistantStore.paired
        pairState.text = if (paired) {
            val deviceId = AssistantStore.deviceId?.takeIf { it.isNotBlank() }
            if (deviceId == null) {
                getString(R.string.assistant_paired)
            } else {
                getString(R.string.assistant_paired_device, maskDeviceId(deviceId))
            }
        } else {
            getString(R.string.assistant_not_paired)
        }
        if (!serverUrlInput.isFocused &&
            serverUrlInput.text?.toString().orEmpty() != AssistantStore.serverUrl
        ) {
            serverUrlInput.setText(AssistantStore.serverUrl)
        }
        // 程序化同步开关状态（监听里写回的是同一个值；钉住开关此时不弹提示）
        syncingSwitches = true
        syncSwitch.isChecked = AssistantStore.syncUserNodes
        autoRepairSwitch.isChecked = AssistantStore.autoRepair
        pinnedSwitch.isChecked = AssistantStore.pinned
        syncingSwitches = false
        revokeButton.isEnabled = paired && !revoking
    }

    private fun refreshConnection() {
        if (!::connectionText.isInitialized) return
        val ui = AssistantUi.connectionUi(AssistantLink.connectionState, AssistantStore.paired)
        connectionText.setText(ui.textRes)
        connectionDot.setTextColor(ContextCompat.getColor(requireContext(), ui.colorRes))
    }

    private fun maskDeviceId(deviceId: String): String {
        return if (deviceId.length > 8) {
            deviceId.take(4) + "…" + deviceId.takeLast(4)
        } else {
            deviceId
        }
    }

    /** 校验并保存后端地址；不合法时提示并返回 false。 */
    private fun saveServerUrl(): Boolean {
        val raw = serverUrlInput.text?.toString().orEmpty().trim().trimEnd('/')
        val lower = raw.lowercase(Locale.ROOT)
        val valid = (lower.startsWith("https://") || lower.startsWith("http://") ||
            lower.startsWith("wss://") || lower.startsWith("ws://")) &&
            raw.substringAfter("://").isNotBlank()
        if (!valid) {
            snackbar(R.string.assistant_server_url_invalid).show()
            serverUrlInput.requestFocus()
            return false
        }
        AssistantStore.serverUrl = raw
        if (serverUrlInput.text?.toString() != raw) serverUrlInput.setText(raw)
        return true
    }

    private fun reconnect() {
        if (!AssistantStore.paired) {
            snackbar(R.string.assistant_not_paired_title).show()
            return
        }
        AssistantService.start(requireContext())
        snackbar(R.string.assistant_connection_connecting).show()
        refreshConnection()
    }

    private fun pair() {
        if (pairing) return
        if (!saveServerUrl()) return
        val code = pairCodeInput.text?.toString().orEmpty().trim()
        if (code.isEmpty()) {
            snackbar(R.string.assistant_pair_code_empty).show()
            pairCodeInput.requestFocus()
            return
        }
        pairing = true
        pairButton.isEnabled = false
        pairButton.setText(R.string.assistant_pairing)
        pairResult.visibility = View.GONE
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val result = AssistantLink.pair(code)
                if (isAdded && view != null) {
                    pairResult.text = if (result.ok) {
                        getString(R.string.assistant_pair_success)
                    } else {
                        getString(
                            R.string.assistant_pair_failed,
                            result.error ?: getString(R.string.assistant_connection_disconnected),
                        )
                    }
                    pairResult.visibility = View.VISIBLE
                    if (result.ok && AssistantStore.paired) {
                        pairCodeInput.text?.clear()
                        AssistantService.start(requireContext())
                    }
                    refreshState()
                    refreshLog()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isAdded && view != null) {
                    pairResult.text = getString(R.string.assistant_pair_failed, e.readableMessage)
                    pairResult.visibility = View.VISIBLE
                    refreshState()
                }
            } finally {
                pairing = false
                if (isAdded && view != null) {
                    pairButton.isEnabled = true
                    pairButton.setText(R.string.assistant_pair)
                }
            }
        }
    }

    private fun confirmRevoke() {
        if (revoking) return
        if (!AssistantStore.paired) {
            snackbar(R.string.assistant_not_paired_title).show()
            return
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.assistant_revoke_confirm_title)
            .setMessage(R.string.assistant_revoke_confirm_message)
            .setPositiveButton(R.string.assistant_revoke_button) { _, _ -> revoke() }
            .setNegativeButton(R.string.assistant_cancel, null)
            .show()
    }

    private fun revoke() {
        revoking = true
        revokeButton.isEnabled = false
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val result = AssistantLink.revokeAssistant()
                // 本地撤销立即生效；停掉前台服务，通知文案不再显示已连接
                AssistantService.stop(requireContext())
                if (isAdded && view != null) {
                    if (result.error.isNullOrBlank()) {
                        snackbar(R.string.assistant_revoked).show()
                    } else {
                        snackbar(
                            getString(R.string.assistant_revoked_server_failed, result.error)
                        ).show()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isAdded && view != null) {
                    snackbar(getString(R.string.assistant_revoke_failed, e.readableMessage)).show()
                }
            } finally {
                revoking = false
                if (isAdded && view != null) {
                    refreshState()
                    refreshLog()
                }
            }
        }
    }

    private fun refreshLog() {
        if (!::logList.isInitialized) return
        // AssistantLog.list 按时间正序返回最近条目，界面倒序展示
        val entries = runCatching { AssistantLog.list() }.getOrElse { emptyList() }
        logList.removeAllViews()
        logEmpty.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
        val shown = entries.asReversed().take(MAX_LOG_SHOWN)
        val inflater = LayoutInflater.from(requireContext())
        for (entry in shown) {
            val item = inflater.inflate(R.layout.item_assistant_log, logList, false)
            val title: TextView = item.findViewById(R.id.assistant_log_title)
            val time: TextView = item.findViewById(R.id.assistant_log_time)
            val detail: TextView = item.findViewById(R.id.assistant_log_detail)
            title.text = entry.summary.ifBlank { entry.kind }
            val detailText = listOf(entry.kind, entry.result)
                .filter { it.isNotBlank() && it != title.text.toString() }
                .joinToString(" · ")
            detail.text = detailText
            detail.visibility = if (detailText.isEmpty()) View.GONE else View.VISIBLE
            val formatted = AssistantUi.formatTime(entry.ts)
            time.text = formatted
            time.visibility = if (formatted.isEmpty()) View.GONE else View.VISIBLE
            logList.addView(item)
        }
        if (entries.size > MAX_LOG_SHOWN) {
            logMore.text = getString(R.string.assistant_log_more, MAX_LOG_SHOWN)
            logMore.visibility = View.VISIBLE
        } else {
            logMore.visibility = View.GONE
        }
    }

    companion object {
        private const val MAX_LOG_SHOWN = 100
    }
}
