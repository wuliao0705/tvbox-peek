package io.nekohasekai.sagernet.assistant

import android.os.Build
import io.nekohasekai.sagernet.SagerNet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.math.min
import kotlin.random.Random

/**
 * 澄流助手通道：与助手后端的长连接 + App 侧 HTTP 接口。
 *
 * 协议对齐 chengliu-push（DESIGN.md / src/server.mjs / src/client.mjs）：
 * - 配对：POST /pair/redeem {code, deviceName} -> {deviceId, deviceToken}
 * - 下行：WS /ws?cursor=<已确认最大seq>，Authorization: Bearer <deviceToken>；
 *   每条 {msgId, seq, type, payload, createdAt}，type ∈ nodes.push|command|chat.reply|chat.task；
 *   App 按 msgId 去重、回 {type:"ack",msgId}、推进 cursor，执行回执 WS {type:"receipt",receipt}
 *   + POST /app/receipt 双发。
 * - 上行：POST /app/chat {clientMsgId, text}（离线进 outbox、上线补发、服务端按 clientMsgId 去重）、
 *   POST /app/task/confirm {taskId, approve}、POST /app/assistant/revoke、
 *   POST /app/nodes/sync {userAuthorized, nodes}、POST /app/speed {network, results}、
 *   POST /app/token/rotate。
 *
 * nodes.push / command 的实际执行交给同包 CommandDispatcher（另一条线实现）：
 * object CommandDispatcher { suspend fun handle(type: String, payload: JSONObject): JSONObject }
 * 其返回 JSONObject 会并入回执（建议含 ok:Boolean 及 imported/commandId/detail 等字段）。
 */
object AssistantLink {

    enum class ConnectionState { UNPAIRED, DISCONNECTED, CONNECTING, CONNECTED, RECONNECTING }

    /** UI 监听连接状态变化（回调线程不保证，UI 自行切主线程或用 runOnUiThread）。 */
    interface StateListener {
        fun onConnectionStateChanged(state: ConnectionState)
    }

    /**
     * 操作结果。[ok] 是否成功；[queued] 仅聊天发送用：已进离线 outbox 待补发；
     * [body] 服务端响应 JSON（如测速回传的 ranking/nextPush）；[error] 机器可读错误码。
     */
    data class OpResult(
        val ok: Boolean,
        val error: String? = null,
        val body: JSONObject? = null,
        val queued: Boolean = false
    )

