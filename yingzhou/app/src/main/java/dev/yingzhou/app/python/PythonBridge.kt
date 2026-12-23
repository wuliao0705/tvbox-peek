package dev.yingzhou.app.python

import android.content.Context
import com.chaquo.python.PyObject
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Chaquopy 桥接：Kotlin ⇄ Python 的唯一通道。
 *
 * 契约（与 app/src/main/python/yingzhou/bridge.py 对应）：
 *   入参 method: String，argsJson: String(JSON object)
 *   返回 {"ok":true,"data":...} 或 {"ok":false,"error":{"code","message","detail"}}
 *
 * 线程模型：Chaquopy 调用是同步阻塞的，所有调用都切到 Dispatchers.IO；
 * 解释器启动与首次 import 也在这里懒加载，失败信息原样抛给 UI（不假装成功）。
 */
class PythonBridge(private val context: Context) {

    private val startMutex = Mutex()

    @Volatile private var gateway: dev.yingzhou.app.gateway.MediaGateway? = null
    @Volatile var gatewayError: String? = null
        private set

    /**
     * 网关懒建 + 后台预热：绑回环 socket、起 accept 线程不在冷启动主线程做。
     * AppGraph.init 只派发预热；真正用到时 ensureGateway 同步兜底，
     * 调用方都在 IO 线程，语义与此前启动即建一致，不会出现 proxy:// 裸奔。
     */
    @Synchronized
    fun configureGateway(context: Context) {
        if (gateway != null) return
        try {
            gateway = dev.yingzhou.app.gateway.MediaGateway(this)
            gatewayError = null
        } catch (e: Exception) {
            gatewayError = "本机媒体服务启动失败：${e.message}"
        }
    }

    fun prewarmGateway() {
        if (gateway != null) return
        Thread({
            // 2026-12-23 路4 启动瘦身：网关只服务 py/jar 源播放代理，
            // 首帧用不到；延后到首帧之后再绑 socket/起线程，不与冷
            // 启动首屏数据与海报抢 CPU/IO。延后期内真用到网关时
            // ensureGateway 在调用方 IO 线程同步兜底建，语义不变。
            runCatching { Thread.sleep(GATEWAY_PREWARM_DELAY_MS) }
            configureGateway(context)
        }, "yingzhou-gateway-prewarm").apply {
            isDaemon = true
            start()
        }
    }

    private fun ensureGateway(): dev.yingzhou.app.gateway.MediaGateway? {
        gateway?.let { return it }
        configureGateway(context)
        return gateway
    }

    fun normalizeProxyUrl(url: String, sourceKey: String): String =
        ensureGateway()?.normalize(url, sourceKey) ?: url

    fun relayUrl(url: String, headers: Map<String, String> = emptyMap(), format: String = ""): String =
        ensureGateway()?.relay(url, headers, format) ?: url

    /** fm.res：/webResource 回环地址，headers 服务端绑定；网关起不来回退原地址不假装。 */
    fun webResourceUrl(url: String, headers: Map<String, String> = emptyMap(), format: String = ""): String =
        runCatching { ensureGateway()?.webResource(url, headers, format) }.getOrNull() ?: url

    val gatewayPort: Int get() = ensureGateway()?.port ?: 0

