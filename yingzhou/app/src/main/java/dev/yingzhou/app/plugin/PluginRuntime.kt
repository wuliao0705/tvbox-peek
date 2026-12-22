package dev.yingzhou.app.plugin

import okhttp3.Request
import org.json.JSONObject
import org.mozilla.javascript.Context
import org.mozilla.javascript.ContextFactory
import org.mozilla.javascript.Function
import org.mozilla.javascript.ScriptableObject
import java.net.InetAddress
import java.net.URI
import java.util.concurrent.TimeUnit

// 作者：无聊
// 插件沙箱运行时：Rhino fresh scope、ClassShutter 全拒、指令预算+墙钟超时。
// 宿主 API 只有 yz.*：httpGet（公网 https/http、限大小、拒内网）、storage、log、settings。
// 插件只返回 JSON 描述取流，宿主原生播放；未声明 capability 的函数不给调用。

object PluginRuntime {
    private const val TIMEOUT_MS = 15_000L
    private const val MAX_HTTP_BYTES = PluginGuardRules.MAX_OUTPUT_BYTES

    // 优化28：单插件并发上限 + 连续失败计数（进程内；停用落盘由调用方回调完成）。
    private val permits = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.Semaphore>()
    private val consecutiveFailures = java.util.concurrent.ConcurrentHashMap<String, Int>()

    fun consecutiveFailureCount(pluginId: String): Int = consecutiveFailures[pluginId] ?: 0

    private class Limit : RuntimeException("插件执行超时")

    private class BudgetFactory(private val deadlineNanos: Long) : ContextFactory() {
        override fun makeContext(): Context = super.makeContext().apply {
            optimizationLevel = -1
            languageVersion = Context.VERSION_ES6
            setClassShutter { false }
            instructionObserverThreshold = 10_000
            maximumInterpreterStackDepth = PluginGuardRules.MAX_JS_STACK_DEPTH
        }
        override fun observeInstructionCount(cx: Context, instructionCount: Int) {
            if (Thread.currentThread().isInterrupted || System.nanoTime() > deadlineNanos) throw Limit()
        }
    }

