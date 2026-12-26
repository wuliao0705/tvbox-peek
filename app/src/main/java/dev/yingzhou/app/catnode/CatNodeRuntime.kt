package dev.yingzhou.app.catnode

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import dev.yingzhou.app.data.YingzhouException
import dev.yingzhou.app.subscription.CatNodeSource
import dev.yingzhou.app.subscription.SubscriptionSite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread

/** JNI 桥（libyzcatnode.so，4.4KB 随包）：转发到已加载 libnode 的 node::Start。 */
object CatNodeNative {
    @Volatile private var loaded = false
    @Synchronized fun load(libnode: File) {
        if (loaded) return
        System.loadLibrary("c++_shared")
        System.load(libnode.absolutePath)
        System.loadLibrary("yzcatnode")
        loaded = true
    }
    external fun nativeRedirect(logPath: String): Int
    external fun nativeStart(args: Array<String>): Int
}

/**
 * 猫源 Node 运行时：libnode（62MB）不进 APK（与瘦身冲突），首次用猫源时
 * 从 nodejs-mobile 官方 release 按需下载、双重哈希校验后存 codeCacheDir；
 * bundle 在独立 :catnode 进程跑（Node 单进程只能启一次，换源杀进程重启），
 * 本机 HTTP 服务 /config 展开站点，动作走 T4 协议转发，proxy 直链照常播放。
 */
object CatNodeRuntime {
    const val LIBNODE_ZIP_URL =
        "https://github.com/nodejs-mobile/nodejs-mobile/releases/download/v18.20.4/nodejs-mobile-v18.20.4-android.zip"
    const val LIBNODE_ZIP_SHA256 = "bd7321eaa1a7602fbe0bb87302df2d79d87835cf4363fbdd17c350dbb485c2af"
    const val LIBNODE_SHA256 = "7c907316beb6e78e34495926c9ac1befe079369b14650d508ea812929258250c"
    const val LIBNODE_SIZE = 62_475_584L

