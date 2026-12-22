package dev.yingzhou.app.music

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import dev.yingzhou.app.plugin.PluginRuntime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import java.security.MessageDigest

// 作者：无聊
// 音乐 JS 引擎：隐藏 WebView（V8）跑 MusicFree 插件 / 洛雪 LX 音源脚本，
// Rhino 不支持 async/await，故不用 Rhino。垫片在 assets/music/music-shim.js。
// HTTP 经原生 OkHttp 桥（只公网、限 4MiB），crypto 经原生同步桥。
// WebView 只能主线程操作；调用结果经 JavascriptInterface 回协程，带超时。

class MusicJsEngine(context: Context) {
    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val loadMutex = Mutex()
    private val pending = ConcurrentHashMap<String, CompletableDeferred<Result<String>>>()
    private val seq = AtomicLong(0)
    private val loaded = ConcurrentHashMap<String, String>() // pluginId -> script hash
    // 洛雪运行时能力（inited sources）：load 时抓一份，异步 inited 的
    // 脚本在取链前再查一次刷新（lxSources）。
    private val lxCaps = ConcurrentHashMap<String, Map<String, LxSourceCapability>>()
    @Volatile private var webView: WebView? = null
    @Volatile private var ready: CompletableDeferred<Unit>? = null
    // 音源脚本不可信：HTTP 桥线程与 crypto 输入都必须封顶，
    // 否则脚本可无限起线程/喂超大 base64 把进程拖到 OOM。
    private val httpSlots = java.util.concurrent.Semaphore(8)

