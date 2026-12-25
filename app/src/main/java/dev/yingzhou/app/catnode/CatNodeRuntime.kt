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
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()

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

    private fun download(url: String, target: File, limit: Long) {
        // 带账号密码的猫源地址：凭据转 Basic 鉴权头、地址去凭据，不进日志。
        val (cleanUrl, userInfo) = CatNodeSource.splitUserInfo(url)
        val builder = Request.Builder().url(cleanUrl).header("User-Agent", "Yingzhou/0.16")
        if (userInfo.isNotBlank()) builder.header("Authorization", "Basic " +
            android.util.Base64.encodeToString(userInfo.toByteArray(), android.util.Base64.NO_WRAP))
        val request = builder.build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw YingzhouException("猫源运行时下载失败（HTTP ${response.code}）")
            val body = response.body ?: throw YingzhouException("猫源运行时下载为空")
            target.parentFile?.mkdirs()
            val stage = File(target.parentFile, target.name + ".part")
            var total = 0L
            body.byteStream().use { input ->
                stage.outputStream().use { output ->
                    val buffer = ByteArray(1 shl 20)
                    while (true) {
                        val n = input.read(buffer); if (n < 0) break
                        total += n
                        if (total > limit) throw YingzhouException("猫源文件过大，已停止下载")
                        output.write(buffer, 0, n)
                    }
                }
            }
            if (!stage.renameTo(target)) { stage.copyTo(target, overwrite = true); stage.delete() }
        }
    }

    /** 逐镜像下载：原链失败换镜像，全部失败抛最后一个错误（人话）。 */
    private fun downloadWithMirrors(url: String, target: File, limit: Long) {
        var last: Exception? = null
        for (candidate in CatNodeSource.mirrorUrls(url)) {
            try { download(candidate, target, limit); return }
            catch (e: Exception) { last = e }
        }
        throw last ?: YingzhouException("猫源下载失败，请检查网络后重试")
    }

    /** libnode 就绪（缺失/损坏时下载官方包提取 arm64 并校验）。 */
    fun ensureLibnode(context: Context): File {
        val dir = File(context.codeCacheDir, "catnode").apply { mkdirs() }
        val lib = File(dir, "libnode.so")
        if (lib.length() == LIBNODE_SIZE && sha256(lib) == LIBNODE_SHA256) return lib
        val zip = File(dir, "nodejs-mobile.zip")
        downloadWithMirrors(LIBNODE_ZIP_URL, zip, 80L * 1024 * 1024)
        if (sha256(zip) != LIBNODE_ZIP_SHA256) {
            zip.delete(); throw YingzhouException("猫源运行时校验失败，请重试", "官方包哈希不一致，已丢弃。")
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

    /** bundle 下载校验落盘（md5 一致才运行；引导壳自更新真身在其内部处理）。 */
    fun ensureBundle(context: Context, jsUrl: String, expectedMd5: String): File {
        val dir = File(context.codeCacheDir, "catnode/bundles/" +
            CatNodeSource.md5Hex(jsUrl.toByteArray())).apply { mkdirs() }
        val bundle = File(dir, "index.js")
        // 缓存自愈：bundle 在但 runner/config 缺失（上次中断）时补齐，不直接返回。
        if (!bundle.isFile || bundle.length() == 0L) {
            // 样本矩阵实测：有作者更新 bundle 没同步 md5（maflya v3），严格拒绝会挡活源；
            // 猫源本就是用户自选代码，MD5 不一致只记日志放行，缓存以文件本身为准。
            // bundle 上限按样本最大值 29.65MiB 放宽到 64MiB。
            downloadWithMirrors(jsUrl, bundle, 64L * 1024 * 1024)
            val headBytes = ByteArray(256)
            val headLen = bundle.inputStream().use { it.read(headBytes) }.coerceAtLeast(0)
            val head = String(headBytes, 0, headLen, Charsets.UTF_8).trimStart().lowercase()
            if (head.startsWith("<!doctype") || head.startsWith("<html")) {
                bundle.delete()
                throw YingzhouException("猫源 bundle 下载到的是网页不是脚本，请确认链接有效")
            }
            if (expectedMd5.isNotBlank() && !CatNodeSource.verify(bundle.readBytes(), expectedMd5))
                android.util.Log.w("yz-catnode", "bundle md5 mismatch, author may not have synced md5 file")
        }
        // config 兄弟文件近乎标配（19/19 一致样本都带）：下载 index.config.js 供启动器合并。
        if (!File(dir, "index.config.js").isFile) runCatching {
            val configUrl = jsUrl.substringBefore('?').removeSuffix("index.js") + "index.config.js"
            downloadWithMirrors(configUrl, File(dir, "index.config.js"), 4L * 1024 * 1024)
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
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) null
            else JSONObject(response.body?.string().orEmpty())
        }
    }.getOrNull()

    /**
     * 确保某 bundle 的 Node 服务在跑，返回本机基址。
     * 已在跑同一 bundle 直接复用；换 bundle 先杀 :catnode 进程再启。
     */
    suspend fun ensureRunning(context: Context, jsUrl: String, expectedMd5: String): String =
        mutex.withLock {
            withContext(Dispatchers.IO) {
                val port = portFor(jsUrl)
                if (runningBundle == jsUrl && runningPort > 0 && probeConfig(runningPort) != null)
                    return@withContext "http://127.0.0.1:$runningPort"
                // 别的 bundle 在跑或残留进程占端口：先停服务（进程自杀）再启新的。
                context.stopService(Intent(context, CatNodeService::class.java))
                if (runningBundle.isNotBlank() && runningBundle != jsUrl) delay(600)
                val libnode = ensureLibnode(context)
                val bundle = ensureBundle(context, jsUrl, expectedMd5)
                val log = File(bundle.parentFile, "node.log")
                val intent = Intent(context, CatNodeService::class.java)
                    .putExtra("libnode", libnode.absolutePath)
                    .putExtra("runner", File(bundle.parentFile, "runner.js").absolutePath)
                    .putExtra("bundle", bundle.absolutePath)
                    .putExtra("port", port)
                    .putExtra("log", log.absolutePath)
                context.startService(intent)
                // bundle 可能忽略注入端口自选默认端口：探活带常见默认口兜底。
                val probePorts = listOf(port, 10723, 10724, 9988).distinct()
                val deadline = System.currentTimeMillis() + 90_000
                while (System.currentTimeMillis() < deadline) {
                    for (candidate in probePorts) {
                        if (probeConfig(candidate) != null) {
                            runningBundle = jsUrl; runningPort = candidate
                            return@withContext "http://127.0.0.1:$candidate"
                        }
                    }
                    delay(500)
                }
                val tail = runCatching { log.readLines().takeLast(6).joinToString("\n") }.getOrDefault("")
                throw YingzhouException("猫源启动超时", tail.ifBlank { "Node 服务未在 90 秒内就绪，请重试或换一条猫源。" })
            }
        }

    /** 展开 /config 站点目录（video/read/cartoon 等多形态全收）。 */
    suspend fun catalog(context: Context, jsUrl: String, expectedMd5: String): Pair<String, List<JSONObject>> {
        val base = ensureRunning(context, jsUrl, expectedMd5)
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
            runCatching { java.net.URI(site.api).path }.getOrDefault("")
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
}