    companion object {
        /** 网关预热延后时长（首帧之后）；单测锁定防回退到冷启动即建。 */
        const val GATEWAY_PREWARM_DELAY_MS = 2_500L

        fun sourceKey(path: String): String = java.security.MessageDigest.getInstance("SHA-256")
            .digest(java.io.File(path).canonicalPath.toByteArray())
            .take(16).joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    @Volatile
    private var bridgeModule: PyObject? = null

    @Volatile
    var startupError: String? = null
        private set

    @Volatile
    var pythonVersion: String? = null
        private set

    private suspend fun module(): PyObject {
        startMutex.withLock {
            bridgeModule?.let { return it }
            startupError?.let { throw PythonUnavailableException(it) }
            return withContext(Dispatchers.IO) {
                try {
                    if (!Python.isStarted()) {
                        Python.start(AndroidPlatform(context))
                    }
                    val mod = Python.getInstance().getModule("yingzhou.bridge")
                    bridgeModule = mod
                    mod
                } catch (t: Throwable) {
                    val msg = "Python 解释器启动失败：${t.javaClass.simpleName}: ${t.message}"
                    startupError = msg
                    throw PythonUnavailableException(msg)
                }
            }
        }
    }

    /**
     * 调用 Python 方法。返回 data 部分（JSONObject / JSONArray / String / 数字）。
     * 业务错误转成 PythonCallException，携带 code/message/detail。
     */
    suspend fun call(method: String, args: Map<String, Any?> = emptyMap()): JSONObject {
        val start = android.os.SystemClock.elapsedRealtime()
        val name = (args["path"] as? String)?.substringAfterLast('/').orEmpty()
        try {
            val data = callInternal(method, args)
            dev.yingzhou.app.diagnostics.AppLog.record("源调用", "Python · $method", detail = name,
                elapsedMs = android.os.SystemClock.elapsedRealtime() - start)
            return data
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) {
            val code = (e as? PythonCallException)?.code ?: e.javaClass.simpleName
            dev.yingzhou.app.diagnostics.AppLog.record("源调用", "Python · $method 失败", "ERROR", detail = "$name · $code",
                elapsedMs = android.os.SystemClock.elapsedRealtime() - start)
            throw e
        }
    }

    private suspend fun callInternal(method: String, args: Map<String, Any?>): JSONObject {
        val payload = JSONObject()
        args.forEach { (k, v) ->
            when (v) {
                null -> payload.put(k, JSONObject.NULL)
                is String, is Number, is Boolean -> payload.put(k, v)
                is Map<*, *> -> payload.put(k, JSONObject(v as Map<*, *>))
                is Collection<*> -> payload.put(k, org.json.JSONArray(v))
                else -> payload.put(k, v.toString())
            }
        }
        if (gatewayPort > 0) payload.put("proxyPort", gatewayPort)
        val sourcePath = args["path"] as? String
        if (sourcePath != null && !args.containsKey("sourceKey")) payload.put("sourceKey", sourceKey(sourcePath))
        val raw = rawCall(method, payload.toString())
        val envelope = try {
            JSONObject(raw)
        } catch (e: Exception) {
            throw PythonCallException("internal", "Python 返回不是合法 JSON", raw.take(500))
        }
        if (!envelope.optBoolean("ok", false)) {
            val err = envelope.optJSONObject("error")
            throw PythonCallException(
                code = err?.optString("code") ?: "internal",
                message = err?.optString("message")?.takeIf { it.isNotBlank() }
                    ?: "Python 调用失败",
                detail = err?.optString("detail") ?: "",
            )
        }
        // data 可能是 object / array / 标量；统一包成 {"value": ...} 让上层好取
        val data = envelope.opt("data")
        return if (data is JSONObject) data else JSONObject().put("value", data)
    }

    private suspend fun rawCall(method: String, argsJson: String): String {
        val mod = module()
        return withContext(Dispatchers.IO) {
            try {
                mod.callAttr("dispatch", method, argsJson).toString()
            } catch (t: Throwable) {
                throw PythonCallException(
                    "internal",
                    "Python 调用 $method 异常：${t.javaClass.simpleName}",
                    t.message ?: "",
                )
            }
        }
    }

    /** 启动并探测版本，用于「Python 状态」展示。 */
    suspend fun probe(): String = withContext(Dispatchers.IO) {
        val data = call("ping")
        val version = data.optString("python", "")
        pythonVersion = version
        version
    }

    /** 是否已成功启动过（不触发启动）。 */
    val isReady: Boolean get() = bridgeModule != null
}

class PythonUnavailableException(message: String) : Exception(message)

class PythonCallException(
    val code: String,
    message: String,
    val detail: String = "",
) : Exception(message)