    private val http = dev.yingzhou.app.net.SharedHttp.builder()
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true).followSslRedirects(true).build()

    private inner class Bridge {
        @JavascriptInterface
        fun log(message: String) {
            android.util.Log.i("MusicPlugin", message.take(500))
        }

        @JavascriptInterface
        fun result(callId: String, ok: Boolean, payload: String) {
            pending.remove(callId)?.complete(
                if (ok) Result.success(payload)
                else Result.failure(IllegalStateException(payload.ifBlank { "音源调用失败" })),
            )
        }

        @JavascriptInterface
        fun crypto(op: String, dataB64: String, keyB64: String, ivB64: String, mode: String): String =
            runCatching {
                require(dataB64.length <= 8 * 1024 * 1024 && keyB64.length <= 4096 && ivB64.length <= 4096) {
                    "crypto 输入过大"
                }
                val data = Base64.decode(dataB64, Base64.DEFAULT)
                val key = if (keyB64.isBlank()) null else Base64.decode(keyB64, Base64.DEFAULT)
                val iv = if (ivB64.isBlank()) null else Base64.decode(ivB64, Base64.DEFAULT)
                val out = when (op) {
                    "md5" -> MessageDigest.getInstance("MD5").digest(data)
                    "sha1" -> MessageDigest.getInstance("SHA-1").digest(data)
                    "sha256" -> MessageDigest.getInstance("SHA-256").digest(data)
                    "hmac256", "hmac1" -> {
                        val algo = if (op == "hmac256") "HmacSHA256" else "HmacSHA1"
                        Mac.getInstance(algo).apply {
                            init(SecretKeySpec(key ?: ByteArray(0), algo))
                        }.doFinal(data)
                    }
                    "aes-enc", "aes-dec" -> {
                        val parts = mode.split('/')
                        val cipherMode = parts.getOrElse(0) { "CBC" }.uppercase()
                        val pad = parts.getOrElse(1) { "Pkcs7" }
                        val padding = when (pad) {
                            "NoPadding", "ZeroPadding" -> "NoPadding"
                            else -> "PKCS5Padding"
                        }
                        val cipher = Cipher.getInstance("AES/$cipherMode/$padding")
                        val keySpec = SecretKeySpec(key ?: ByteArray(0), "AES")
                        val encrypt = op == "aes-enc"
                        var input = data
                        if (encrypt && pad == "ZeroPadding") {
                            val rem = input.size % 16
                            if (rem != 0) input = input + ByteArray(16 - rem)
                        }
                        if (cipherMode == "ECB") {
                            cipher.init(if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE, keySpec)
                        } else {
                            cipher.init(
                                if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE,
                                keySpec, IvParameterSpec(iv ?: ByteArray(16)),
                            )
                        }
                        var result = cipher.doFinal(input)
                        if (!encrypt && pad == "ZeroPadding") {
                            result = result.dropLastWhile { it == 0.toByte() }.toByteArray()
                        }
                        result
                    }
                    "rsa-enc" -> {
                        // 洛雪 utils.crypto.rsaEncrypt：key 可能是 PEM 文本或 DER。
                        val keyText = String(key ?: ByteArray(0), Charsets.UTF_8)
                        val der = if (keyText.contains("BEGIN")) {
                            Base64.decode(
                                keyText.replace(Regex("-----[^-]+-----"), "")
                                    .replace(Regex("\\s"), ""), Base64.DEFAULT)
                        } else key ?: ByteArray(0)
                        val publicKey = java.security.KeyFactory.getInstance("RSA")
                            .generatePublic(java.security.spec.X509EncodedKeySpec(der))
                        Cipher.getInstance("RSA/ECB/PKCS1Padding").apply {
                            init(Cipher.ENCRYPT_MODE, publicKey)
                        }.doFinal(data)
                    }
                    else -> error("未知 crypto 操作 $op")
                }
                Base64.encodeToString(out, Base64.NO_WRAP)
            }.getOrElse { "ERR:${it.message ?: it.javaClass.simpleName}" }

        @JavascriptInterface
        fun http(id: String, method: String, url: String, headersJson: String,
                 body: String, responseType: String) {
            if (!httpSlots.tryAcquire()) {
                val js = "window.__yz_http_done(${JSONObject.quote(id)},0,\"{} \",\"\"," +
                    "${JSONObject.quote("音源并发请求过多")})"
                main.post { webView?.evaluateJavascript(js, null) }
                return
            }
            Thread {
                var status = 0
                var headersOut = "{}"
                var bodyB64 = ""
                var error = ""
                try {
                    require(PluginRuntime.isPublicHttpUrl(url)) { "音源只能访问公网 http/https 地址" }
                    val builder = Request.Builder().url(url)
                        .header("User-Agent",
                            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
                                "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36")
                    val headers = runCatching { JSONObject(headersJson) }.getOrNull()
                    var hasContentType = false
                    headers?.keys()?.forEach { key ->
                        if (key.lowercase() !in setOf("host", "content-length")) {
                            if (key.lowercase() == "content-type") hasContentType = true
                            runCatching { builder.header(key, headers.optString(key).take(2048)) }
                        }
                    }
                    require(body.length <= 1024 * 1024) { "音源请求体过大" }
                    val upper = method.uppercase()
                    if (upper in setOf("POST", "PUT", "PATCH")) {
                        val mediaType = if (hasContentType) null
                        else "application/x-www-form-urlencoded".toMediaTypeOrNull()
                        builder.method(upper, body.toRequestBody(mediaType))
                    } else {
                        builder.method(upper, null)
                    }
                    http.newCall(builder.build()).execute().use { response ->
                        status = response.code
                        val headerObj = JSONObject()
                        response.headers.forEach { (k, v) ->
                            headerObj.put(k.lowercase(), v)
                        }
                        headersOut = headerObj.toString()
                        val bytes = response.body?.byteStream()?.use { input ->
                            val out = java.io.ByteArrayOutputStream()
                            val block = ByteArray(16384)
                            while (true) {
                                val n = input.read(block); if (n < 0) break
                                require(out.size() + n <= MAX_HTTP_BYTES) { "音源响应超过 4 MiB" }
                                out.write(block, 0, n)
                            }
                            out.toByteArray()
                        } ?: ByteArray(0)
                        bodyB64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                    }
                } catch (e: Exception) {
                    error = e.message ?: e.javaClass.simpleName
                }
                val js = "window.__yz_http_done(${JSONObject.quote(id)},$status," +
                    "${JSONObject.quote(headersOut)},${JSONObject.quote(bodyB64)}," +
                    "${JSONObject.quote(error)})"
                try { main.post { webView?.evaluateJavascript(js, null) } }
                finally { httpSlots.release() }
            }.apply { isDaemon = true; name = "music-http" }.start()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun ensureReady() {
        // 已有 WebView 但初始化 deferred 永不完成（渲染进程死/页面错误）时，
        // 无超时 await 会让所有音乐调用永久挂死；超时后重置引擎下次重建。
        if (webView != null) {
            try { withTimeout(15_000) { ready?.await() }; return }
            catch (e: Exception) { resetEngine("音乐引擎初始化超时"); throw e }
        }
        loadMutex.withLock {
            if (webView != null) { withTimeout(15_000) { ready?.await() }; return }
            val deferred = CompletableDeferred<Unit>()
            ready = deferred
            val shim = withContext(Dispatchers.IO) {
                // 22轮新扫：assets 流用完即关。
                appContext.assets.open("music/music-shim.js")
                    .bufferedReader().use { it.readText() }
            }
            withContext(Dispatchers.Main) {
                val view = WebView(appContext)
                view.settings.javaScriptEnabled = true
                view.settings.domStorageEnabled = false
                view.settings.allowFileAccess = false
                view.settings.allowContentAccess = false
                view.addJavascriptInterface(Bridge(), "YzNative")
                view.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(v: WebView, url: String) {
                        v.evaluateJavascript(shim) { deferred.complete(Unit) }
                    }
                    override fun onReceivedError(
                        v: WebView, request: android.webkit.WebResourceRequest,
                        error: android.webkit.WebResourceError,
                    ) {
                        if (request.isForMainFrame) {
                            deferred.completeExceptionally(
                                IllegalStateException("音乐引擎页面加载失败"))
                        }
                    }
                    override fun onRenderProcessGone(
                        v: WebView, detail: android.webkit.RenderProcessGoneDetail,
                    ): Boolean {
                        // 不处理时系统会杀掉整个 App 进程；重置后下次调用重建引擎。
                        deferred.completeExceptionally(
                            IllegalStateException("音乐引擎渲染进程已退出"))
                        resetEngine("音乐引擎渲染进程已退出")
                        return true
                    }
                }
                webView = view
                view.loadDataWithBaseURL("https://music.yingzhou.local/", "<html></html>",
                    "text/html", "utf-8", null)
            }
            try {
                withTimeout(15_000) { deferred.await() }
            } catch (e: Exception) {
                resetEngine("音乐引擎初始化失败")
                throw e
            }
        }
    }

    /** 销毁并清空引擎状态，唤醒所有等待者；下次调用重新创建 WebView。 */
    private fun resetEngine(reason: String) {
        val view = webView
        webView = null
        ready?.completeExceptionally(IllegalStateException(reason))
        ready = null
        loaded.clear()
        lxCaps.clear()
        pending.values.forEach {
            it.complete(Result.failure(IllegalStateException(reason)))
        }
        pending.clear()
        if (view != null) main.post { runCatching { view.destroy() } }
    }

    private suspend fun eval(js: String): String {
        ensureReady()
        return withContext(Dispatchers.Main) {
            val deferred = CompletableDeferred<String>()
            webView?.evaluateJavascript(js) { value -> deferred.complete(value ?: "null") }
                ?: deferred.completeExceptionally(IllegalStateException("音乐引擎未就绪"))
            withTimeout(20_000) { deferred.await() }
        }
    }

    /** 加载（或重载）插件脚本；脚本未变则跳过。返回垫片的 JSON 说明。 */
    suspend fun loadPlugin(plugin: ImportedPlugin, script: String, userVariablesJson: String): String {
        val hash = script.hashCode().toString() + ":" + userVariablesJson.hashCode()
        if (loaded[plugin.id] == hash) return """{"ok":true,"cached":true}"""
        val js = "window.__yz_load_plugin(${JSONObject.quote(plugin.id)}," +
            "${JSONObject.quote(plugin.meta.kind.name)},${JSONObject.quote(script)}," +
            "${JSONObject.quote(userVariablesJson)})"
        val raw = eval(js)
        // evaluateJavascript 返回 JSON 编码的字符串或 null（抛错时）
        val text = runCatching { org.json.JSONTokener(raw).nextValue() as? String }.getOrNull()
            ?: throw IllegalStateException("音源 ${plugin.meta.name} 加载失败（脚本执行出错）")
        loaded[plugin.id] = hash
        if (plugin.meta.kind == MusicPluginKind.LX_SCRIPT) {
            lxCaps[plugin.id] = LxProtocol.parseInitedSources(text)
        }
        return text
    }

    /** 已缓存的洛雪能力（未加载/未知为空表）。 */
    fun cachedLxCaps(pluginId: String): Map<String, LxSourceCapability> =
        lxCaps[pluginId].orEmpty()

    /**
     * 刷新洛雪运行时能力：异步 inited（先拉远程配置再 send）的脚本
     * load 时 sources 为空，取链前查一次垫片里的最新值。
     */
    suspend fun refreshLxCaps(pluginId: String): Map<String, LxSourceCapability> {
        val cached = cachedLxCaps(pluginId)
        if (cached.isNotEmpty()) return cached
        val raw = runCatching {
            eval("window.__yz_lx_sources(${JSONObject.quote(pluginId)})")
        }.getOrNull() ?: return cached
        val text = runCatching {
            org.json.JSONTokener(raw).nextValue() as? String
        }.getOrNull() ?: return cached
        val caps = LxProtocol.parseInitedSources(text)
        if (caps.isNotEmpty()) lxCaps[pluginId] = caps
        return caps
    }

    fun unloadPlugin(pluginId: String) {
        loaded.remove(pluginId)
        lxCaps.remove(pluginId)
        main.post {
            webView?.evaluateJavascript(
                "window.__yz_unload_plugin(${JSONObject.quote(pluginId)})", null)
        }
    }

    /**
     * 调用插件函数，argsJson 为 JSON 数组字符串，返回结果 JSON 字符串。
     * LX 脚本 fnName 固定 "request"，args[0]={source,action,info}。
     */
    suspend fun call(pluginId: String, fnName: String, argsJson: String,
                     timeoutMs: Long = 30_000): String {
        ensureReady()
        val callId = "c${seq.incrementAndGet()}"
        val deferred = CompletableDeferred<Result<String>>()
        pending[callId] = deferred
        val js = "window.__yz_call(${JSONObject.quote(callId)},${JSONObject.quote(pluginId)}," +
            "${JSONObject.quote(fnName)},${JSONObject.quote(argsJson)})"
        withContext(Dispatchers.Main) { webView?.evaluateJavascript(js, null) }
        return try {
            withTimeout(timeoutMs) { deferred.await() }.getOrThrow()
        } finally {
            pending.remove(callId)
        }
    }

    fun destroy() {
        // 先唤醒等待者再销毁，避免调用方只能等满 30 秒超时。
        resetEngine("音乐引擎已关闭")
    }

    private companion object { const val MAX_HTTP_BYTES = 4 * 1024 * 1024 }
}
