package dev.yingzhou.app.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.database.StandaloneDatabaseProvider
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

/**
 * 播放磁盘缓存（起播/回拖/重播加速）：分片与渐进文件落盘 LRU，
 * 同一集重进、拖回已看段、切线切回都直接命中，不再全量重下。
 *
 * 兼容性红线：
 *  - 清单（.m3u8/.mpd 及无扩展名清单端点）一律绕缓存直连——直播清单
 *    缓存住会播过期分片、点播清单签名过期也会被旧缓存顶掉。
 *  - 本机网关回环地址（127.0.0.1/localhost 的 /webResource、/relay）
 *    一律绕缓存：B站/油管 DASH 是 SegmentBase 单文件子区间请求，
 *    视频+音频两条轨对同一网关反复发 Range，CacheDataSource 的 span
 *    层在这里只增加失败面（span 锁/半截 span/未知长度），且网关 URL
 *    绑的是带签名的上游地址，签名一换缓存键就变、命中率本就为零。
 *    网关本身已是本机转发，再套一层磁盘缓存没有收益。
 *  - 缓存读写任何错误都回退直连（IGNORE_CACHE_ON_ERROR），缓存坏
 *    不能拖死播放。
 *  - SimpleCache 同目录只能开一个实例：进程级单例，内核重建不重开，
 *    也不随内核 release（关掉再开同目录会抛错）。
 */
@OptIn(UnstableApi::class)
object PlaybackDiskCache {

    private const val MAX_BYTES = 512L * 1024 * 1024
    private const val MAX_BYTES_LOW_RAM = 256L * 1024 * 1024

    /**
     * 低内存机判定（优化56-路D）：播放磁盘缓存与三内核缓冲字节
     * 上限共用这一份读取，口径与图片缓存的 isLowRamDevice 降档一致。
     */
    internal fun isLowRamDevice(context: Context): Boolean = runCatching {
        (context.applicationContext.getSystemService(android.app.ActivityManager::class.java))
            ?.isLowRamDevice == true
    }.getOrDefault(false)

    /** 与图片缓存同口径：低内存机播放磁盘缓存减半，LRU 淘汰只影响回源。 */
    private fun maxBytes(context: Context): Long =
        if (isLowRamDevice(context)) MAX_BYTES_LOW_RAM else MAX_BYTES

    @Volatile private var cache: SimpleCache? = null

    fun get(context: Context): SimpleCache? = cache ?: synchronized(this) {
        cache ?: runCatching {
            val dir = File(context.applicationContext.cacheDir, "media_cache")
            SimpleCache(
                dir,
                LeastRecentlyUsedCacheEvictor(maxBytes(context)),
                StandaloneDatabaseProvider(context.applicationContext),
            )
        }.getOrNull().also { cache = it }
    }

    /** 清单类地址判定：扩展名、路径段、path= 参数里的清单名都算（与 X 站端点同口径）。 */
    internal fun isManifestUrl(url: String): Boolean {
        val lower = url.lowercase()
        val path = lower.substringBefore('?').substringBefore('#')
        if (path.endsWith(".m3u8") || path.endsWith(".mpd")) return true
        val segments = path.split('/').filter { it.isNotBlank() }
        if (segments.any { it == "m3u8" || it == "mpd" || it == "hls" || it == "dash" }) return true
        val decoded = lower.replace("%2f", "/")
        return decoded.contains("index.m3u8") || decoded.contains("index.mpd") ||
            decoded.contains("type=m3u8") || decoded.contains("type=mpd")
    }

    /** 本机网关回环地址判定（只认 host，query 里带 127.0.0.1 的远程地址不算）。 */
    internal fun isLoopbackGatewayUrl(url: String): Boolean =
        PlaybackChainRules.isLocalHost(url)

    /** 该请求是否绕磁盘缓存直连上游：清单 + 本机网关回环。 */
    internal fun shouldBypassCache(url: String): Boolean =
        isManifestUrl(url) || isLoopbackGatewayUrl(url)

    /**
     * 路由工厂：清单请求走上游直连，分片/文件走缓存。
     * HLS 的清单与分片共用同一 DataSource.Factory，必须按请求分流。
     */
    fun routingFactory(context: Context, upstream: DataSource.Factory): DataSource.Factory {
        val simpleCache = get(context) ?: return upstream
        val cacheFactory = CacheDataSource.Factory()
            .setCache(simpleCache)
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        return DataSource.Factory {
            RoutingDataSource(upstream.createDataSource(), cacheFactory.createDataSource())
        }
    }

