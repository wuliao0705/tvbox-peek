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
    private const val TIMEOUT_MS = PluginGuardRules.TIMEOUT_MS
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

    fun httpGet(url: String, headersJson: String = ""): String =
        String(httpGetBytes(url, headersJson), Charsets.UTF_8)

    /** 二进制下载（链接导入 .yzp 用）；SSRF/大小口径与 httpGet 一致。 */
    fun httpGetBytes(url: String, headersJson: String = "",
                     maxBytes: Int = MAX_HTTP_BYTES): ByteArray {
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
            val body = response.body ?: return ByteArray(0)
            return body.byteStream().use { input ->
                val out = java.io.ByteArrayOutputStream(); val block = ByteArray(16384)
                while (true) {
                    val n = input.read(block); if (n < 0) break
                    require(out.size() + n <= maxBytes) {
                        "插件响应超过 ${maxBytes / 1024 / 1024} MiB" }
                    out.write(block, 0, n)
                }
                out.toByteArray()
            }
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
        // 插件间数据与事件会话（PluginBusHost 生成）；null=宿主未提供
        // 通道，yz.shared/yz.events 调用会明示失败而非静默无-op。
        interop: PluginInterop? = null,
        // 宿主能力 API v2 服务（播放/收藏历史/下载/通知/主题等）；
        // null=试运行/后台入口，v2 调用明示不可用，yz.host 仍可查协商。
        host: PluginHostServices? = null,
        appVersion: String = "",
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
                call(plugin, script, capability, argsJson, kv, onKvChanged, settings,
                    interop, host, appVersion)
            } else {
                // Python 权限对等（优化28 登记缺失）：权限/域名/墙钟传进桥强制，
                // 协程 withTimeout 兜底（桥内 settrace 截止先停纯 Python 循环），
                // 返回 kv 再按 storage 权限过滤、结果 JSON 校验与 JS 同口径。
                val permissions = YzPluginManifestRules.effectivePermissions(plugin.manifest)
                val data = try {
                    kotlinx.coroutines.withTimeout(TIMEOUT_MS + 5_000) {
                        dev.yingzhou.app.AppGraph.pythonBridge.call("plugin.call", mapOf(
                            "script" to script, "capability" to capability,
                            "argsJson" to argsJson,
                            "kv" to if (PluginGuardRules.canUseStorage(permissions))
                                kv.toMap() else emptyMap(),
                            "settings" to settings,
                            "permissions" to permissions.toList(),
                            "networkDomains" to plugin.manifest.networkDomains,
                            "timeoutMs" to TIMEOUT_MS,
                            "shared" to (interop?.sharedSnapshot() ?: emptyMap()),
                            "sharedKeys" to plugin.manifest.sharedKeys,
                            "publishes" to plugin.manifest.publishes,
                            // 宿主能力 v2 对等：协商授予表 + 只读快照进桥，
                            // 写/跳转走 hostEffects 回放（桥无回调）。
                            "hostGranted" to PluginHostApi.negotiate(plugin.manifest)
                                .granted.toList(),
                            "hostInfo" to PluginHostApi.infoJson(
                                plugin.manifest, appVersion).toString(),
                            "hostSnapshot" to (host?.snapshot(plugin,
                                PluginHostApi.negotiate(plugin.manifest))
                                ?: JSONObject()).toString(),
                        ))
                    }
                } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                    throw IllegalStateException("插件执行超时（15 秒）")
                }
                val returnedKv = data.optJSONObject("kv")?.let { obj ->
                    obj.keys().asSequence().associateWith { obj.optString(it) }
                }.orEmpty()
                val accepted = PluginGuardRules.acceptKv(permissions, returnedKv)
                if (accepted != kv.toMap()) {
                    kv.clear(); kv.putAll(accepted); onKvChanged(kv)
                }
                // Python 插件间通道对等：返回的 shared 变更/删除与
                // events 发布逐项过宿主白名单+属主校验（与 JS 同口径）。
                if (interop != null) {
                    val returnedShared = data.optJSONObject("shared")?.let { obj ->
                        obj.keys().asSequence().associateWith { obj.optString(it) }
                    }.orEmpty()
                    val before = interop.sharedSnapshot()
                    returnedShared.forEach { (key, value) ->
                        if (before[key] != value) interop.sharedSet(key, value)
                    }
                    before.keys.filter { it !in returnedShared }
                        .forEach { key -> runCatching { interop.sharedRemove(key) } }
                    data.optJSONArray("events")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val ev = arr.optJSONObject(i) ?: continue
                            interop.publish(ev.optString("topic"),
                                ev.optJSONObject("payload")?.toString() ?: "{}")
                        }
                    }
                }
                val result = data.optString("result")
                runCatching { JSONObject(result) }.getOrElse {
                    runCatching { org.json.JSONArray(result) }.getOrElse {
                        error("插件返回不是 JSON")
                    }
                }
                // Python 宿主效果回放：逐项再过门控交服务执行，失败聚合明示。
                val effects = data.optJSONArray("hostEffects")?.let { arr ->
                    (0 until arr.length()).mapNotNull { i ->
                        val ev = arr.optJSONObject(i) ?: return@mapNotNull null
                        ev.optString("capability").takeIf { it.isNotBlank() }?.let {
                            it to (ev.optJSONObject("args") ?: JSONObject())
                        }
                    }
                }.orEmpty()
                PluginHostRuntime.replayEffects(plugin, host, effects)
                result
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
        interop: PluginInterop? = null,
        host: PluginHostServices? = null,
        appVersion: String = "",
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
                        dev.yingzhou.app.diagnostics.LogRedaction.text(
                            Context.toString(args.getOrNull(0)), 500))
                    return org.mozilla.javascript.Undefined.instance
                }
            })
            val storage = cx.newObject(scope)
            ScriptableObject.putProperty(storage, "get", object : org.mozilla.javascript.BaseFunction() {
                override fun call(c: Context, s: org.mozilla.javascript.Scriptable,
                    thisObj: org.mozilla.javascript.Scriptable, args: Array<out Any?>): Any {
                    // 与 set 同口径明示拒绝（此前 get 静默空，规格登记的不一致）。
                    require("storage" in YzPluginManifestRules.effectivePermissions(plugin.manifest)) {
                        "插件未声明 storage 权限"
                    }
                    return kv[Context.toString(args.getOrNull(0))]
                        ?: org.mozilla.javascript.Undefined.instance
                }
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
            // 插件间数据：yz.shared.get/set/remove（sharedKeys 白名单+
            // 属主写，宿主 PluginBusHost 强制；未提供通道明示失败）。
            fun requireInterop(): PluginInterop = interop
                ?: throw IllegalStateException("宿主未提供插件间通道")
            val shared = cx.newObject(scope)
            ScriptableObject.putProperty(shared, "get", object : org.mozilla.javascript.BaseFunction() {
                override fun call(c: Context, s: org.mozilla.javascript.Scriptable,
                    thisObj: org.mozilla.javascript.Scriptable, args: Array<out Any?>): Any =
                    requireInterop().sharedGet(Context.toString(args.getOrNull(0)))
                        ?: org.mozilla.javascript.Undefined.instance
            })
            ScriptableObject.putProperty(shared, "set", object : org.mozilla.javascript.BaseFunction() {
                override fun call(c: Context, s: org.mozilla.javascript.Scriptable,
                    thisObj: org.mozilla.javascript.Scriptable, args: Array<out Any?>): Any {
                    requireInterop().sharedSet(Context.toString(args.getOrNull(0)),
                        Context.toString(args.getOrNull(1)))
                    return org.mozilla.javascript.Undefined.instance
                }
            })
            ScriptableObject.putProperty(shared, "remove", object : org.mozilla.javascript.BaseFunction() {
                override fun call(c: Context, s: org.mozilla.javascript.Scriptable,
                    thisObj: org.mozilla.javascript.Scriptable, args: Array<out Any?>): Any {
                    requireInterop().sharedRemove(Context.toString(args.getOrNull(0)))
                    return org.mozilla.javascript.Undefined.instance
                }
            })
            ScriptableObject.putProperty(yz, "shared", shared)
            // 插件间事件：yz.events.publish(topic, payloadJson)，调用
            // 结束后宿主推给订阅者的 on_event（publishes 白名单强制）。
            val events = cx.newObject(scope)
            ScriptableObject.putProperty(events, "publish", object : org.mozilla.javascript.BaseFunction() {
                override fun call(c: Context, s: org.mozilla.javascript.Scriptable,
                    thisObj: org.mozilla.javascript.Scriptable, args: Array<out Any?>): Any {
                    val payload = args.getOrNull(1)?.let { raw ->
                        if (raw is org.mozilla.javascript.Scriptable) {
                            val json = ScriptableObject.getProperty(scope, "JSON")
                                as? org.mozilla.javascript.Scriptable
                            val stringify = json?.let {
                                ScriptableObject.getProperty(it, "stringify") as? Function }
                            stringify?.call(c, scope, scope, arrayOf(raw))
                                ?.let { Context.toString(it) } ?: "{}"
                        } else Context.toString(raw)
                    } ?: "{}"
                    requireInterop().publish(Context.toString(args.getOrNull(0)), payload)
                    return org.mozilla.javascript.Undefined.instance
                }
            })
            ScriptableObject.putProperty(yz, "events", events)
            val settingsObj = cx.newObject(scope)
            settings.forEach { (k, v) -> ScriptableObject.putProperty(settingsObj, k, v) }
            ScriptableObject.putProperty(yz, "settings", settingsObj)
            // 宿主能力 API v2：yz.host/playback/library/download/notify/
            // theme/reading（版本协商+权限门控在 PluginHostRuntime）。
            PluginHostRuntime.install(cx, scope, yz, plugin, host, appVersion)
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