    private val mutex = Mutex()
    @Volatile private var runningBundle = ""
    @Volatile private var runningPort = 0
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    // TLS 兼容客户端：kstore/raw 部分 CDN 掐 Conscrypt 握手时换
    // COMPATIBLE_TLS + HTTP/1.1 重试（证书校验不降级），再不行仅 TLS1.2。
    private val compatClient = client.newBuilder()
        .connectionSpecs(listOf(okhttp3.ConnectionSpec.COMPATIBLE_TLS, okhttp3.ConnectionSpec.CLEARTEXT))
        .protocols(listOf(okhttp3.Protocol.HTTP_1_1)).build()
    private val tls12Client = client.newBuilder()
        .connectionSpecs(listOf(
            okhttp3.ConnectionSpec.Builder(okhttp3.ConnectionSpec.COMPATIBLE_TLS)
                .tlsVersions(okhttp3.TlsVersion.TLS_1_2).build(),
            okhttp3.ConnectionSpec.CLEARTEXT))
        .protocols(listOf(okhttp3.Protocol.HTTP_1_1)).build()
    // 本机探活专用短超时：旧版共用 15s 连接/60s 读取的 client，
    // 残留进程占端口不回话时一次 probe 就能堵满 mutex 一分钟，
    // 取消检查与 90 秒总时限全被拖穿。
    private val probeClient = OkHttpClient.Builder()
        .connectTimeout(1, TimeUnit.SECONDS).readTimeout(2, TimeUnit.SECONDS)
        .callTimeout(2, TimeUnit.SECONDS).build()
    /** 平台引擎阻塞下载的守护线程池（取消时中断等待，不占调用线程）。 */
    private val PLATFORM_EXECUTOR = java.util.concurrent.Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "yz-catnode-platform-http").apply { isDaemon = true }
    }

    // 导入取消：libnode/bundle 下载是阻塞 execute()，协程取消够不着，
    // 必须显式掐在飞 call 并让镜像循环停下（此前取消后仍逐镜像转完）。
    // 用代次而非布尔标记：取消若落在 ensureRunning 等 mutex 期间，
    // 旧版拿到锁后把标记清零、照样把 90 秒展开跑完；代次在调用入口
    // 捕获，取消递增后排队中的旧调用拿到锁即抛取消，新调用捕获新
    // 代次不受影响。
    private val activeCalls = java.util.Collections.newSetFromMap(
        java.util.concurrent.ConcurrentHashMap<okhttp3.Call, Boolean>())
    @Volatile private var cancelGeneration = 0L

    fun currentCancelGeneration(): Long = cancelGeneration

    fun cancelActiveDownloads() {
        cancelGeneration++
        activeCalls.forEach { runCatching { it.cancel() } }
    }

    private fun isCancelled(generation: Long): Boolean = generation != cancelGeneration

    private fun checkCancelled(generation: Long) {
        if (isCancelled(generation))
            throw kotlinx.coroutines.CancellationException("下载已取消")
    }

    fun portFor(bundleUrl: String): Int =
        10700 + (MessageDigest.getInstance("MD5").digest(bundleUrl.toByteArray())[0].toInt() and 0x3f)

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 20)
            while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    /**
     * 平台引擎（Cronet）下载一跳链：与接口传输层同一兜底——kstore/raw
     * 掐 Conscrypt 握手时，兼容 TLS/TLS1.2 仍是 Conscrypt 指纹，
     * 旧版猫源 bundle/libnode 下载没有这一档，导入 md5 能过、展开
     * 下载 bundle 必挂。重定向手动逐跳，凭据不跨源；阻塞等待放守护
     * 线程轮询取消代次，取消立刻退出。返回 false=平台引擎不可用。
     */
    private fun downloadViaPlatform(url: String, headers: Map<String, String>,
        target: File, limit: Long, generation: Long): Boolean {
        var current = url
        var scoped = headers
        repeat(6) { hop ->
            checkCancelled(generation)
            // 平台引擎只走 https：重定向降级到 http 时交回 OkHttp
            // 兼容阶梯从原链重走（其自动跟随降级重定向）。
            if (!current.startsWith("https://", true)) return false
            // 大文件慢网合法耗时长：总时限 10 分钟，取消靠代次轮询。
            val deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(10)
            val hopUrl = current; val hopHeaders = scoped
            val future = java.util.concurrent.CompletableFuture.supplyAsync(
                { dev.yingzhou.app.subscription.PlatformHttpTransport.defaultDownloader()
                    .download(hopUrl, hopHeaders, limit.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), deadline) },
                PLATFORM_EXECUTOR)
            var response: dev.yingzhou.app.subscription.PlatformHttpTransport.Response? = null
            var done = false
            while (!done) {
                if (isCancelled(generation)) {
                    future.cancel(true)
                    throw kotlinx.coroutines.CancellationException("下载已取消")
                }
                try {
                    response = future.get(100, TimeUnit.MILLISECONDS); done = true
                } catch (_: java.util.concurrent.TimeoutException) {
                    if (System.nanoTime() >= deadline) {
                        future.cancel(true)
                        throw YingzhouException("猫源下载超时，请检查网络后重试")
                    }
                } catch (e: java.util.concurrent.ExecutionException) {
                    when (val cause = e.cause) {
                        is Exception -> throw cause
                        is LinkageError -> return false
                        else -> throw e
                    }
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt(); future.cancel(true)
                    throw kotlinx.coroutines.CancellationException("下载已取消")
                }
            }
            val result = response ?: return false // 平台引擎不可用（API<34 等）
            if (result.status in setOf(301, 302, 303, 307, 308)) {
                val location = result.location
                    ?: throw YingzhouException("猫源下载失败（重定向未提供地址）")
                if (hop >= 5) throw YingzhouException("猫源下载失败（重定向超过5次）")
                val next = dev.yingzhou.app.subscription.SubscriptionParser.resolve(current, location)
                if (java.net.URI(next).scheme !in setOf("http", "https"))
                    throw YingzhouException("猫源下载失败（重定向至非HTTP地址）")
                val (cleanNext, nextUserInfo) = CatNodeSource.splitUserInfo(next)
                scoped = dev.yingzhou.app.subscription.SubscriptionParser
                    .scopedHeaders(current, cleanNext, scoped)
                if (nextUserInfo.isNotBlank()) scoped = scoped
                    .filterKeys { !it.equals("Authorization", true) } +
                    ("Authorization" to CatNodeSource.basicAuthHeader(nextUserInfo))
                current = cleanNext
                return@repeat
            }
            if (result.status !in 200..299)
                throw YingzhouException("猫源运行时下载失败（HTTP ${result.status}）")
            if (result.bytes.size.toLong() > limit)
                throw YingzhouException("猫源文件过大，已停止下载")
            writeStage(target, result.bytes)
            return true
        }
        throw YingzhouException("猫源下载失败（重定向超过5次）")
    }

    private fun writeStage(target: File, bytes: ByteArray) {
        target.parentFile?.mkdirs()
        val stage = File(target.parentFile, target.name + ".part")
        stage.outputStream().use { it.write(bytes) }
        if (!stage.renameTo(target)) { stage.copyTo(target, overwrite = true); stage.delete() }
    }

    private fun download(url: String, target: File, limit: Long, generation: Long) {
        checkCancelled(generation)
        // 中文域名/中文路径先规范化（punycode/百分号编码），否则 OkHttp
        // Request.Builder.url 直接抛 IllegalArgumentException。
        val normalized = dev.yingzhou.app.subscription.SubscriptionUrls.normalize(url) ?: url
        // 带账号密码的猫源地址：凭据转 Basic 鉴权头、地址去凭据，不进日志。
        // 与传输层同一 basicAuthHeader：百分号解码 + UTF-8（旧版不解码、
        // 用平台默认字符集，中文/编码密码必 401）。
        val (cleanUrl, userInfo) = CatNodeSource.splitUserInfo(normalized)
        val headers = LinkedHashMap<String, String>()
        headers["User-Agent"] =
            dev.yingzhou.app.subscription.SubscriptionTransport.BROWSER_UA
        headers["Accept"] = "*/*"
        if (userInfo.isNotBlank()) headers["Authorization"] =
            CatNodeSource.basicAuthHeader(userInfo)
        val request = Request.Builder().url(cleanUrl).apply {
            headers.forEach { (k, v) -> header(k, v) }
        }.build()
        // TLS 阶梯与接口传输层同序：默认 OkHttp → 平台引擎（Chromium
        // 指纹）→ 兼容 TLS+HTTP/1.1 → 仅 TLS1.2。握手/连接被掐或
        // 超时/DNS（只升平台引擎）逐级换；证书链/域名校验失败绝不
        // 重试（shouldEscalate 已排除）。
        val https = cleanUrl.startsWith("https://", true)
        val steps = if (https) listOf("default", "platform", "compat", "tls12")
            else listOf("default", "compat", "tls12")
        var lastError: Exception? = null
        for ((index, step) in steps.withIndex()) {
            checkCancelled(generation)
            if (step == "platform") {
                try {
                    if (downloadViaPlatform(cleanUrl, headers, target, limit, generation)) return
                    // 平台不可用：继续兼容阶梯，不算失败。
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) {
                    lastError = e
                    val nextIsPlatform = steps.getOrNull(index + 1) == "platform"
                    if (index >= steps.lastIndex ||
                        !dev.yingzhou.app.subscription.SubscriptionTransport
                            .shouldEscalate(e, "TLS", nextIsPlatform)) throw e
                }
                continue
            }
            val httpClient = when (step) {
                "compat" -> compatClient
                "tls12" -> tls12Client
                else -> client
            }
            val call = httpClient.newCall(request)
            activeCalls += call
            // 注册后复查取消代次：取消落在注册前窗口时扫不到这个 call。
            if (isCancelled(generation)) call.cancel()
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful)
                        throw YingzhouException("猫源运行时下载失败（HTTP ${response.code}）")
                    val body = response.body
                        ?: throw YingzhouException("猫源运行时下载为空")
                    target.parentFile?.mkdirs()
                    val stage = File(target.parentFile, target.name + ".part")
                    var total = 0L
                    body.byteStream().use { input ->
                        stage.outputStream().use { output ->
                            val buffer = ByteArray(1 shl 20)
                            while (true) {
                                checkCancelled(generation)
                                val n = input.read(buffer); if (n < 0) break
                                total += n
                                if (total > limit)
                                    throw YingzhouException("猫源文件过大，已停止下载")
                                output.write(buffer, 0, n)
                            }
                        }
                    }
                    if (!stage.renameTo(target)) {
                        stage.copyTo(target, overwrite = true); stage.delete()
                    }
                }
                return
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                if (call.isCanceled() || isCancelled(generation))
                    throw kotlinx.coroutines.CancellationException("下载已取消")
                lastError = e
                val nextIsPlatform = steps.getOrNull(index + 1) == "platform"
                if (index >= steps.lastIndex ||
                    !dev.yingzhou.app.subscription.SubscriptionTransport
                        .shouldEscalate(e, "TLS", nextIsPlatform)) throw e
            } finally { activeCalls -= call }
        }
        throw lastError ?: YingzhouException("猫源下载失败")
    }

    /** 逐镜像下载：原链失败换镜像，全部失败抛最后一个错误（人话）。取消真停。 */
    private fun downloadWithMirrors(url: String, target: File, limit: Long, generation: Long) {
        var last: Exception? = null
        for (candidate in CatNodeSource.mirrorUrls(url)) {
            checkCancelled(generation)
            try { download(candidate, target, limit, generation); return }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { last = e }
        }
        throw last ?: YingzhouException("猫源下载失败，请检查网络后重试")
    }

    /** libnode 就绪（缺失/损坏时下载官方包提取 arm64 并校验）。 */
    fun ensureLibnode(context: Context, generation: Long = cancelGeneration): File {
        val dir = File(context.codeCacheDir, "catnode").apply { mkdirs() }
        val lib = File(dir, "libnode.so")
        if (lib.length() == LIBNODE_SIZE && sha256(lib) == LIBNODE_SHA256) return lib
        val zip = File(dir, "nodejs-mobile.zip")
        // 上次下载完 zip 但提取中断：哈希对得上就直接复用，
        // 不为 62MB 包再跑一遍镜像阶梯。
        val zipReady = zip.isFile && zip.length() > 0 &&
            runCatching { sha256(zip) == LIBNODE_ZIP_SHA256 }.getOrDefault(false)
        if (!zipReady) {
            downloadWithMirrors(LIBNODE_ZIP_URL, zip, 80L * 1024 * 1024, generation)
            if (sha256(zip) != LIBNODE_ZIP_SHA256) {
                zip.delete(); throw YingzhouException("猫源运行时校验失败，请重试", "官方包哈希不一致，已丢弃。")
            }
        }
        var found = false
        ZipInputStream(zip.inputStream()).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                if (entry.name == "bin/arm64-v8a/libnode.so") {
                    val stage = File(dir, "libnode.so.part")
                    stage.outputStream().use { input.copyTo(it) }
                    if (!stage.renameTo(lib)) { stage.copyTo(lib, overwrite = true); stage.delete() }
                    found = true; break
                }
            }
        }
        zip.delete()
        if (!found || lib.length() != LIBNODE_SIZE || sha256(lib) != LIBNODE_SHA256)
            throw YingzhouException("猫源运行时提取失败，请重试")
        lib.setReadOnly()
        return lib
    }

    private fun bundleHeadIsHtml(bundle: File): Boolean = runCatching {
        val headBytes = ByteArray(256)
        val headLen = bundle.inputStream().use { it.read(headBytes) }.coerceAtLeast(0)
        val head = String(headBytes, 0, headLen, Charsets.UTF_8).trimStart().lowercase()
        head.startsWith("<!doctype") || head.startsWith("<html")
    }.getOrDefault(false)

    /** bundle 下载校验落盘（md5 一致才运行；引导壳自更新真身在其内部处理）。 */
    fun ensureBundle(context: Context, jsUrl: String, expectedMd5: String,
        generation: Long = cancelGeneration): File {
        val dir = File(context.codeCacheDir, "catnode/bundles/" +
            CatNodeSource.md5Hex(jsUrl.toByteArray())).apply { mkdirs() }
        val bundle = File(dir, "index.js")
        // bundle 更新判定：目录只按 jsUrl 分桶，旧版 bundle 在就永不重下，
        // 接口更新了新 md5 也永远跑旧 bundle。用 sidecar 记上次下载时对应的
        // 预期 md5：预期变了（或旧缓存无 sidecar 且与预期对不上）就重下一次，
        // 下完把新预期写回 sidecar——作者没同步 md5 时也只重下这一次不循环。
        val md5Sidecar = File(dir, "bundle.md5")
        val recordedMd5 = runCatching { md5Sidecar.readText().trim() }.getOrDefault("")
        val stale = bundle.isFile && bundle.length() > 0 && expectedMd5.isNotBlank() &&
            recordedMd5 != expectedMd5.lowercase() &&
            !CatNodeSource.verify(bundle.readBytes(), expectedMd5)
        // 缓存自愈：旧版误缓存的 HTML 错误页（当时无头检查）也要重下，
        // 否则 md5 为空/已记录时永远拿网页当脚本跑、展开必失败。
        val cachedHtml = bundle.isFile && bundle.length() > 0 && bundleHeadIsHtml(bundle)
        var bundleDownloaded = false
        if (!bundle.isFile || bundle.length() == 0L || stale || cachedHtml) {
            bundleDownloaded = true
            // 样本矩阵实测：有作者更新 bundle 没同步 md5（maflya v3），严格拒绝会挡活源；
            // 猫源本就是用户自选代码，MD5 不一致只记日志放行，缓存以文件本身为准。
            // bundle 上限按样本最大值 29.65MiB 放宽到 64MiB。
            downloadWithMirrors(jsUrl, bundle, 64L * 1024 * 1024, generation)
            if (bundleHeadIsHtml(bundle)) {
                bundle.delete()
                throw YingzhouException("猫源 bundle 下载到的是网页不是脚本，请确认链接有效")
            }
            if (expectedMd5.isNotBlank() && !CatNodeSource.verify(bundle.readBytes(), expectedMd5))
                android.util.Log.w("yz-catnode", "bundle md5 mismatch, author may not have synced md5 file")
        }
        if (expectedMd5.isNotBlank() && recordedMd5 != expectedMd5.lowercase())
            runCatching { md5Sidecar.writeText(expectedMd5.lowercase()) }
        // config 兄弟文件近乎标配（19/19 一致样本都带）：下载 index.config.js 供启动器合并。
        // bundle 刚更新时 config 一并刷新（失败保留旧 config，不挡启动）；
        // 地址保留签名查询串（旧版拼法把 ?token 丢了，签名站 config 必 404）。
        if (bundleDownloaded || !File(dir, "index.config.js").isFile) runCatching {
            val configUrl = CatNodeSource.configJsUrl(jsUrl)
            if (configUrl.isNotBlank())
                downloadWithMirrors(configUrl, File(dir, "index.config.js"),
                    4L * 1024 * 1024, generation)
        }.onFailure {
            if (it is kotlinx.coroutines.CancellationException) throw it
        }
        // 通用启动器随 bundle 目录落盘，require 相对路径与配置合并都以此为根。
        val runner = File(dir, "runner.js")
        context.assets.open("catnode/runner.js").use { input ->
            runner.outputStream().use { input.copyTo(it) }
        }
        return bundle
    }

    private fun probeConfig(port: Int): JSONObject? = runCatching {
        val request = Request.Builder().url("http://127.0.0.1:$port/config").build()
        probeClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) null
            else JSONObject(response.body?.string().orEmpty())
        }
    }.getOrNull()

    /**
     * 确保某 bundle 的 Node 服务在跑，返回本机基址。
     * 已在跑同一 bundle 直接复用；换 bundle 先杀 :catnode 进程再启。
     * generation 在调用入口捕获：排队等 mutex 期间用户取消导入，
     * 拿到锁即抛取消，不再清标记把展开跑完。
     */
    suspend fun ensureRunning(context: Context, jsUrl: String, expectedMd5: String,
        generation: Long = cancelGeneration): String =
        mutex.withLock {
            checkCancelled(generation)
            withContext(Dispatchers.IO) {
                val port = portFor(jsUrl)
                if (runningBundle == jsUrl && runningPort > 0 && probeConfig(runningPort) != null)
                    return@withContext "http://127.0.0.1:$runningPort"
                // 别的 bundle 在跑或残留进程占端口：先停服务（进程自杀）再启新的。
                // 新进程里 runningBundle 为空但旧 :catnode 进程可能还活着
                // （上次 App 进程被杀时子进程不一定跟着死）：无条件等它
                // 真死透再 startService，否则 start 指令投递给将死进程、
                // 同进程二次 nativeStart 崩溃或探到旧 bundle 的目录。
                val knownPorts = listOfNotNull(runningPort.takeIf { it > 0 }, port).distinct()
                val wasResponding = knownPorts.any { probeConfig(it) != null }
                context.stopService(Intent(context, CatNodeService::class.java))
                runningBundle = ""; runningPort = 0
                if (wasResponding) {
                    val waitDeadline = System.currentTimeMillis() + 3_000
                    while (System.currentTimeMillis() < waitDeadline &&
                        knownPorts.any { probeConfig(it) != null }) {
                        checkCancelled(generation)
                        delay(100)
                    }
                } else delay(600)
                checkCancelled(generation)
                val libnode = ensureLibnode(context, generation)
                val bundle = ensureBundle(context, jsUrl, expectedMd5, generation)
                val log = File(bundle.parentFile, "node.log")
                fun startService() {
                    val intent = Intent(context, CatNodeService::class.java)
                        .putExtra("libnode", libnode.absolutePath)
                        .putExtra("runner", File(bundle.parentFile, "runner.js").absolutePath)
                        .putExtra("bundle", bundle.absolutePath)
                        .putExtra("port", port)
                        .putExtra("log", log.absolutePath)
                    context.startService(intent)
                }
                startService()
                // bundle 可能忽略注入端口自选默认端口：探活带常见默认口兜底。
                val probePorts = listOf(port, 10723, 10724, 9988).distinct()
                val startedAt = System.currentTimeMillis()
                val deadline = startedAt + 90_000
                var restarted = false
                while (System.currentTimeMillis() < deadline) {
                    // 导入取消后探活立刻停，不再转满 90 秒占着 mutex。
                    if (isCancelled(generation)) {
                        context.stopService(Intent(context, CatNodeService::class.java))
                        throw kotlinx.coroutines.CancellationException("导入已取消")
                    }
                    for (candidate in probePorts) {
                        if (probeConfig(candidate) != null) {
                            runningBundle = jsUrl; runningPort = candidate
                            return@withContext "http://127.0.0.1:$candidate"
                        }
                    }
                    // 10 秒无响应多半是 start 指令投给了将死的旧进程
                    // （其 onDestroy 自杀后无人重启）：补启一次再等，
                    // 而不是干等满 90 秒报启动超时。
                    if (!restarted && System.currentTimeMillis() - startedAt > 10_000) {
                        restarted = true
                        context.stopService(Intent(context, CatNodeService::class.java))
                        delay(600)
                        checkCancelled(generation)
                        startService()
                    }
                    delay(500)
                }
                val tail = runCatching { log.readLines().takeLast(6).joinToString("\n") }.getOrDefault("")
                throw YingzhouException("猫源启动超时", tail.ifBlank { "Node 服务未在 90 秒内就绪，请重试或换一条猫源。" })
            }
        }

    /** 展开 /config 站点目录（video/read/cartoon 等多形态全收）。 */
    suspend fun catalog(context: Context, jsUrl: String, expectedMd5: String,
        generation: Long = cancelGeneration): Pair<String, List<JSONObject>> {
        val base = ensureRunning(context, jsUrl, expectedMd5, generation)
        val actualPort = base.substringAfterLast(':').toIntOrNull() ?: portFor(jsUrl)
        val config = withContext(Dispatchers.IO) { probeConfig(actualPort) }
            ?: throw YingzhouException("猫源目录读取失败")
        return base to CatNodeSource.catalogSites(config)
    }

    /** 动作请求前确保运行时并把站点 api 的本机地址对齐当前端口。 */
    suspend fun alignSite(context: Context, site: SubscriptionSite): SubscriptionSite {
        val jsUrl = site.raw.optString("yzCatBundle").ifBlank { CatNodeSource.jsUrlOf(site.api) }
        if (jsUrl.isBlank()) return site
        val base = ensureRunning(context, jsUrl, site.raw.optString("yzCatMd5"))
        val path = site.raw.optString("yzCatApi").ifBlank {
            // URI.path 对 opaque 形式返回 null，平台类型直用会 NPE。
            runCatching { java.net.URI(site.api).path }.getOrNull().orEmpty()
        }
        return if (path.startsWith("/spider/")) site.copy(api = base + path) else site
    }
}