    private class RoutingDataSource(
        private val direct: DataSource,
        private val cached: DataSource,
    ) : DataSource {
        private var active: DataSource = direct

        override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {
            direct.addTransferListener(transferListener)
            cached.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            active = if (shouldBypassCache(dataSpec.uri.toString())) direct else cached
            return active.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            active.read(buffer, offset, length)

        override fun getUri(): Uri? = active.uri

        override fun getResponseHeaders(): Map<String, List<String>> = active.responseHeaders

        override fun close() {
            // 两边都关：active 之外那条没 open 过，close 是空操作级安全。
            runCatching { direct.close() }
            runCatching { cached.close() }
        }
    }

    private val preloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val preloadJobs = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()

    /**
     * 后台预开 SimpleCache：首次 get() 要扫缓存目录建索引，旧版
     * 在 ExoKernel.prepare 里主线程同步付这笔账，压在首帧前。
     * 内核创建时（服务绑定期，与取链重叠）先在 IO 开好；
     * prepare 时 get() 直接命中。失败静默，prepare 走原路径。
     * 不入 preloadJobs 表，cancelPreloads 不取消预开。
     */
    fun warm(context: Context) {
        if (cache != null) return
        val appContext = context.applicationContext
        preloadScope.launch { runCatching { get(appContext) } }
    }

    /** 预载可用空间（IO 线程调用，会打开缓存目录）；打开失败回 0=不预载。 */
    fun freeBytes(context: Context): Long {
        val simpleCache = get(context) ?: return 0L
        return (maxBytes(context) - simpleCache.cacheSpace).coerceAtLeast(0L)
    }

    /**
     * 取消全部头部预载：用户点播放/切集时调用，首帧窗口不与预载
     * 抢带宽。CacheWriter 是阻塞 IO，取消靠协程取消 + 写循环的
     * 中断检查，个别慢连接可能多跑一小段，不影响正确性。
     */
    fun cancelPreloads() {
        preloadJobs.values.forEach { it.cancel() }
        preloadJobs.clear()
    }

    /**
     * 预载媒体头部进磁盘缓存（详情层/下一集层）：只下前 [maxBytes]，
     * 起播时首分片已在本地。HLS 清单本身不进缓存（会过期），改为
     * 拉清单解析首分片下进缓存——旧版对 m3u8 直接放弃，HLS 下一集
     * 预载实际无效。失败静默，绝不影响正在播的集。同 URL 去重。
     */
    /**
     * 真限流版：suspend 执行体，调用方信号量 permit 覆盖整个下载
     * 生命周期（旧版内部 launch 后立即返回，permit 在下载开始前就
     * 释放，并发上限形同虚设）。阻塞 CacheWriter 用 runInterruptible
     * 包裹，cancel 能真正打断；当前 Job 入表供 cancelPreloads 取消。
     */
    suspend fun preloadHead(
        context: Context,
        url: String,
        headers: Map<String, String>,
        userAgent: String,
        maxBytes: Long = 8L * 1024 * 1024,
    ) {
        if (!url.startsWith("http", true) || isLoopbackGatewayUrl(url) || maxBytes <= 0) return
        val job = currentCoroutineContext()[kotlinx.coroutines.Job] ?: return
        if (preloadJobs.putIfAbsent(url, job) != null) return
        try {
            val appContext = context.applicationContext
            runInterruptible {
                if (isManifestUrl(url)) preloadHlsHead(appContext, url, headers, userAgent, maxBytes)
                else writeHead(appContext, url, headers, userAgent, maxBytes)
            }
            currentCoroutineContext().ensureActive()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            // 预载是优化项，任何失败都不冒泡。
        } finally {
            preloadJobs.remove(url, job)
        }
    }

    private fun writeHead(
        context: Context, url: String, headers: Map<String, String>,
        userAgent: String, maxBytes: Long,
    ) {
        val simpleCache = get(context) ?: return
        val upstream = androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(
            dev.yingzhou.app.net.SharedHttp.builder()
                .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                .build()
        ).setUserAgent(userAgent).setDefaultRequestProperties(headers)
        val cacheSource = CacheDataSource.Factory()
            .setCache(simpleCache)
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            .createDataSource()
        val spec = DataSpec.Builder().setUri(url).setLength(maxBytes).build()
        runCatching { CacheWriter(cacheSource, spec, null, null).cache() }
    }

    /** HLS：主清单选起播档变体 -> 媒体清单首分片（含初始化段）进缓存。 */
    private fun preloadHlsHead(
        context: Context, manifestUrl: String, headers: Map<String, String>,
        userAgent: String, maxBytes: Long,
    ) {
        val client = dev.yingzhou.app.net.SharedHttp.builder()
            .connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        fun fetchText(url: String): String? = runCatching {
            val builder = okhttp3.Request.Builder().url(url)
                .header("User-Agent", userAgent)
            headers.forEach { (k, v) ->
                if (k.isNotBlank() && !k.equals("user-agent", true)) builder.header(k, v)
            }
            client.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) null
                // 清单异常大（伪装文件）只读前 512KB 防内存爆。
                else response.body?.byteStream()?.use { input ->
                    val buffer = ByteArray(512 * 1024)
                    var total = 0
                    while (total < buffer.size) {
                        val n = input.read(buffer, total, buffer.size - total)
                        if (n < 0) break
                        total += n
                    }
                    String(buffer, 0, total, Charsets.UTF_8)
                }
            }
        }.getOrNull()

        var mediaUrl = manifestUrl
        var mediaText = fetchText(manifestUrl) ?: return
        val variant = HlsHeadParser.pickVariant(HlsHeadParser.variants(mediaText, manifestUrl))
        if (variant != null) {
            mediaUrl = variant.url
            mediaText = fetchText(mediaUrl) ?: return
        }
        val segments = HlsHeadParser.headSegments(mediaText, mediaUrl, segmentCount = 2)
        if (segments.isEmpty()) return
        val each = (maxBytes / segments.size).coerceAtLeast(512L * 1024)
        for (segment in segments) {
            if (isLoopbackGatewayUrl(segment)) continue
            writeHead(context, segment, headers, userAgent, each)
        }
    }
}