    private val http = dev.yingzhou.app.net.SharedHttp.builder()
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true).followSslRedirects(true).build()

    /** SSRF 防护：只公网地址，拒环回/私网/链路本地/云元数据。 */
    fun isPublicHttpUrl(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        if (uri.scheme !in setOf("http", "https")) return false
        val host = uri.host ?: return false
        if (host.equals("localhost", true) || host.endsWith(".local")) return false
        val addresses = runCatching { InetAddress.getAllByName(host) }.getOrNull() ?: return false
        return addresses.isNotEmpty() && addresses.none {
            it.isLoopbackAddress || it.isSiteLocalAddress || it.isLinkLocalAddress ||
                it.isMulticastAddress || it.isAnyLocalAddress
        }
    }

    fun httpGet(url: String, headersJson: String = ""): String {
        require(isPublicHttpUrl(url)) { "插件只能访问公网 http/https 地址" }
        val builder = Request.Builder().url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android) Yingzhou")
        if (headersJson.isNotBlank()) {
            val headers = runCatching { JSONObject(headersJson) }.getOrNull()
            headers?.keys()?.forEach { key ->
                if (key.lowercase() !in setOf("host", "cookie", "authorization", "content-length")) {
                    builder.header(key, headers.optString(key).take(512))
                }
            }
        }
        http.newCall(builder.build()).execute().use { response ->
            // 404/403 的错误页不是脚本：明确失败，别拿错误页去解析报"无法识别"。
            require(response.isSuccessful) { "链接返回 HTTP ${response.code}" }
            val body = response.body ?: return ""
            val bytes = body.byteStream().use { input ->
                val out = java.io.ByteArrayOutputStream(); val block = ByteArray(16384)
                while (true) {
                    val n = input.read(block); if (n < 0) break
                    require(out.size() + n <= MAX_HTTP_BYTES) { "插件响应超过 2 MiB" }
                    out.write(block, 0, n)
                }
                out.toByteArray()
            }
            return String(bytes, Charsets.UTF_8)
        }
    }

    /**
     * 调用插件函数：script 顶层定义 function <capability>(argsJson) 返回 JSON 字符串。
     * capability 必须在清单声明内。kv 读写经回调落 PluginStore。
     */
    /**
     * 按入口语言分发：.py 走 Chaquopy 桥 plugin.call（契约与 JS 一致：
     * 顶层 def <capability>(args_json) 返回 JSON 字符串，yz.storage/settings/log/http_get），
     * .js 走下方 Rhino 沙箱。试运行与后续能力调用统一走这里，别再直调 call 误跑 Python。
     */
    suspend fun callAny(
        plugin: InstalledPlugin,
        script: String,
        capability: String,
        argsJson: String,
        kv: MutableMap<String, String>,
        onKvChanged: (Map<String, String>) -> Unit,
        settings: Map<String, String> = emptyMap(),
        onAutoDisable: ((String) -> Unit)? = null,
    ): String {
        require(plugin.enabled) { "插件已禁用" }
        require(capability in plugin.manifest.capabilities) { "插件未声明能力 $capability" }
        // 优化28 并发上限：同插件最多 2 个调用在跑，超限直接拒绝不排队。
        val permit = permits.getOrPut(plugin.manifest.id) {
            java.util.concurrent.Semaphore(PluginGuardRules.MAX_CONCURRENT_PER_PLUGIN)
        }
        require(permit.tryAcquire()) { "插件正在忙（并发上限 ${PluginGuardRules.MAX_CONCURRENT_PER_PLUGIN}），稍后再试" }
        try {
            val result = if (!plugin.manifest.entry.endsWith(".py")) {
                call(plugin, script, capability, argsJson, kv, onKvChanged, settings)
            } else {
                val data = dev.yingzhou.app.AppGraph.pythonBridge.call("plugin.call", mapOf(
                    "script" to script, "capability" to capability, "argsJson" to argsJson,
                    "kv" to kv.toMap(), "settings" to settings,
                ))
                data.optJSONObject("kv")?.let { obj ->
                    kv.clear()
                    obj.keys().asSequence().take(PluginGuardRules.MAX_KV_KEYS)
                        .forEach { k -> kv[k.take(64)] = obj.optString(k).take(4096) }
                    onKvChanged(kv)
                }
                data.optString("result")
            }
            // 优化28 输出上限 JS/Python 同口径（字节）；Python 路径此前无上限。
            require(PluginGuardRules.outputWithinLimit(result)) { "插件返回过大（超过 2 MiB）" }
            consecutiveFailures.remove(plugin.manifest.id)
            return result
        } catch (e: Exception) {
            // 优化28 连续失败自动停用：计数达上限回调调用方落盘停用，成功清零（见上）。
            if (e !is kotlinx.coroutines.CancellationException) {
                val count = (consecutiveFailures[plugin.manifest.id] ?: 0) + 1
                consecutiveFailures[plugin.manifest.id] = count
                if (PluginGuardRules.shouldAutoDisable(count)) onAutoDisable?.invoke(plugin.manifest.id)
            }
            throw e
        } finally {
            permit.release()
        }
    }

    fun call(
        plugin: InstalledPlugin,
        script: String,
        capability: String,
        argsJson: String,
        kv: MutableMap<String, String>,
        onKvChanged: (Map<String, String>) -> Unit,
        settings: Map<String, String> = emptyMap(),
    ): String {
        require(plugin.enabled) { "插件已禁用" }
        require(capability in plugin.manifest.capabilities) { "插件未声明能力 $capability" }
        require(capability.matches(Regex("[a-zA-Z][a-zA-Z0-9_]{0,31}"))) { "能力名无效" }
        val factory = BudgetFactory(System.nanoTime() + TIMEOUT_MS * 1_000_000)
        val cx = factory.enterContext()
        try {
            val scope = cx.initSafeStandardObjects()
            val yz = cx.newObject(scope)
            ScriptableObject.putProperty(yz, "httpGet", object : org.mozilla.javascript.BaseFunction() {
                override fun call(c: Context, s: org.mozilla.javascript.Scriptable,
                    thisObj: org.mozilla.javascript.Scriptable, args: Array<out Any?>): Any {
                    // 优化25 权限执行：未声明 network 直接拒；声明了域名只许访问声明域名。
                    require("network" in YzPluginManifestRules.effectivePermissions(plugin.manifest)) {
                        "插件未声明 network 权限"
                    }
                    val url = Context.toString(args.getOrNull(0))
                    val domains = plugin.manifest.networkDomains
                    if (domains.isNotEmpty()) {
                        val host = runCatching { URI(url).host?.lowercase() }.getOrNull().orEmpty()
                        require(domains.any { host == it || host.endsWith(".$it") }) {
                            "插件只能访问声明域名：${domains.joinToString()}"
                        }
                    }
                    return httpGet(url,
                        args.getOrNull(1)?.let { Context.toString(it) } ?: "")
                }
            })
            ScriptableObject.putProperty(yz, "log", object : org.mozilla.javascript.BaseFunction() {
                override fun call(c: Context, s: org.mozilla.javascript.Scriptable,
                    thisObj: org.mozilla.javascript.Scriptable, args: Array<out Any?>): Any {
                    android.util.Log.i("YzPlugin", "${plugin.manifest.id}: " +
                        Context.toString(args.getOrNull(0)).take(500))
                    return org.mozilla.javascript.Undefined.instance
                }
            })
            val storage = cx.newObject(scope)
            ScriptableObject.putProperty(storage, "get", object : org.mozilla.javascript.BaseFunction() {
                override fun call(c: Context, s: org.mozilla.javascript.Scriptable,
                    thisObj: org.mozilla.javascript.Scriptable, args: Array<out Any?>): Any =
                    if ("storage" in YzPluginManifestRules.effectivePermissions(plugin.manifest))
                        kv[Context.toString(args.getOrNull(0))]
                            ?: org.mozilla.javascript.Undefined.instance
                    else org.mozilla.javascript.Undefined.instance
            })
            ScriptableObject.putProperty(storage, "set", object : org.mozilla.javascript.BaseFunction() {
                override fun call(c: Context, s: org.mozilla.javascript.Scriptable,
                    thisObj: org.mozilla.javascript.Scriptable, args: Array<out Any?>): Any {
                    require("storage" in YzPluginManifestRules.effectivePermissions(plugin.manifest)) {
                        "插件未声明 storage 权限"
                    }
                    val key = Context.toString(args.getOrNull(0)).take(64)
                    require(key in kv || kv.size < PluginGuardRules.MAX_KV_KEYS) {
                        "插件存储已满（最多 ${PluginGuardRules.MAX_KV_KEYS} 键）"
                    }
                    kv[key] = Context.toString(args.getOrNull(1)).take(4096)
                    onKvChanged(kv)
                    return org.mozilla.javascript.Undefined.instance
                }
            })
            ScriptableObject.putProperty(yz, "storage", storage)
            val settingsObj = cx.newObject(scope)
            settings.forEach { (k, v) -> ScriptableObject.putProperty(settingsObj, k, v) }
            ScriptableObject.putProperty(yz, "settings", settingsObj)
            ScriptableObject.putProperty(scope, "yz", yz)
            cx.evaluateString(scope, script, plugin.manifest.entry, 1, null)
            val fn = ScriptableObject.getProperty(scope, capability) as? Function
                ?: error("插件未实现函数 $capability")
            val result = fn.call(cx, scope, scope, arrayOf(argsJson))
            val text = Context.toString(result)
            require(text.length <= MAX_HTTP_BYTES) { "插件返回过大" }
            // 返回必须是 JSON，宿主只认结构化描述。
            runCatching { JSONObject(text) }.getOrElse {
                runCatching { org.json.JSONArray(text) }.getOrElse {
                    error("插件返回不是 JSON")
                }
            }
            return text
        } catch (e: Limit) {
            throw IllegalStateException("插件执行超时（15 秒）")
        } finally {
            Context.exit()
        }
    }
}