/** 独立进程跑 Node；stopService 后进程自杀，保证换源干净重启。 */
class CatNodeService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val libnode = intent?.getStringExtra("libnode") ?: return START_NOT_STICKY
        val runner = intent.getStringExtra("runner") ?: return START_NOT_STICKY
        // Node 单进程只能启一次：同进程收到第二次 start（旧进程未死
        // 透时新指令投递进来）绝不能再开线程 nativeStart——要么崩、
        // 要么探活探到旧 bundle 目录冒充新源。直接自杀，主进程
        // ensureRunning 的补启逻辑会拉起干净进程。
        if (!started.compareAndSet(false, true)) {
            android.os.Process.killProcess(android.os.Process.myPid())
            return START_NOT_STICKY
        }
        val bundle = intent.getStringExtra("bundle").orEmpty()
        val port = intent.getIntExtra("port", 10723)
        val log = intent.getStringExtra("log").orEmpty()
        thread(name = "yz-catnode", isDaemon = true) {
            runCatching {
                CatNodeNative.load(File(libnode))
                if (log.isNotBlank()) CatNodeNative.nativeRedirect(log)
                // 环境变量经 /proc/self/environ 不可写；runner 改读 argv 尾参。
                CatNodeNative.nativeStart(arrayOf("node", runner, bundle, port.toString()))
            }
        }
        return START_NOT_STICKY
    }
    override fun onDestroy() {
        super.onDestroy()
        android.os.Process.killProcess(android.os.Process.myPid())
    }
    private companion object {
        val started = java.util.concurrent.atomic.AtomicBoolean(false)
    }
}
