package io.nekohasekai.sagernet.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.assistant.AssistantLink
import io.nekohasekai.sagernet.assistant.AssistantService
import io.nekohasekai.sagernet.assistant.AssistantStore
import io.nekohasekai.sagernet.assistant.ChatStore
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.ktx.readableMessage
import io.nekohasekai.sagernet.ktx.snackbar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * 「给林林提要求」页：通用任务入口，结构与文案对齐 UI 预览
 * （林林状态头 + 可操作徽标、快捷要求、任务卡 已收到→进行中→完成回报）。
 * 消息来自 [ChatStore]，发送与任务确认走 [AssistantLink]；
 * 未配对时顶部提示去助手设置配对。
 */
class AssistantChatFragment : ToolbarFragment(R.layout.layout_assistant_chat) {

    private lateinit var messageList: RecyclerView
    private lateinit var emptyView: View
    private lateinit var unpairedBanner: View
    private lateinit var permissionBadge: View
    private lateinit var connectionText: TextView
    private lateinit var syncText: TextView
    private lateinit var pendingBadge: View
    private lateinit var pendingText: TextView
    private lateinit var inputBar: View
    private lateinit var input: TextInputEditText
    private lateinit var sendButton: MaterialButton
    private lateinit var quickButtons: List<MaterialButton>
    private lateinit var adapter: MessageAdapter

    private var sending = false

    private val chatListener = object : ChatStore.Listener {
        override fun onChatChanged() {
            // ChatStore 已切主线程回调
            if (isAdded && view != null) {
                refreshMessages()
                refreshConnection()
            }
        }
    }

    private val stateListener = object : AssistantLink.StateListener {
        override fun onConnectionStateChanged(state: AssistantLink.ConnectionState) {
            view?.post {
                if (isAdded && view != null) refreshConnection()
            }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        toolbar.setTitle(R.string.menu_assistant_chat)

        messageList = view.findViewById(R.id.assistant_message_list)
        emptyView = view.findViewById(R.id.assistant_empty)
        unpairedBanner = view.findViewById(R.id.assistant_unpaired_banner)
        permissionBadge = view.findViewById(R.id.assistant_permission_badge)
        connectionText = view.findViewById(R.id.assistant_connection_text)
        syncText = view.findViewById(R.id.assistant_sync_text)
        pendingBadge = view.findViewById(R.id.assistant_pending_badge)
        pendingText = view.findViewById(R.id.assistant_pending_text)
        inputBar = view.findViewById(R.id.assistant_input_bar)
        input = view.findViewById(R.id.assistant_input)
        sendButton = view.findViewById(R.id.assistant_send)
        quickButtons = listOf(
            view.findViewById(R.id.assistant_quick_japan),
            view.findViewById(R.id.assistant_quick_korea),
            view.findViewById(R.id.assistant_quick_clean_dead),
            view.findViewById(R.id.assistant_quick_status),
            view.findViewById(R.id.assistant_quick_speedtest),
        )

        adapter = MessageAdapter { taskId, approve, confirmButton, cancelButton ->
            confirmTask(taskId, approve, confirmButton, cancelButton)
        }
        messageList.layoutManager = LinearLayoutManager(requireContext()).apply {
            stackFromEnd = true
        }
        messageList.adapter = adapter

        view.findViewById<View>(R.id.assistant_go_pair).setOnClickListener {
            (activity as? MainActivity)?.displayFragmentWithId(R.id.nav_assistant_settings)
        }
        sendButton.setOnClickListener { send(input.text?.toString().orEmpty(), clearInput = true) }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                send(input.text?.toString().orEmpty(), clearInput = true)
                true
            } else {
                false
            }
        }
        // 快捷要求与预览一致：找个快的日本节点 / 换韩国家宽 / 清理节点 / 查状态 / 全部测速排名
        val quickTexts = listOf(
            R.string.assistant_quick_japan,
            R.string.assistant_quick_korea,
            R.string.assistant_quick_clean_dead,
            R.string.assistant_quick_status,
            R.string.assistant_quick_speedtest,
        )
        quickButtons.zip(quickTexts).forEach { (button, textRes) ->
            button.setOnClickListener { send(getString(textRes), clearInput = false) }
        }
        // 诊断入口（规格 §4.3/§4.5）：直达连接诊断页，不走助手发送路
        view.findViewById<View>(R.id.assistant_quick_diagnose).setOnClickListener {
            startActivity(Intent(requireContext(), ChengliuDiagnosticsActivity::class.java))
        }

