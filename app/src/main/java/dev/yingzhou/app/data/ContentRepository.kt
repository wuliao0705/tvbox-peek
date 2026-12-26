package dev.yingzhou.app.data

import dev.yingzhou.app.python.PythonBridge
import dev.yingzhou.app.python.PythonSourceRepository
import dev.yingzhou.app.subscription.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext

enum class SourceKind { CMS, PYTHON, JAR, T4, LIVE, JS, UNSUPPORTED }

/** Interface -> child source -> content. Playback owns an immutable independent snapshot. */
class ContentRepository(private val settings: SettingsStore, val cms: CmsRepository,
    val python: PythonSourceRepository, private val bridge: PythonBridge) {
    val subscriptions = SubscriptionRepository(settings.applicationContext, settings, python)
    val local: LocalSourceStore by lazy { LocalSourceStore.get(settings.applicationContext) }
    val jar = dev.yingzhou.app.jar.JarSourceRepository(settings.applicationContext, subscriptions, bridge)
    val rule = dev.yingzhou.app.subscription.rule.RuleSourceRepository(subscriptions)
    private val http = HttpSourceRepository(subscriptions, settings.applicationContext)
    private val live = LiveSourceRepository(subscriptions)
    private val drpy = dev.yingzhou.app.subscription.drpy.DrpySourceRepository()

    suspend fun awaitReady() { subscriptions.awaitLoaded(); local.awaitLoaded() }
    fun localSelected(): LocalSource? = local.state.value.entries.firstOrNull { it.id == settings.activeCustomSourceId }
    fun selectedSite(): SubscriptionSite? {
        if (settings.activeSubscriptionSiteId.isNotBlank()) return subscriptions.site()
        if (settings.activeInterfaceId != "local") return null
        return localSelected()?.let(local::siteOf)
    }
    private fun selected(): SubscriptionSite? {
        val site = selectedSite()
        if (settings.activeSubscriptionSiteId.isNotBlank() && site == null) throw YingzhouException("当前接口站点已不存在，请重新选择")
        return site
    }
    /** JAR/直播/T4 必须有选中站点；状态不一致时给可操作提示，不裸 NPE。 */
    private fun requireSelected(): SubscriptionSite = selected()
        ?: throw YingzhouException("当前站源已失效，请重新选择", "在接口管理重新选择站源后再试。")
    private fun kindOf(kind: AdapterKind?): SourceKind? = when (kind) {
        AdapterKind.CATVOD -> SourceKind.JAR
        AdapterKind.REMOTE_PYTHON -> SourceKind.PYTHON
        AdapterKind.CMS_JSON, AdapterKind.CMS_XML -> SourceKind.CMS
        AdapterKind.T4, AdapterKind.CAT_NODE, AdapterKind.EMBY -> SourceKind.T4
        AdapterKind.LIVE_M3U, AdapterKind.LIVE_TXT -> SourceKind.LIVE
        AdapterKind.JAVASCRIPT -> SourceKind.JS
        AdapterKind.UNKNOWN, AdapterKind.IDJ_PLUGIN, AdapterKind.REX_WIDGET -> SourceKind.UNSUPPORTED
        null -> null
    }
    val activeKind: SourceKind? get() = when {
        settings.activeSubscriptionSiteId.isNotBlank() -> kindOf(subscriptions.site()?.kind) ?: SourceKind.UNSUPPORTED
        settings.activeInterfaceId != "local" -> null
        settings.hasSource -> SourceKind.PYTHON
        settings.activeCustomSourceId.isNotBlank() -> when (localSelected()?.kind) {
            LocalSourceKind.PYTHON -> SourceKind.PYTHON
            LocalSourceKind.HTTP -> kindOf(localSelected()?.httpKind)
            LocalSourceKind.JS -> SourceKind.JS
            null -> null
        }
        settings.hasCms -> SourceKind.CMS
        else -> null
    }
    fun describeActive(): String {
        val selected = selectedSite()
        if (selected != null) return if (selected.groupId == "local") "${FriendlySourceName.of(local.groupName(), "自定义接口")} · ${FriendlySourceName.of(selected.name)}"
            else "${FriendlySourceName.of(subscriptions.config(selected).label, "当前接口")} · ${FriendlySourceName.of(selected.name)}"
        if (settings.activeInterfaceId != "local") return "当前接口待选择站源"
        if (settings.hasSource) return FriendlySourceName.of(local.recordByPath(settings.activeSourcePath)?.name
            ?: settings.activeSourcePath)
        return if (settings.hasCms) "CMS 接口" else "选择站源"
    }
    private suspend fun requireSource(): SourceKind { awaitReady(); return activeKind
        ?: throw YingzhouException("还没有选择站源", "在接口管理添加链接，或在自定义站源导入文件。") }
    private fun unsupported(): Nothing = throw YingzhouException("已识别此脚本，当前运行器尚未启用", "该脚本仍保留在自定义接口中，可编辑或更换。")
    private suspend fun pyPath(): String = selected()?.takeIf { it.kind == AdapterKind.REMOTE_PYTHON }
        ?.let { subscriptions.pythonPath(it) } ?: settings.activeSourcePath
    /** drpy 脚本路径：订阅站远程下载缓存，本地 JS 源用导入文件路径。 */
    suspend fun jsScriptPath(site: SubscriptionSite? = selected()): String =
        site?.takeIf { it.kind == AdapterKind.JAVASCRIPT }
            ?.let { subscriptions.jsPath(it) }
            ?: localSelected()?.takeIf { it.kind == LocalSourceKind.JS }?.path
            ?: throw YingzhouException("drpy 脚本不存在，请重新选择 JS 站源")
    private fun jsExtend(): String =
        selected()?.extend ?: localSelected()?.extString ?: settings.sourceExtend
    private fun pyExtend(): String {
        val raw = selected()?.extend ?: local.recordByPath(settings.activeSourcePath)?.extString ?: settings.sourceExtend
        // 网盘一键登录凭据分发：源名命中某网盘时，把已登录凭据合并进 extend（源级配置优先）。
        val sourceName = selected()?.name
            ?: local.recordByPath(settings.activeSourcePath)?.name
            ?: settings.activeSourcePath.substringAfterLast('/')
        val needed = dev.yingzhou.app.cloudpan.CloudPanCredentialDistributor.providersForSource(sourceName)
        if (needed.isEmpty()) return raw
        return dev.yingzhou.app.cloudpan.CloudPanCredentialDistributor.distribute(
            raw, dev.yingzhou.app.cloudpan.CloudPanStore(settings.applicationContext), needed)
    }

    /** JAR 分支统一分发：XBPQ/XYQ 规则站规则先行、失败回退 jar；其余 csp 站直走 jar。 */
    private suspend fun <T> jarOrRule(
        site: SubscriptionSite,
        coreEmpty: (T) -> Boolean,
        emptyIsLegit: Boolean,
        ruleCall: suspend (dev.yingzhou.app.subscription.rule.RuleEngine) -> T,
        jarCall: suspend () -> T,
    ): T = if (!site.isRuleSite) jarCall() else dev.yingzhou.app.subscription.rule.ruleFirst(
        site, coreEmpty, emptyIsLegit, { ruleCall(rule.engine(site)) }, jarCall,
    )

    // 列表/搜索短缓存 + 在途去重：切分类来回、筛选回切、板块预取后点进
    // 分类、详情预热与点开并发，旧版全部重拉一遍（慢源一次数秒）。
    // 60 秒内同源同参直接命中；空结果不缓存（可能是瞬时失败伪装）；
    // 显式刷新/重试走 force 绕过。请求跑在自有 IO 作用域：某个调用方
    // 取消（切分类/预热超时）不会连带取消共享同一请求的其它调用方。
    private val requestScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private data class PageEntry(val data: PageData, val atMs: Long)
    private val pageCache = object : LinkedHashMap<String, PageEntry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PageEntry>?) = size > 32
    }
    private val pageInFlight = mutableMapOf<String, Deferred<PageData>>()
    private val detailInFlight = mutableMapOf<String, Deferred<Vod?>>()

    private fun pageKey(op: String, vararg parts: String): String =
        (listOf(settings.sourceFingerprint(), op) + parts).joinToString("|")

    private suspend fun pageRequest(
        key: String, force: Boolean, block: suspend () -> PageData,
    ): PageData {
        if (!force) synchronized(pageCache) {
            pageCache[key]?.takeIf { System.currentTimeMillis() - it.atMs < PAGE_CACHE_TTL_MS }
                ?.let { return it.data }
        }
        val deferred = synchronized(pageInFlight) {
            pageInFlight[key] ?: requestScope.async { block() }.also { pageInFlight[key] = it }
        }
        try {
            val result = deferred.await()
            if (result.list.isNotEmpty()) synchronized(pageCache) {
                pageCache[key] = PageEntry(result, System.currentTimeMillis())
            }
            return result
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // 弱网/离线兜底（优化27-C）：非显式刷新时，30 分钟内的旧列表
            // 先给用户看（横幅会说明网络状态），不白屏；显式刷新失败
            // 必须如实报错，不拿旧数据冒充刷新成功。
            if (!force) synchronized(pageCache) {
                pageCache[key]?.takeIf {
                    System.currentTimeMillis() - it.atMs < STALE_CACHE_MS
                }?.let { stale ->
                    dev.yingzhou.app.diagnostics.AppLog.record(
                        "缓存", "列表回退旧缓存", level = "WARN",
                        detail = "新请求失败，展示 ${(
                            System.currentTimeMillis() - stale.atMs) / 1000} 秒前的列表")
                    return stale.data
                }
            }
            throw failure
        } finally {
            synchronized(pageInFlight) {
                if (pageInFlight[key] === deferred && deferred.isCompleted) pageInFlight.remove(key)
            }
        }
    }

    // 分发统一切 IO：各源的 JSON→模型解析（TvBoxJson/parseList）旧版在
    // 调用方线程（viewModelScope 主线程）执行，大列表解析直接掉帧。
    suspend fun home(): HomeData = withContext(Dispatchers.IO) {
        when (requireSource()) {
            SourceKind.CMS, SourceKind.T4 -> selected()?.let { http.home(it) } ?: cms.home()
            SourceKind.PYTHON -> python.home(pyPath(), pyExtend())
            SourceKind.JAR -> requireSelected().let { site -> jarOrRule<HomeData>(site, { it.classes.isEmpty() && it.list.isEmpty() }, false, { it.home() }, { jar.home(site) }) }
            SourceKind.LIVE -> live.home(requireSelected())
            SourceKind.JS -> drpy.home(jsScriptPath(), jsExtend())
            SourceKind.UNSUPPORTED -> unsupported()
        }
    }
    suspend fun category(
        typeId: String, page: Int, filters: Map<String, String> = emptyMap(), force: Boolean = false,
    ): PageData {
        val kind = requireSource()
        val cleanFilters = filters.filterValues { it.isNotBlank() }
        val key = pageKey("category", typeId, page.toString(),
            cleanFilters.toSortedMap().entries.joinToString(",") { "${it.key}=${it.value}" })
        return pageRequest(key, force) {
            when (kind) {
                SourceKind.CMS, SourceKind.T4 -> selected()?.let { http.category(it, typeId, page, filters) } ?: cms.category(typeId, page)
                SourceKind.PYTHON -> python.category(pyPath(), pyExtend(), typeId, page, filters)
                SourceKind.JAR -> requireSelected().let { site -> jarOrRule<PageData>(site, { it.list.isEmpty() }, true, { it.category(typeId, page, filters) }, { jar.category(site, typeId, page, filters) }) }
                SourceKind.LIVE -> live.category(requireSelected(), typeId, page)
                SourceKind.JS -> drpy.category(jsScriptPath(), jsExtend(), typeId, page)
                SourceKind.UNSUPPORTED -> unsupported()
            }
        }
    }
    suspend fun search(keyword: String, page: Int = 1, force: Boolean = false): PageData {
        val kind = requireSource()
        val key = pageKey("search", keyword.trim(), page.toString())
        return pageRequest(key, force) {
            when (kind) {
                SourceKind.CMS, SourceKind.T4 -> selected()?.let { http.search(it, keyword, page) } ?: cms.search(keyword, page)
                SourceKind.PYTHON -> python.search(pyPath(), pyExtend(), keyword, page)
                SourceKind.JAR -> requireSelected().let { site -> jarOrRule<PageData>(site, { it.list.isEmpty() }, true, { it.search(keyword, page) }, { jar.search(site, keyword, page) }) }
                SourceKind.LIVE -> live.search(requireSelected(), keyword, page)
                SourceKind.JS -> drpy.search(jsScriptPath(), jsExtend(), keyword, page)
                SourceKind.UNSUPPORTED -> unsupported()
            }
        }
    }
    // 详情短缓存：详情页刚拉过，点播放又串行重拉一遍是起播慢的大头。
    // 3 分钟内同站源同条目直接命中；选集 token 过期风险由取址失败换线兜底。
    private data class DetailEntry(val vod: Vod, val atMs: Long)
    private val detailCache = object : LinkedHashMap<String, DetailEntry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, DetailEntry>?) = size > 24
    }

    suspend fun detail(vodId: String): Vod? {
        val kind = requireSource()
        // 优化23：键带源指纹（接口签名/源文件版本/extend 哈希，与列表
        // 缓存 pageKey 同口径）。旧键只有站点 id：接口更新换了 api/ext
        // 后 3 分钟内仍回旧详情（旧选集 token），点播拿过期地址。
        val cacheKey = listOf(
            kind.name,
            settings.sourceFingerprint(),
            settings.activeSubscriptionSiteId,
            settings.activeInterfaceId,
            settings.activeCustomSourceId,
            settings.activeSourcePath,
            vodId,
        ).joinToString("|")
        synchronized(detailCache) {
            detailCache[cacheKey]?.takeIf {
                System.currentTimeMillis() - it.atMs < DETAIL_CACHE_TTL_MS
            }?.let { return it.vod }
        }
        // 在途去重：详情预热、详情页、点播放三处并发拉同一条目时只发一次；
        // 自有作用域保证预热超时取消不连带详情页的等待。
        val deferred = synchronized(detailInFlight) {
            detailInFlight[cacheKey] ?: requestScope.async {
                when (kind) {
                    SourceKind.CMS, SourceKind.T4 -> selected()?.let { http.detail(it, vodId) } ?: cms.detail(vodId)
                    SourceKind.PYTHON -> python.detail(pyPath(), pyExtend(), vodId)
                    SourceKind.JAR -> requireSelected().let { site -> jarOrRule<Vod?>(site, { it == null }, false, { it.detail(vodId) }, { jar.detail(site, vodId) }) }
                    SourceKind.LIVE -> live.detail(requireSelected(), vodId)
                    SourceKind.JS -> drpy.detail(jsScriptPath(), jsExtend(), vodId)
                    SourceKind.UNSUPPORTED -> unsupported()
                }
            }.also { detailInFlight[cacheKey] = it }
        }
        try {
            val vod = deferred.await()
            if (vod != null) synchronized(detailCache) {
                detailCache[cacheKey] = DetailEntry(vod, System.currentTimeMillis())
            }
            return vod
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // 弱网兜底同列表：30 分钟内旧详情先展示，选集 token 过期
            // 由取址失败换线兜底；无旧缓存如实抛错。
            synchronized(detailCache) {
                detailCache[cacheKey]?.takeIf {
                    System.currentTimeMillis() - it.atMs < STALE_CACHE_MS
                }?.let { return it.vod }
            }
            throw failure
        } finally {
            synchronized(detailInFlight) {
                if (detailInFlight[cacheKey] === deferred && deferred.isCompleted) {
                    detailInFlight.remove(cacheKey)
                }
            }
        }
    }
    suspend fun player(flag: String, id: String): PlayerData = when (requireSource()) {
        SourceKind.PYTHON -> python.player(pyPath(), pyExtend(), flag, id)
        SourceKind.JAR -> requireSelected().let { site -> jarOrRule<PlayerData>(site, { it.url.isBlank() }, false, { it.player(flag, id) }, { jar.player(site, flag, id) }) }
        SourceKind.T4 -> http.player(requireSelected(), flag, id)
        SourceKind.LIVE -> live.player(requireSelected(), id)
        SourceKind.CMS -> selected()?.let { http.player(it, flag, id) } ?: PlayerData(url = id)
        SourceKind.JS -> drpy.player(jsScriptPath(), jsExtend(), flag, id)
        SourceKind.UNSUPPORTED -> unsupported()
    }
    suspend fun pythonStatus(): String = python.ping()

    /**
     * 优化56-路D：系统内存紧张时清可重建短缓存（列表 32 条 + 详情
     * 24 条，直播大列表单条可达数千频道）。只清已完成结果，在途
     * 请求不动（清了等待方仍能拿到结果并回填）；下次访问重拉，
     * 不影响正确性。由 YingzhouApp.onTrimMemory 按 MemoryTrimRules 调。
     */
    fun clearTransientCaches() {
        synchronized(pageCache) { pageCache.clear() }
        synchronized(detailCache) { detailCache.clear() }
    }

    private companion object {
        const val DETAIL_CACHE_TTL_MS = 3 * 60 * 1000L
        const val PAGE_CACHE_TTL_MS = 60 * 1000L
        /** 失败回退旧缓存的最大年龄（优化27-C）。 */
        const val STALE_CACHE_MS = 30 * 60 * 1000L
    }
}
