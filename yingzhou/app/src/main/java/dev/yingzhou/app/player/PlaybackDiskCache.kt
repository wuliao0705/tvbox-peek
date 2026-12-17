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
import androidx.media3.datasource.cache.StandaloneDatabaseProvider
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 播放磁盘缓存（起播/回拖/重播加速）：分片与渐进文件落盘 LRU，
 * 同一集重进、拖回已看段、切线切回都直接命中，不再全量重下。
 *
 * 兼容性红线：
 *  - 清单（.m3u8/.mpd 及无扩展名清单端点）一律绕缓存直连——直播清单
 *    缓存住会播过期分片、点播清单签名过期也会被旧缓存顶掉。
 *  - 缓存读写任何错误都回退直连（IGNORE_CACHE_ON_ERROR），缓存坏
 *    不能拖死播放。
 *  - SimpleCache 同目录只能开一个实例：进程级单例，内核重建不重开，
 *    也不随内核 release（关掉再开同目录会抛错）。
 */
@OptIn(UnstableApi::class)
object PlaybackDiskCache {

    private const val MAX_BYTES = 512L * 1024 * 1024

    @Volatile private var cache: SimpleCache? = null

    fun get(context: Context): SimpleCache? = cache ?: synchronized(this) {
        cache ?: runCatching {
            val dir = File(context.applicationContext.cacheDir, "media_cache")
            SimpleCache(
                dir,
                LeastRecentlyUsedCacheEvictor(MAX_BYTES),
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
            active = if (isManifestUrl(dataSpec.uri.toString())) direct else cached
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
    private val preloading = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    /**
     * 预载媒体头部进磁盘缓存（下一集/当前集）：只下前 [maxBytes]，
     * 起播时首分片已在本地。清单不预载（会过期）；失败静默，
     * 绝不影响正在播的集。同 URL 并发去重。
     */
    fun preloadHead(
        context: Context,
        url: String,
        headers: Map<String, String>,
        userAgent: String,
        maxBytes: Long = 8L * 1024 * 1024,
    ) {
        if (!url.startsWith("http", true) || isManifestUrl(url)) return
        if (!preloading.add(url)) return
        val appContext = context.applicationContext
        preloadScope.launch {
            try {
                val simpleCache = get(appContext) ?: return@launch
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
            } catch (_: Throwable) {
                // 预载是优化项，任何失败都不冒泡。
            } finally {
                preloading.remove(url)
            }
        }
    }
}