    private const val OUTBOX_FILE = "assistant-outbox.jsonl"
    private const val PING_INTERVAL_SEC = 25L
    private const val RECONNECT_BASE_MS = 2_000L
    private const val RECONNECT_MAX_MS = 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val downlinkMutex = Mutex()
    private val outboxLock = Any()
    private val stateListeners = CopyOnWriteArrayList<StateListener>()

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val wsClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS) // 长连接靠 ping 保活
        .pingInterval(PING_INTERVAL_SEC, TimeUnit.SECONDS)
        .build()

    @Volatile
    var connectionState: ConnectionState = ConnectionState.DISCONNECTED
        private set

    @Volatile
    private var webSocket: WebSocket? = null

    @Volatile
    private var manualDisconnect = false

    /** 服务端拒绝 token（401/403）后停止自动重连，避免无效重试刷服务端。 */
    @Volatile
    private var authFailed = false

    @Volatile
    private var reconnectAttempt = 0

    private var reconnectJob: Job? = null

    fun addStateListener(listener: StateListener) {
        if (!stateListeners.contains(listener)) stateListeners.add(listener)
    }

    fun removeStateListener(listener: StateListener) {
        stateListeners.remove(listener)
    }

    private fun setState(state: ConnectionState) {
        if (connectionState == state) return
        connectionState = state
        for (listener in stateListeners) {
            try {
                listener.onConnectionStateChanged(state)
            } catch (e: Exception) {
                // 监听器异常不影响通道
            }
        }
    }

    // ------------------------------------------------------------------ 连接管理

    /** 已配对才连接；重复调用无副作用。未配对时状态置 UNPAIRED。 */
    @Synchronized
    fun connect() {
        if (!AssistantStore.paired) {
            setState(ConnectionState.UNPAIRED)
            return
        }
        if (connectionState == ConnectionState.CONNECTED ||
            connectionState == ConnectionState.CONNECTING
        ) return
        manualDisconnect = false
        authFailed = false
        reconnectJob?.cancel()
        openWebSocket()
    }

    /** 主动断开（不自动重连）。撤销权限与服务停止时调用。 */
    @Synchronized
    fun disconnect() {
        manualDisconnect = true
        reconnectJob?.cancel()
        reconnectJob = null
        webSocket?.close(1000, "client disconnect")
        webSocket = null
        setState(
            if (AssistantStore.paired) ConnectionState.DISCONNECTED
            else ConnectionState.UNPAIRED
        )
    }

    private fun openWebSocket() {
        val token = AssistantStore.deviceToken()
        if (token == null) {
            setState(ConnectionState.UNPAIRED)
            return
        }
        val base = AssistantStore.serverUrl.trimEnd('/')
        val wsBase = when {
            base.startsWith("https://") -> "wss://" + base.removePrefix("https://")
            base.startsWith("http://") -> "ws://" + base.removePrefix("http://")
            else -> {
                AssistantLog.append("connect", "serverUrl 未配置或不合法", "failed")
                setState(ConnectionState.DISCONNECTED)
                return
            }
        }
        val url = "$wsBase/ws?cursor=${AssistantStore.cursor}"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .build()
        setState(
            if (reconnectAttempt > 0) ConnectionState.RECONNECTING
            else ConnectionState.CONNECTING
        )
        webSocket = wsClient.newWebSocket(request, listener)
    }

    @Synchronized
    private fun scheduleReconnect() {
        if (manualDisconnect || authFailed || !AssistantStore.paired) {
            setState(
                if (AssistantStore.paired) ConnectionState.DISCONNECTED
                else ConnectionState.UNPAIRED
            )
            return
        }
        reconnectAttempt++
        val backoff = min(
            RECONNECT_BASE_MS shl min(reconnectAttempt - 1, 5),
            RECONNECT_MAX_MS
        ) + Random.nextLong(0, 1000)
        setState(ConnectionState.RECONNECTING)
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(backoff)
            synchronized(this@AssistantLink) {
                if (!manualDisconnect && !authFailed && AssistantStore.paired &&
                    connectionState != ConnectionState.CONNECTED &&
                    connectionState != ConnectionState.CONNECTING
                ) {
                    openWebSocket()
                }
            }
        }
    }

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            if (this@AssistantLink.webSocket !== webSocket) return
            reconnectAttempt = 0
            setState(ConnectionState.CONNECTED)
            AssistantLog.append("connect", "助手通道已连接", "ok")
            scope.launch { flushOutbox() }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            // 串行处理下行，保证 seq 顺序与 cursor 推进一致
            scope.launch {
                downlinkMutex.withLock { handleDownlink(text) }
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            if (this@AssistantLink.webSocket !== webSocket) return
            this@AssistantLink.webSocket = null
            scheduleReconnect()
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            if (this@AssistantLink.webSocket !== webSocket) return
            this@AssistantLink.webSocket = null
            val code = response?.code
            if (code == 401 || code == 403) {
                // token 被吊销/失效：停重试，等用户重新配对或手动 connect()
                authFailed = true
                AssistantLog.append("connect", "服务端拒绝 device token (HTTP $code)", "auth_failed")
                setState(ConnectionState.DISCONNECTED)
                return
            }
            scheduleReconnect()
        }
    }

    // ------------------------------------------------------------------ 下行处理

    private suspend fun handleDownlink(text: String) {
        val msg = try {
            JSONObject(text)
        } catch (e: Exception) {
            AssistantLog.append("downlink", "无法解析的下行消息", "dropped")
            return
        }
        val msgId = msg.optString("msgId")
        val seq = msg.optLong("seq", 0L)
        val type = msg.optString("type")
        val payload = msg.optJSONObject("payload") ?: JSONObject()
        if (msgId.isEmpty() || type.isEmpty()) {
            AssistantLog.append("downlink", "下行消息缺 msgId/type", "dropped")
            return
        }

        if (AssistantStore.isSeen(msgId)) {
            // ack 丢失导致的重发：只补 ack，不重复执行
            sendAck(msgId)
            advanceCursor(seq)
            return
        }

        var receipt: JSONObject? = null
        try {
            receipt = when (type) {
                "nodes.push", "command" -> {
                    val result = CommandDispatcher.handle(type, payload)
                    buildReceipt(type, msgId, payload, result)
                }
                "chat.reply" -> handleChatReply(payload)
                "chat.task" -> handleChatTask(payload)
                else -> {
                    AssistantLog.append("downlink", "未知下行类型 $type", "ignored")
                    JSONObject()
                        .put("kind", "unknown")
                        .put("msgId", msgId)
                        .put("type", type)
                        .put("ok", false)
                        .put("reason", "unknown_type")
                }
            }
        } catch (e: Exception) {
            // 执行异常也回执并 ack，避免毒消息堵住队列；助手收到失败回执可重发指令。
            // CommandDispatcher 对可预期失败应返回 {ok:false,...} 而不是抛异常。
            AssistantLog.append(type, "执行异常 ${e.javaClass.simpleName}", "failed")
            val failure = JSONObject()
                .put("kind", if (type == "nodes.push") "push" else "command")
                .put("msgId", msgId)
                .put("type", type)
                .put("ok", false)
                .put("reason", "exception:" + e.javaClass.simpleName)
            val commandId = payload.optString("commandId")
            if (commandId.isNotEmpty()) failure.put("commandId", commandId)
            receipt = failure
        }

        AssistantStore.markSeen(msgId)
        sendAck(msgId)
        advanceCursor(seq)
        if (receipt != null) sendReceipt(receipt)
    }

    private fun buildReceipt(
        type: String,
        msgId: String,
        payload: JSONObject,
        result: JSONObject
    ): JSONObject {
        val receipt = JSONObject()
            .put("kind", if (type == "nodes.push") "push" else "command")
            .put("msgId", msgId)
            .put("type", type)
            .put("ok", result.optBoolean("ok", true))
        val commandId = payload.optString("commandId")
        if (commandId.isNotEmpty()) receipt.put("commandId", commandId)
        // 并入执行结果（imported/detail/reason 等），不覆盖上面的基础字段
        val keys = result.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (!receipt.has(key)) receipt.put(key, result.opt(key))
        }
        val summary = if (type == "nodes.push") {
            val count = payload.optJSONArray("nodes")?.length() ?: 0
            "收到推送节点 $count 个"
        } else {
            "远程指令 ${payload.optString("type")}"
        }
        AssistantLog.append(
            type, summary,
            if (receipt.optBoolean("ok")) "ok" else "failed:" + receipt.optString("reason")
        )
        return receipt
    }

    private fun handleChatReply(payload: JSONObject): JSONObject {
        val chatId = payload.optString("chatId").ifEmpty { "chat_" + UUID.randomUUID() }
        ChatStore.append(
            ChatStore.ChatMessage(
                chatId = chatId,
                role = payload.optString("role", ChatStore.ROLE_ASSISTANT),
                kind = payload.optString("kind", ChatStore.KIND_TEXT),
                text = payload.optString("text"),
                taskId = payload.optString("taskId").takeIf { it.isNotEmpty() },
                status = ChatStore.STATUS_DELIVERED,
                ts = parseIsoTs(payload.optString("ts")),
                commandId = payload.optString("commandId").takeIf { it.isNotEmpty() }
            )
        )
        return JSONObject()
            .put("kind", "chat")
            .put("chatId", chatId)
            .put("ok", true)
    }

    private fun handleChatTask(payload: JSONObject): JSONObject {
        val taskId = payload.optString("taskId")
        val status = payload.optString("status", ChatStore.TASK_RECEIVED)
        val progress = ArrayList<String>()
        val progressArr = payload.optJSONArray("progress")
        if (progressArr != null) {
            for (i in 0 until progressArr.length()) {
                val item = progressArr.optJSONObject(i)
                val line = item?.optString("text") ?: progressArr.optString(i)
                if (line.isNotEmpty()) progress.add(line)
            }
        }
        val resultText = payload.optJSONObject("resultCard")?.optString("text").orEmpty()
        val requestText = payload.optString("requestText")
        val text = when {
            resultText.isNotEmpty() -> resultText
            requestText.isNotEmpty() -> requestText
            progress.isNotEmpty() -> progress.last()
            else -> ""
        }
        if (taskId.isNotEmpty()) {
            ChatStore.upsertTask(
                taskId = taskId,
                status = status,
                text = text,
                progress = progress,
                ts = parseIsoTs(payload.optString("updatedAt"))
            )
        }
        return JSONObject()
            .put("kind", "task")
            .put("taskId", taskId)
            .put("status", status)
            .put("ok", true)
    }

    private fun sendAck(msgId: String) {
        webSocket?.send(
            JSONObject().put("type", "ack").put("msgId", msgId).toString()
        )
    }

    private fun advanceCursor(seq: Long) {
        if (seq > AssistantStore.cursor) AssistantStore.cursor = seq
    }

    /** 回执双发：WS 即时 + POST /app/receipt 落服务端记录（与 client.mjs 一致）。 */
    private fun sendReceipt(receipt: JSONObject) {
        webSocket?.send(
            JSONObject().put("type", "receipt").put("receipt", receipt).toString()
        )
        scope.launch {
            postJson("/app/receipt", receipt, auth = true)
        }
    }

    // ------------------------------------------------------------------ 配对 / 撤销 / 轮换

    /** 输入一次性配对码完成配对，成功后保存凭据并自动连接。配对码不落盘不打日志。 */
    suspend fun pair(code: String, deviceName: String = Build.MODEL): OpResult {
        val body = JSONObject()
            .put("code", code.trim())
            .put("deviceName", deviceName)
        val result = postJson("/pair/redeem", body, auth = false)
        if (!result.ok) {
            AssistantLog.append("pair", "配对失败", result.error ?: "failed")
            return result
        }
        val deviceId = result.body?.optString("deviceId").orEmpty()
        val deviceToken = result.body?.optString("deviceToken").orEmpty()
        if (deviceId.isEmpty() || deviceToken.isEmpty()) {
            AssistantLog.append("pair", "配对响应缺 deviceId/deviceToken", "failed")
            return OpResult(false, "bad_pair_response")
        }
        return try {
            disconnect()
            AssistantStore.savePairing(deviceId, deviceToken)
            AssistantLog.append("pair", "配对成功 deviceId=$deviceId", "ok")
            connect()
            OpResult(true, body = JSONObject().put("deviceId", deviceId))
        } catch (e: Exception) {
            AssistantLog.append("pair", "保存凭据失败 ${e.javaClass.simpleName}", "failed")
            OpResult(false, "save_failed:" + e.javaClass.simpleName)
        }
    }

    /**
     * 一键撤销助手权限：先通知服务端（best effort），再本地清配对并断连。
     * 即使通知失败本地也立即生效；服务端旧 token 在通知成功前仍可能排队推送，
     * 但本机已无 token、不会再连接接收。
     */
    suspend fun revokeAssistant(): OpResult {
        var serverError: String? = null
        if (AssistantStore.paired) {
            val result = postJson("/app/assistant/revoke", JSONObject(), auth = true)
            if (!result.ok) serverError = result.error
        }
        disconnect()
        AssistantStore.revoke()
        setState(ConnectionState.UNPAIRED)
        AssistantLog.append(
            "revoke", "用户撤销助手权限",
            if (serverError == null) "ok" else "local_ok_server_failed:$serverError"
        )
        return OpResult(true, error = serverError)
    }

    /** 轮换 device token（旧 token 立即失效），不重置游标；成功后重连。 */
    suspend fun rotateToken(): OpResult {
        if (!AssistantStore.paired) return OpResult(false, "not_paired")
        val result = postJson("/app/token/rotate", JSONObject(), auth = true)
        if (!result.ok) return result
        val newToken = result.body?.optString("deviceToken").orEmpty()
        if (newToken.isEmpty()) return OpResult(false, "bad_rotate_response")
        AssistantStore.saveToken(newToken)
        AssistantLog.append("token", "device token 已轮换", "ok")
        disconnect()
        connect()
        return OpResult(true)
    }

    // ------------------------------------------------------------------ 聊天 / 任务

    /**
     * 在 App 内给助手提要求。消息先落本地聊天记录；在线直接 POST /app/chat，
     * 失败或离线进 outbox，上线（WS 连通）自动补发，服务端按 clientMsgId 去重。
     */
    suspend fun sendRequest(text: String): OpResult {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return OpResult(false, "empty_text")
        if (!AssistantStore.paired) return OpResult(false, "not_paired")
        val clientMsgId = "cmsg_" + UUID.randomUUID().toString().replace("-", "")
        ChatStore.appendUser(trimmed, clientMsgId, ChatStore.STATUS_QUEUED)
        val result = postJson(
            "/app/chat",
            JSONObject().put("clientMsgId", clientMsgId).put("text", trimmed),
            auth = true
        )
        return if (result.ok) {
            ChatStore.updateStatus(clientMsgId, ChatStore.STATUS_SENT)
            AssistantLog.append("chat", "提要求 ${trimmed.length} 字", "sent")
            OpResult(true, body = result.body)
        } else {
            enqueueOutbox(clientMsgId, trimmed)
            AssistantLog.append("chat", "提要求 ${trimmed.length} 字", "queued_offline")
            OpResult(false, error = result.error ?: "offline", queued = true)
        }
    }

    /** 任务 needs_confirmation 时用户在 App 内确认/取消。状态更新经 WS chat.task 回来。 */
    suspend fun confirmTask(taskId: String, approve: Boolean): OpResult {
        if (!AssistantStore.paired) return OpResult(false, "not_paired")
        val result = postJson(
            "/app/task/confirm",
            JSONObject().put("taskId", taskId).put("approve", approve),
            auth = true
        )
        AssistantLog.append(
            "task.confirm", "taskId=$taskId approve=$approve",
            if (result.ok) "ok" else "failed:" + (result.error ?: "")
        )
        return result
    }

    private fun outboxFile(): File = File(SagerNet.application.filesDir, OUTBOX_FILE)

    private fun enqueueOutbox(clientMsgId: String, text: String) {
        synchronized(outboxLock) {
            try {
                val line = JSONObject()
                    .put("clientMsgId", clientMsgId)
                    .put("text", text)
                    .put("ts", System.currentTimeMillis())
                    .toString()
                outboxFile().appendText(line + "\n")
            } catch (e: Exception) {
                AssistantLog.append("chat", "outbox 写入失败", "failed")
            }
        }
    }

    private fun readOutbox(): List<JSONObject> = synchronized(outboxLock) {
        val file = outboxFile()
        if (!file.exists()) {
            emptyList()
        } else {
            file.readLines()
                .filter { it.isNotBlank() }
                .mapNotNull {
                    try {
                        JSONObject(it)
                    } catch (e: Exception) {
                        null
                    }
                }
        }
    }

    /** 补发离线消息；成功的移除，失败的保留等下次上线。返回成功条数。 */
    suspend fun flushOutbox(): Int {
        if (!AssistantStore.paired) return 0
        val pending = readOutbox()
        if (pending.isEmpty()) return 0
        var sent = 0
        val remaining = ArrayList<JSONObject>()
        for (item in pending) {
            val clientMsgId = item.optString("clientMsgId")
            val result = postJson(
                "/app/chat",
                JSONObject()
                    .put("clientMsgId", clientMsgId)
                    .put("text", item.optString("text")),
                auth = true
            )
            if (result.ok) {
                sent++
                if (clientMsgId.isNotEmpty()) {
                    ChatStore.updateStatus(clientMsgId, ChatStore.STATUS_SENT)
                }
            } else {
                remaining.add(item)
            }
        }
        synchronized(outboxLock) {
            try {
                val file = outboxFile()
                if (remaining.isEmpty()) {
                    file.delete()
                } else {
                    file.writeText(remaining.joinToString("\n") { it.toString() } + "\n")
                }
            } catch (e: Exception) {
                // 文件保留原样，下次补发靠 clientMsgId 去重，不会重复建任务
            }
        }
        if (sent > 0) AssistantLog.append("chat", "离线消息补发 $sent 条", "ok")
        return sent
    }

    // ------------------------------------------------------------------ 同步 / 测速回传

    /**
     * 同步用户自导入节点（仅当设置页开启 syncUserNodes）。
     * [nodes] 每项须含 id/protocol/country/name/group/configHash，
     * 配置明文不得上行：用 AssistantStore.encryptToBase64(config) 生成 configEnc，
     * configHash = sha256Hex("$protocol|${config.trim()}")（与服务端去重口径一致）。
     */
    suspend fun syncUserNodes(nodes: JSONArray): OpResult {
        if (!AssistantStore.paired) return OpResult(false, "not_paired")
        if (!AssistantStore.syncUserNodes) return OpResult(false, "sync_disabled")
        val body = JSONObject()
            .put("userAuthorized", true)
            .put("nodes", nodes)
        val result = postJson("/app/nodes/sync", body, auth = true)
        AssistantLog.append(
            "nodes.sync", "同步自导入节点 ${nodes.length()} 个（密文）",
            if (result.ok) "ok" else "failed:" + (result.error ?: "")
        )
        return result
    }

    /**
     * 测速结果回传：[network] = {type:"wifi"|"mobile", carrierHash:"<哈希，勿传明文 SSID/运营商>"}，
     * [results] 每项 {nodeId, success, latencyMs, jitterMs, lossPct, bandwidthMbps, ts}。
     * 响应 body 含 networkKey/ranking/nextPush。
     */
    suspend fun reportSpeed(network: JSONObject, results: JSONArray): OpResult {
        if (!AssistantStore.paired) return OpResult(false, "not_paired")
        val body = JSONObject()
            .put("network", network)
            .put("results", results)
        return postJson("/app/speed", body, auth = true)
    }

    /** configHash 等场景用的 SHA-256 hex。 */
    fun sha256Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    // ------------------------------------------------------------------ HTTP 基础

    private suspend fun postJson(path: String, body: JSONObject, auth: Boolean): OpResult =
        withContext(Dispatchers.IO) {
            val base = AssistantStore.serverUrl.trimEnd('/')
            if (!base.startsWith("http://") && !base.startsWith("https://")) {
                return@withContext OpResult(false, "server_url_not_configured")
            }
            val builder = Request.Builder()
                .url(base + path)
                .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
            if (auth) {
                val token = AssistantStore.deviceToken()
                    ?: return@withContext OpResult(false, "not_paired")
                builder.header("Authorization", "Bearer $token")
            }
            try {
                httpClient.newCall(builder.build()).execute().use { response ->
                    val text = response.body?.string().orEmpty()
                    val json = try {
                        if (text.isBlank()) JSONObject() else JSONObject(text)
                    } catch (e: Exception) {
                        JSONObject()
                    }
                    if (response.isSuccessful) {
                        OpResult(true, body = json)
                    } else {
                        OpResult(
                            false,
                            error = json.optString("error")
                                .ifEmpty { "http_" + response.code },
                            body = json
                        )
                    }
                }
            } catch (e: Exception) {
                OpResult(false, error = "network:" + e.javaClass.simpleName)
            }
        }

    /** 服务端 ISO8601 时间（如 2026-12-21T03:27:03.123Z）转毫秒；解析失败用当前时间。 */
    private fun parseIsoTs(value: String): Long {
        if (value.isEmpty()) return System.currentTimeMillis()
        val patterns = arrayOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'"
        )
        for (pattern in patterns) {
            try {
                val format = SimpleDateFormat(pattern, Locale.US)
                format.timeZone = TimeZone.getTimeZone("UTC")
                return format.parse(value)?.time ?: continue
            } catch (e: Exception) {
                // 试下一个格式
            }
        }
        return System.currentTimeMillis()
    }

    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
}