        ChatStore.addListener(chatListener)
        AssistantLink.addStateListener(stateListener)
        refreshMessages(scrollToBottom = true)
        refreshConnection()
        ChengliuAppearance.paint(view)

        if (AssistantStore.paired) {
            // 前台服务保活长连接；已在运行时重复 start 无副作用
            AssistantService.start(requireContext())
        }
    }

    override fun onResume() {
        super.onResume()
        if (::messageList.isInitialized) {
            refreshMessages()
            refreshConnection()
            adjustInputBarPadding()
        }
    }

    override fun onDestroyView() {
        ChatStore.removeListener(chatListener)
        AssistantLink.removeStateListener(stateListener)
        super.onDestroyView()
    }

    /** 底部状态栏显示时给输入区让位，避免被 StatsBar 盖住。 */
    private fun adjustInputBarPadding() {
        val bottom = if (DataStore.showBottomBar) {
            resources.getDimension(R.dimen.main_list_padding_bottom).toInt()
        } else {
            (12 * resources.displayMetrics.density).toInt()
        }
        inputBar.setPadding(inputBar.paddingLeft, inputBar.paddingTop, inputBar.paddingRight, bottom)
    }

    private fun refreshConnection() {
        if (!::connectionText.isInitialized) return
        val paired = AssistantStore.paired
        val state = AssistantLink.connectionState
        unpairedBanner.visibility = if (paired) View.GONE else View.VISIBLE
        permissionBadge.visibility = if (paired) View.VISIBLE else View.GONE
        val connectionUi = AssistantUi.connectionUi(state, paired)
        connectionText.text = if (paired && state == AssistantLink.ConnectionState.CONNECTED) {
            getString(R.string.assistant_online_subtitle)
        } else {
            getString(connectionUi.textRes)
        }
        connectionText.setTextColor(
            ContextCompat.getColor(requireContext(), connectionUi.colorRes)
        )
        refreshStatusCard()
    }

    /**
     * 状态卡补充（规格 §4.3）：上次同步 + 待确认数红点。
     * AssistantLink/AssistantStore 无 lastSync 字段，如实以 ChatStore 最近一条
     * 消息/任务的时间为上次同步活动；待确认数 = needs_confirmation 任务数。
     */
    private fun refreshStatusCard() {
        if (!::syncText.isInitialized) return
        val messages = runCatching { ChatStore.list() }.getOrElse { emptyList() }
        val lastTs = messages.maxOfOrNull { it.ts } ?: 0L
        syncText.text = if (lastTs > 0) {
            getString(
                R.string.cla_assistant_last_active,
                AssistantUi.formatTime(lastTs),
            )
        } else {
            getString(R.string.cla_assistant_no_activity)
        }
        val pending = messages.count {
            it.status == ChatStore.TASK_NEEDS_CONFIRMATION && !it.taskId.isNullOrEmpty()
        }
        pendingBadge.visibility = if (pending > 0) View.VISIBLE else View.GONE
        if (pending > 0) {
            pendingText.text = getString(R.string.cla_assistant_pending, pending)
        }
    }

    private fun refreshMessages(scrollToBottom: Boolean = false) {
        if (!::adapter.isInitialized) return
        val messages = runCatching { ChatStore.list() }.getOrElse { emptyList() }
        val layoutManager = messageList.layoutManager as? LinearLayoutManager
        val wasNearBottom = layoutManager == null || adapter.itemCount == 0 ||
            layoutManager.findLastVisibleItemPosition() >= adapter.itemCount - 2
        adapter.submit(messages)
        emptyView.visibility = if (messages.isEmpty()) View.VISIBLE else View.GONE
        if (messages.isNotEmpty() && (scrollToBottom || wasNearBottom)) {
            messageList.post { messageList.scrollToPosition(messages.size - 1) }
        }
    }

    private fun send(rawText: String, clearInput: Boolean) {
        val text = rawText.trim()
        if (text.isEmpty() || sending) return
        if (!AssistantStore.paired) {
            unpairedBanner.visibility = View.VISIBLE
            snackbar(R.string.assistant_not_paired_title).show()
            return
        }
        setSending(true)
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val result = AssistantLink.sendRequest(text)
                if (!isAdded || view == null) return@launch
                when {
                    result.ok -> {
                        if (clearInput && input.text?.toString()?.trim() == text) {
                            input.text?.clear()
                        }
                    }
                    result.queued -> {
                        // 已进 outbox 上线补发，同样清空输入并明确告知
                        if (clearInput && input.text?.toString()?.trim() == text) {
                            input.text?.clear()
                        }
                        snackbar(R.string.assistant_request_queued).show()
                    }
                    else -> snackbar(
                        getString(
                            R.string.assistant_send_failed,
                            result.error ?: getString(R.string.assistant_connection_disconnected),
                        )
                    ).show()
                }
                refreshMessages(scrollToBottom = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isAdded) {
                    snackbar(getString(R.string.assistant_send_failed, e.readableMessage)).show()
                }
            } finally {
                if (isAdded && view != null) setSending(false)
            }
        }
    }

    private fun setSending(value: Boolean) {
        sending = value
        sendButton.isEnabled = !value
        sendButton.setText(if (value) R.string.assistant_sending else R.string.assistant_send)
        quickButtons.forEach { it.isEnabled = !value }
    }

    private fun confirmTask(
        taskId: String,
        approve: Boolean,
        confirmButton: Button,
        cancelButton: Button,
    ) {
        confirmButton.isEnabled = false
        cancelButton.isEnabled = false
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val result = AssistantLink.confirmTask(taskId, approve)
                if (!isAdded || view == null) return@launch
                if (result.ok) {
                    snackbar(
                        if (approve) R.string.assistant_confirm_sent
                        else R.string.assistant_cancel_sent
                    ).show()
                    refreshMessages()
                } else {
                    snackbar(
                        getString(
                            R.string.assistant_action_failed,
                            result.error ?: getString(R.string.assistant_connection_disconnected),
                        )
                    ).show()
                    confirmButton.isEnabled = true
                    cancelButton.isEnabled = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isAdded && view != null) {
                    snackbar(getString(R.string.assistant_action_failed, e.readableMessage)).show()
                    confirmButton.isEnabled = true
                    cancelButton.isEnabled = true
                }
            }
        }
    }

    private class MessageAdapter(
        private val onConfirm: (String, Boolean, Button, Button) -> Unit,
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        private var messages: List<ChatStore.ChatMessage> = emptyList()

        fun submit(list: List<ChatStore.ChatMessage>) {
            messages = list
            notifyDataSetChanged()
        }

        override fun getItemCount(): Int = messages.size

        override fun getItemViewType(position: Int): Int {
            val message = messages[position]
            return when {
                message.kind == ChatStore.KIND_RESULT_CARD -> TYPE_RESULT
                message.role == ChatStore.ROLE_USER -> TYPE_USER
                message.kind == ChatStore.KIND_TASK ||
                    message.kind == ChatStore.KIND_COMMAND_CARD -> TYPE_TASK
                else -> TYPE_ASSISTANT
            }
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return when (viewType) {
                TYPE_USER -> BubbleHolder(
                    inflater.inflate(R.layout.item_assistant_message_user, parent, false)
                )
                TYPE_TASK -> TaskHolder(
                    inflater.inflate(R.layout.item_assistant_task_card, parent, false)
                )
                TYPE_RESULT -> ResultHolder(
                    inflater.inflate(R.layout.item_assistant_result_card, parent, false)
                )
                else -> BubbleHolder(
                    inflater.inflate(R.layout.item_assistant_message_assistant, parent, false)
                )
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            ChengliuAppearance.paint(holder.itemView)
            val message = messages[position]
            when (holder) {
                is BubbleHolder -> holder.bind(message)
                is TaskHolder -> holder.bind(message, onConfirm)
                is ResultHolder -> holder.bind(message)
            }
        }

        private class BubbleHolder(view: View) : RecyclerView.ViewHolder(view) {
            private val text: TextView = view.findViewById(R.id.assistant_message_text)
            private val time: TextView = view.findViewById(R.id.assistant_message_time)

            fun bind(message: ChatStore.ChatMessage) {
                text.text = message.text
                val formatted = AssistantUi.formatTime(message.ts)
                // 离线排队中的用户消息明确标出，不假装已送达
                time.text = if (message.status == ChatStore.STATUS_QUEUED) {
                    val queued = itemView.context.getString(R.string.assistant_message_queued)
                    if (formatted.isEmpty()) queued else "$formatted · $queued"
                } else {
                    formatted
                }
                time.visibility = if (time.text.isEmpty()) View.GONE else View.VISIBLE
            }
        }

        private class ResultHolder(view: View) : RecyclerView.ViewHolder(view) {
            private val text: TextView = view.findViewById(R.id.assistant_message_text)
            private val time: TextView = view.findViewById(R.id.assistant_message_time)

            fun bind(message: ChatStore.ChatMessage) {
                text.text = message.text
                val formatted = AssistantUi.formatTime(message.ts)
                time.text = formatted
                time.visibility = if (formatted.isEmpty()) View.GONE else View.VISIBLE
            }
        }

        private class TaskHolder(view: View) : RecyclerView.ViewHolder(view) {
            private val statusDot: TextView = view.findViewById(R.id.assistant_task_status_dot)
            private val statusText: TextView = view.findViewById(R.id.assistant_task_status)
            private val progress: View = view.findViewById(R.id.assistant_task_progress)
            private val text: TextView = view.findViewById(R.id.assistant_message_text)
            private val progressText: TextView =
                view.findViewById(R.id.assistant_task_progress_text)
            private val time: TextView = view.findViewById(R.id.assistant_message_time)
            private val actions: View = view.findViewById(R.id.assistant_task_actions)
            private val confirmButton: MaterialButton =
                view.findViewById(R.id.assistant_task_confirm)
            private val cancelButton: MaterialButton =
                view.findViewById(R.id.assistant_task_cancel)

            fun bind(
                message: ChatStore.ChatMessage,
                onConfirm: (String, Boolean, Button, Button) -> Unit,
            ) {
                val context = itemView.context
                val (labelRes, colorRes, spinning) = when (message.status) {
                    ChatStore.TASK_RECEIVED -> Triple(
                        R.string.assistant_task_received, R.color.cl_muted, false
                    )
                    ChatStore.TASK_IN_PROGRESS -> Triple(
                        R.string.assistant_task_in_progress, R.color.cl_warn, true
                    )
                    ChatStore.TASK_NEEDS_CONFIRMATION -> Triple(
                        R.string.assistant_task_needs_confirmation,
                        R.color.cl_bad,
                        false,
                    )
                    ChatStore.TASK_COMPLETED -> Triple(
                        R.string.assistant_task_completed, R.color.cl_accent, false
                    )
                    ChatStore.TASK_FAILED -> Triple(
                        R.string.assistant_task_failed, R.color.cl_bad, false
                    )
                    else -> Triple(
                        R.string.assistant_task_title, R.color.cl_faint, false
                    )
                }
                statusText.setText(labelRes)
                val statusColor = ContextCompat.getColor(context, colorRes)
                statusDot.setTextColor(statusColor)
                statusText.setTextColor(statusColor)
                progress.visibility = if (spinning) View.VISIBLE else View.GONE

                text.text = message.text
                text.visibility = if (message.text.isEmpty()) View.GONE else View.VISIBLE

                // 进度步骤逐行展示（对齐预览任务卡），与正文重复的最后一行不重复显示
                val lines = message.progress
                    .filter { it.isNotBlank() && it != message.text }
                    .map { "· $it" }
                progressText.text = lines.joinToString("\n")
                progressText.visibility = if (lines.isEmpty()) View.GONE else View.VISIBLE

                val formatted = AssistantUi.formatTime(message.ts)
                time.text = formatted
                time.visibility = if (formatted.isEmpty()) View.GONE else View.VISIBLE

                val taskId = message.taskId.orEmpty()
                val needsConfirmation = message.status == ChatStore.TASK_NEEDS_CONFIRMATION
                actions.visibility =
                    if (needsConfirmation && taskId.isNotEmpty()) View.VISIBLE else View.GONE
                confirmButton.isEnabled = true
                cancelButton.isEnabled = true
                confirmButton.setOnClickListener {
                    onConfirm(taskId, true, confirmButton, cancelButton)
                }
                cancelButton.setOnClickListener {
                    onConfirm(taskId, false, confirmButton, cancelButton)
                }
            }
        }

        companion object {
            private const val TYPE_USER = 0
            private const val TYPE_ASSISTANT = 1
            private const val TYPE_TASK = 2
            private const val TYPE_RESULT = 3
        }
    }
}
