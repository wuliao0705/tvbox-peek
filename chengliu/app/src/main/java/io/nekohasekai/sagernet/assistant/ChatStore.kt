package io.nekohasekai.sagernet.assistant

import android.content.Context
import android.os.Handler
import android.os.Looper
import io.nekohasekai.sagernet.SagerNet
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/**
 * App 内助手聊天/任务消息存储：JSON-lines 存 filesDir/assistant-chat.jsonl。
 *
 * 消息模型与服务端对齐：{chatId, role, kind, text, taskId, status, ts}，
 * kind ∈ text|command_card|result_card|task；额外保留 commandId 与任务 progress
 * 文本列表供 UI 渲染进度卡。任务消息 chatId 固定为 "task:<taskId>"，
 * [upsertTask] 按 taskId 原地更新同一条，不刷屏。
 */
object ChatStore {

    const val ROLE_USER = "user"
    const val ROLE_ASSISTANT = "assistant"

    const val KIND_TEXT = "text"
    const val KIND_COMMAND_CARD = "command_card"
    const val KIND_RESULT_CARD = "result_card"
    const val KIND_TASK = "task"

    // 任务状态（服务端 chat.task）
    const val TASK_RECEIVED = "received"
    const val TASK_IN_PROGRESS = "in_progress"
    const val TASK_NEEDS_CONFIRMATION = "needs_confirmation"
    const val TASK_COMPLETED = "completed"
    const val TASK_FAILED = "failed"

    // 用户消息状态
    const val STATUS_QUEUED = "queued"
    const val STATUS_SENT = "sent"
    const val STATUS_DELIVERED = "delivered"
    const val STATUS_READ = "read"

    data class ChatMessage(
        val chatId: String,
        val role: String,
        val kind: String,
        val text: String,
        val taskId: String? = null,
        val status: String = STATUS_SENT,
        val ts: Long = System.currentTimeMillis(),
        val commandId: String? = null,
        val progress: List<String> = emptyList()
    ) {
        fun toJson(): JSONObject {
            val obj = JSONObject()
                .put("chatId", chatId)
                .put("role", role)
                .put("kind", kind)
                .put("text", text)
                .put("status", status)
                .put("ts", ts)
            if (taskId != null) obj.put("taskId", taskId)
            if (commandId != null) obj.put("commandId", commandId)
            if (progress.isNotEmpty()) {
                val arr = JSONArray()
                for (line in progress) arr.put(line)
                obj.put("progress", arr)
            }
            return obj
        }

        companion object {
            fun fromJson(obj: JSONObject): ChatMessage {
                val progress = ArrayList<String>()
                val arr = obj.optJSONArray("progress")
                if (arr != null) {
                    for (i in 0 until arr.length()) progress.add(arr.optString(i))
                }
                return ChatMessage(
                    chatId = obj.optString("chatId"),
                    role = obj.optString("role", ROLE_ASSISTANT),
                    kind = obj.optString("kind", KIND_TEXT),
                    text = obj.optString("text"),
                    taskId = obj.optString("taskId").takeIf { it.isNotEmpty() },
                    status = obj.optString("status", STATUS_SENT),
                    ts = obj.optLong("ts", System.currentTimeMillis()),
                    commandId = obj.optString("commandId").takeIf { it.isNotEmpty() },
                    progress = progress
                )
            }
        }
    }

    /** UI 监听器：消息变化时在主线程回调，UI 收到后重新 [list] 刷新。 */
    interface Listener {
        fun onChatChanged()
    }

    private const val FILE_NAME = "assistant-chat.jsonl"
    private const val MAX_MESSAGES_KEPT = 1000

    private val listeners = CopyOnWriteArrayList<Listener>()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private fun chatFile(): File {
        val context = appContext ?: SagerNet.application
        return File(context.filesDir, FILE_NAME)
    }

