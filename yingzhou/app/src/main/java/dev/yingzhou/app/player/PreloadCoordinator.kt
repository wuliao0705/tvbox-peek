package dev.yingzhou.app.player

import android.content.Context
import dev.yingzhou.app.AppGraph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 预载三层执行器（IO 线程、限并发、去重、可取消，绝不卡主线程）。
 *
 * - 详情层：[prefetchDetailEpisode] 详情打开后预取选中集取链+头部。
 * - 下一集层：由 PlayerViewModel 延迟避开首帧后调 [prefetchEpisode]。
 * - 全局层：[warmGlobal] 空闲预热历史/收藏海报与详情（10 分钟节流）；
 *   首页/推荐组也可调 [warmPostersAndDetails] 传入当前货架条目。
 *
 * 红线：只预取无状态站源（CMS/T4/LIVE）。py/jar 取址绑播放槽位，
 * 预取会串槽/拿死链，一律不碰（与取址短缓存同一口径）。所有失败
 * 静默；用户真正点播放时 [cancelBackground] 让路给首帧。
 */
object PreloadCoordinator {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** 预载并发上限 2：再多就与正在播的分片/海报抢带宽。 */
    private val permits = Semaphore(2)
    private val inFlight = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    @Volatile private var backgroundJobs: List<Job> = emptyList()
    @Volatile private var lastGlobalWarmMs = 0L

    private val statelessKinds = setOf("CMS", "T4", "LIVE")

    fun isStateless(kind: String, pythonPath: String): Boolean =
        kind in statelessKinds && pythonPath.isBlank()

    /**
     * 预取一集：取链进短缓存 + 媒体头部进磁盘缓存。
     * [decision] 由调用方按层从 [PreloadPlanner] 取得；未启用直接返回。
     */
    fun prefetchEpisode(
        context: Context,
        sourceId: String,
        extend: String,
        flag: String,
        token: String,
        site: dev.yingzhou.app.subscription.SubscriptionSite?,
        kind: String,
        vodId: String,
        decision: PreloadPlanner.Decision,
    ): Job? {
        if (!decision.enabled || token.isBlank() || !isStateless(kind, "")) return null
        val key = "ep|$sourceId|$kind|$flag|$token"
        if (!inFlight.add(key)) return null
        val appContext = context.applicationContext
        val job = scope.launch {
            try {
                permits.withPermit {
                    val data = withTimeoutOrNull(20_000L) {
                        PlaybackSource.resolve(
                            sourceId, extend, flag, token, "", "", site, kind, vodId,
                        )
                    } ?: return@withPermit
                    PlaybackDiskCache.preloadHead(
                        appContext, data.url, data.header,
                        ExoKernel.USER_AGENT, decision.headBytes,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // 预载失败静默：正式播放时走正常取链。
            } finally {
                inFlight.remove(key)
            }
        }
        // 登记内层任务：旧版只登记外层 wrapper，cancelBackground
        // 取消 wrapper 后内层取链/头部下载仍在独立 scope 里跑，
        // 与首帧抢带宽（头部下载靠 prepare 的 cancelPreloads 兜底，
        // 取链阶段无人取消）。登记后点播/切集让路真实生效。
        backgroundJobs = backgroundJobs.filter { it.isActive } + job
        return job
    }

    /**
     * 详情层入口：读设置/网络/缓存空间做决策后预取选中集。
     * 在 IO 协程里决策（freeBytes 会开缓存目录），调用方任意线程可调。
     */
    fun prefetchDetailEpisode(
        context: Context,
        sourceId: String,
        extend: String,
        flag: String,
        token: String,
        site: dev.yingzhou.app.subscription.SubscriptionSite?,
        kind: String,
        vodId: String,
    ): Job? {
        if (token.isBlank() || !isStateless(kind, "")) return null
        val appContext = context.applicationContext
        val job = scope.launch {
            val decision = PreloadPlanner.detail(
                PreloadSettingsStore(appContext).read(),
                NetworkEnv.read(appContext),
                PlaybackDiskCache.freeBytes(appContext),
            )
            if (decision.enabled) {
                prefetchEpisode(
                    appContext, sourceId, extend, flag, token, site, kind, vodId, decision,
                )?.join()
            }
        }
        backgroundJobs = backgroundJobs.filter { it.isActive } + job
        return job
    }

    /**
     * 全局层：预热当前源历史+收藏的海报与详情。10 分钟节流，
     * 详情逐条串行（不与用户操作抢源站），海报走 Coil 队列。
     */
    fun warmGlobal(context: Context, force: Boolean = false): Job? {
        val now = System.currentTimeMillis()
        if (!force && now - lastGlobalWarmMs < 10 * 60 * 1000L) return null
        val appContext = context.applicationContext
        val job = scope.launch {
            val decision = PreloadPlanner.global(
                PreloadSettingsStore(appContext).read(),
                NetworkEnv.read(appContext),
            )
            if (!decision.enabled) return@launch
            lastGlobalWarmMs = System.currentTimeMillis()
            val sourceId = runCatching { AppGraph.library.currentSourceId() }.getOrDefault("")
            val history = runCatching { AppGraph.library.history() }.getOrDefault(emptyList())
                .filter { it.sourceId == sourceId && it.vodId.isNotBlank() }
            val favorites = runCatching { AppGraph.library.favorites() }.getOrDefault(emptyList())
                .filter { it.sourceId == sourceId && it.vodId.isNotBlank() }
            val posters = (history.map { it.vodPic } + favorites.map { it.vodPic })
                .filter { it.startsWith("http", true) }.distinct()
            val vodIds = (history.map { it.vodId } + favorites.map { it.vodId }).distinct()
            warmPostersAndDetails(appContext, posters, vodIds, decision)
        }
        backgroundJobs = backgroundJobs.filter { it.isActive } + job
        return job
    }

    /**
     * 货架预热（首页/推荐组接入点）：传入可见海报 URL 与条目 id，
     * 按全局层决策限量预热。详情只预热当前源（repo.detail 口径），
     * 跨源条目只热海报，调用方传 id 时须保证同源。
     */
    suspend fun warmPostersAndDetails(
        context: Context,
        posterUrls: List<String>,
        vodIds: List<String>,
        decision: PreloadPlanner.Decision,
    ) {
        if (!decision.enabled) return
        val appContext = context.applicationContext
        if (decision.warmPosters) {
            // Coil 单例队列：与 AsyncImage 同缓存，预热后上屏直接命中。
            runCatching {
                val loader = coil.Coil.imageLoader(appContext)
                // 预热上限 12 张：24 张海报同时入队会与当前页可见图
                // 抢图床并发（每主机 12）与解码，预热反拖首屏。
                posterUrls.filter { it.startsWith("http", true) }.distinct()
                    .take(12).forEach { url ->
                        loader.enqueue(
                            coil.request.ImageRequest.Builder(appContext).data(url)
                                .size(360, 540).crossfade(false).build(),
                        )
                    }
            }
        }
        if (decision.warmCount <= 0) return
        for (vodId in vodIds.filter { it.isNotBlank() }.distinct().take(decision.warmCount)) {
            permits.withPermit {
                // 详情进 ContentRepository 短缓存，点开详情/播放免重拉。
                runCatching {
                    withTimeoutOrNull(15_000L) { AppGraph.content.detail(vodId) }
                }
            }
            // 条目间让一让，别把源站打满影响用户当前操作。
            delay(300)
        }
    }

    /** 用户点播放/切集：取消详情层与全局层后台任务 + 头部下载，让路首帧。 */
    fun cancelBackground() {
        backgroundJobs.forEach { it.cancel() }
        backgroundJobs = emptyList()
        PlaybackDiskCache.cancelPreloads()
    }
}