    fun addListener(listener: Listener) {
        if (!listeners.contains(listener)) listeners.add(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    // lambda 形式监听（UI 线用法），内部包装成 Listener 并记住映射以便移除
    private val lambdaListeners = HashMap<() -> Unit, Listener>()

    @Synchronized
    fun addListener(listener: () -> Unit) {
        if (lambdaListeners.containsKey(listener)) return
        val wrapper = object : Listener {
            override fun onChatChanged() = listener()
        }
        lambdaListeners[listener] = wrapper
        addListener(wrapper)
    }

    @Synchronized
    fun removeListener(listener: () -> Unit) {
        lambdaListeners.remove(listener)?.let { removeListener(it) }
    }

    private fun notifyChanged() {
        if (listeners.isEmpty()) return
        mainHandler.post {
            for (listener in listeners) {
                try {
                    listener.onChatChanged()
                } catch (e: Exception) {
                    // 单个监听器异常不影响其他监听器与通道
                }
            }
        }
    }

    /** 追加一条消息（用户消息、助手回复、结果卡等）。 */
    @Synchronized
    fun append(message: ChatMessage) {
        try {
            chatFile().appendText(message.toJson().toString() + "\n")
            trimIfNeeded()
        } catch (e: Exception) {
            // 存储失败不阻塞通道；UI 下次 list 时以文件为准
        }
        notifyChanged()
    }

    /** 追加用户消息；chatId 用 clientMsgId，与服务端去重键一致。 */
    fun appendUser(text: String, clientMsgId: String, status: String = STATUS_QUEUED): ChatMessage {
        val message = ChatMessage(
            chatId = clientMsgId,
            role = ROLE_USER,
            kind = KIND_TEXT,
            text = text,
            status = status,
            ts = System.currentTimeMillis()
        )
        append(message)
        return message
    }

    /** 更新某条消息的状态（如 queued -> sent），按 chatId 定位。 */
    @Synchronized
    fun updateStatus(chatId: String, status: String) {
        val all = readAll().toMutableList()
        val index = all.indexOfFirst { it.chatId == chatId }
        if (index < 0) return
        all[index] = all[index].copy(status = status)
        writeAll(all)
        notifyChanged()
    }

    /**
     * 插入或更新任务卡。同一 taskId 只保留一条，状态/进度/结果原地刷新。
     * [text] 为卡片主文案（通常是要求原文或最新进度/结果），[progress] 为进度行列表。
     */
    @Synchronized
    fun upsertTask(
        taskId: String,
        status: String,
        text: String,
        progress: List<String> = emptyList(),
        ts: Long = System.currentTimeMillis()
    ): ChatMessage {
        val chatId = "task:$taskId"
        val all = readAll().toMutableList()
        val index = all.indexOfFirst { it.chatId == chatId }
        val message = ChatMessage(
            chatId = chatId,
            role = ROLE_ASSISTANT,
            kind = KIND_TASK,
            text = text,
            taskId = taskId,
            status = status,
            ts = if (index >= 0) all[index].ts else ts,
            progress = progress
        )
        if (index >= 0) all[index] = message else all.add(message)
        writeAll(all)
        notifyChanged()
        return message
    }

    /** 最近 [limit] 条，按时间正序（旧 -> 新）返回。 */
    @Synchronized
    fun list(limit: Int = 500): List<ChatMessage> =
        readAll().takeLast(limit.coerceAtLeast(0))

    /**
     * [list] 的 JSON 形式，供按 JSONObject 渲染的 UI 直接使用。
     * 字段：chatId/role/kind/text/status/ts/taskId/commandId/progress(字符串数组)。
     */
    fun listJson(limit: Int = 500): List<JSONObject> = list(limit).map { it.toJson() }

    @Synchronized
    fun clear() {
        try {
            chatFile().delete()
        } catch (e: Exception) {
            // ignore
        }
        notifyChanged()
    }

    private fun readAll(): List<ChatMessage> {
        val file = chatFile()
        if (!file.exists()) return emptyList()
        val result = ArrayList<ChatMessage>()
        try {
            file.forEachLine { line ->
                if (line.isNotBlank()) {
                    try {
                        result.add(ChatMessage.fromJson(JSONObject(line)))
                    } catch (e: Exception) {
                        // 跳过损坏行
                    }
                }
            }
        } catch (e: Exception) {
            // 返回已读到的部分
        }
        return result
    }

    private fun writeAll(messages: List<ChatMessage>) {
        try {
            val kept = messages.takeLast(MAX_MESSAGES_KEPT)
            val text = kept.joinToString("\n") { it.toJson().toString() }
            chatFile().writeText(if (text.isEmpty()) "" else text + "\n")
        } catch (e: Exception) {
            // ignore，见 append 说明
        }
    }

    private fun trimIfNeeded() {
        val file = chatFile()
        if (!file.exists() || file.length() < 512 * 1024L) return
        writeAll(readAll())
    }
}
