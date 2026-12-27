package dev.yingzhou.app.subscription

import android.content.Context
import dev.yingzhou.app.data.SettingsStore
import dev.yingzhou.app.data.YingzhouException
import dev.yingzhou.app.python.PythonSourceRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipFile

data class SubscriptionState(
    val configs: List<SubscriptionConfig> = emptyList(),
    val selectedConfigId: String = "local",
    val selectedSiteId: String = "",
    val lastChildren: Map<String, String> = emptyMap(),
    /** 配置 id -> 最近使用戳，切换列表按此倒序（见 ConfigRecentUseRules）。 */
    val lastUsedAt: Map<String, Long> = emptyMap(),
    val errors: Map<String, String> = emptyMap(),
    val revision: Long = 0,
    val loaded: Boolean = false,
    /** 历史配置快照（更新/回滚前自动存，见 ConfigImportPreflightRules）。 */
    val history: List<ConfigSnapshotMeta> = emptyList(),
    /** 索引损坏隔离提示（优化23）：丢了几条/原文件已备份，不静默少接口。 */
    val indexWarning: String = "",
)

/** 历史配置快照元信息；完整 raw 存 subscriptions/history/<snapshotId>.json。 */
data class ConfigSnapshotMeta(
    val snapshotId: String, val configId: String, val label: String,
    val url: String, val siteCount: Int, val savedAt: Long,
)

/** Named interfaces own child sites; selection never owns a playback resource lease. */
class SubscriptionRepository(private val context: Context, private val settings: SettingsStore,
    private val python: PythonSourceRepository) {
    private val dir = File(context.filesDir, "subscriptions")
    private val historyDir = File(dir, "history")
    private val index = File(dir, "index.json")
    private val mutex = Mutex()
    private val guard = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(SubscriptionState())
    val state: StateFlow<SubscriptionState> = _state.asStateFlow()
    val resources = ResourceCache(File(dir, "resources"))
    // A site captured by a player must continue resolving its original parent after edits/removal.
    private val owners = java.util.Collections.synchronizedMap(
        java.util.WeakHashMap<SubscriptionSite, SubscriptionConfig>())
    private var payloads = emptyMap<String, String>()
    /** 索引损坏/丢条：启动禁止回写覆盖原文件，避免接口永久丢失。 */
    @Volatile private var indexDamaged = false
    private val loaded = scope.async {
        mutex.withLock {
            val restored = readIndex().copy(history = loadHistory())
            synchronized(guard) { publish(restored) }
            if (!indexDamaged) persistLatest()
        }
    }
    suspend fun awaitLoaded() { loaded.await() }

    /** 导入取消标记：editDocument 持 mutex 全程，标记在锁内清零、镜像循环
     *  每跳检查。只掐在飞 call 不够——下一镜像的 download() 会复位传输层
     *  取消标记继续转；猫源展开（libnode/bundle 下载）不在传输层，也要掐。 */
    @Volatile private var importCancelRequested = false

    /** 取消正在进行的接口导入下载（返回键/取消键真退出，不等镜像阶梯转完）。 */
    fun cancelActiveDownloads() {
        importCancelRequested = true
        resources.cancelActiveDownloads()
        dev.yingzhou.app.catnode.CatNodeRuntime.cancelActiveDownloads()
    }
    fun all(): List<SubscriptionConfig> = _state.value.configs

    // 优化23：站点表/索引按 configs 列表引用缓存。旧版 sites() 每次
    // flatMap 全部接口的全部站点，site() 再线性找——首页组合里
    // selectedSite() 每帧重组都付一遍（接口多时数百站点）。
    // publish 换新 configs 引用即自动失效；并发重建无害（结果等价）。
    @Volatile private var sitesCache: Pair<List<SubscriptionConfig>, List<SubscriptionSite>>? = null
    @Volatile private var siteIndexCache: Pair<List<SubscriptionConfig>, Map<String, SubscriptionSite>>? = null

    fun sites(): List<SubscriptionSite> {
        val configs = all()
        sitesCache?.takeIf { it.first === configs }?.let { return it.second }
        val sites = configs.flatMap { it.sites }
        sitesCache = configs to sites
        return sites
    }

    fun site(id: String = settings.activeSubscriptionSiteId): SubscriptionSite? {
        val configs = all()
        val index = siteIndexCache?.takeIf { it.first === configs }?.second ?: run {
            // 重复 id 保留先出现者，与旧 firstOrNull 口径一致。
            val built = LinkedHashMap<String, SubscriptionSite>()
            for (site in sites()) built.putIfAbsent(site.id, site)
            siteIndexCache = configs to built
            built
        }
        return index[id]
    }
    fun config(site: SubscriptionSite): SubscriptionConfig =
        all().firstOrNull { it.id == site.groupId && it.sites.any { child -> child === site } }
            ?: owners[site] ?: all().firstOrNull { it.id == site.groupId } ?: throw YingzhouException("接口已不存在")
    fun selectedConfigId(): String = site()?.groupId
        ?: _state.value.selectedConfigId.takeIf { settings.activeSubscriptionSiteId.isNotBlank() || _state.value.selectedSiteId.isBlank() }
        ?: "local"
    fun select(id: String) = synchronized(guard) {
        val child = site(id) ?: throw YingzhouException("站点已不存在，请更新接口")
        if (!child.runtimeSupported) throw YingzhouException(
            child.unsupportedReason.ifBlank { "此站点已识别，运行适配尚未支持" })
        val s = _state.value
        publish(s.copy(selectedConfigId = child.groupId, selectedSiteId = id,
            lastChildren = s.lastChildren + (child.groupId to id),
            lastUsedAt = ConfigRecentUseRules.touched(s.lastUsedAt, child.groupId, System.currentTimeMillis()),
            revision = s.revision + 1))
        persistAsync()
    }
    fun selectConfig(id: String) = synchronized(guard) {
        if (id == "local") { deactivate(); return@synchronized }
        val s = _state.value
        val c = s.configs.firstOrNull { it.id == id } ?: throw YingzhouException("接口已不存在")
        val child = preferred(c, s.lastChildren[id])
        publish(s.copy(selectedConfigId = id, selectedSiteId = child?.id.orEmpty(),
            lastChildren = if (child == null) s.lastChildren else s.lastChildren + (id to child.id),
            lastUsedAt = ConfigRecentUseRules.touched(s.lastUsedAt, id, System.currentTimeMillis()),
            revision = s.revision + 1))
        persistAsync()
    }
    fun deactivate() = synchronized(guard) {
        val s = _state.value
        publish(s.copy(selectedConfigId = "local", selectedSiteId = "", revision = s.revision + 1))
        persistAsync()
    }
    private fun preferred(c: SubscriptionConfig, last: String?): SubscriptionSite? =
        c.sites.firstOrNull { it.id == last && it.runtimeSupported && !it.needsPanConfig && !it.missingSpider }
            ?: c.sites.filter { it.runtimeSupported }.minByOrNull { it.defaultRank }
    private fun publish(s: SubscriptionState) {
        s.configs.forEach { c ->
            // Values must not retain the weak keys; cloned child objects preserve the full snapshot.
            val snapshot = c.copy(sites = c.sites.map { it.copy() })
            c.sites.forEach { child -> if (!owners.containsKey(child)) owners[child] = snapshot }
        }
        settings.activeInterfaceId = s.selectedConfigId
        settings.activeSubscriptionSiteId = s.selectedSiteId
        settings.activeSubscriptionSignature = s.configs.firstOrNull { it.id == s.selectedConfigId }?.let {
            SubscriptionParser.hash(it.url + "\n" + it.raw.toString())
        }.orEmpty()
        settings.subscriptionRevision = s.revision
        _state.value = s
    }
    private fun persistAsync() { scope.launch { loaded.await(); mutex.withLock { persistLatest() } } }
    suspend fun flush() { awaitLoaded(); mutex.withLock { persistLatest() } }
    private fun persistLatest() {
        // 索引损坏时后台快照回写会把子集状态盖掉原索引、接口永久丢失；
        // 只有用户显式增删改（直走 writeIndex）才允许覆盖，原文件已有 .bak。
        if (indexDamaged) return
        val s = synchronized(guard) { _state.value }; writeIndex(s)
    }

    suspend fun importUrl(url: String, label: String = ""): SubscriptionConfig {
        awaitLoaded()
        return edit("", label, url)
    }
    suspend fun update(id: String): SubscriptionConfig {
        awaitLoaded()
        // 接口插件同步进来的配置不在接口管理直接更新：去插件中心更新/回退
        // 插件本身，同步桥会把新内容落进来（历史快照仍在此仓）。
        if (id.startsWith("yzplugin-")) throw SubscriptionFailure("插件", "PLUGIN_MANAGED",
            "此接口为旧插件同步留下的配置，插件模式已删；请在配置管理删除后用链接/文件重新导入")
        val c = all().firstOrNull { it.id == id } ?: throw YingzhouException("接口已不存在")
        if (c.importedFromFile) throw SubscriptionFailure("文件", "FILE_RESELECT", "此配置来自文件，请重新选择文件更新")
        return edit(id, c.label, c.url)
    }
    suspend fun rename(id: String, label: String): SubscriptionConfig {
        awaitLoaded()
        return withContext(Dispatchers.IO) { mutex.withLock {
            synchronized(guard) {
                val s = _state.value
                val c = s.configs.firstOrNull { it.id == id } ?: throw YingzhouException("接口已不存在")
                val next = c.copy(label = checkedLabel(label))
                val changed = s.copy(configs = s.configs.map { if (it.id == id) next else it }, revision = s.revision + 1)
                writeIndex(changed); publish(changed); next
            }
        } }
    }
    suspend fun importFile(bytes: ByteArray, label: String, id: String = "", baseUrl: String = ""): SubscriptionConfig {
        awaitLoaded()
        if (bytes.size > SubscriptionDocument.MAX_BYTES) throw SubscriptionFailure("读取", "TOO_LARGE", "配置超过8 MiB大小限制")
        val old = all().firstOrNull { it.id == id }
        if (id.isNotBlank() && old?.importedFromFile != true)
            throw SubscriptionFailure("文件", "INVALID_TARGET", "只能替换已有文件配置")
        val origin = old?.url ?: "file:///subscriptions/${java.util.UUID.randomUUID()}/config.json"
        // Replacing a file must retain its original resource origin unless explicitly changed.
        val rawBase = SubscriptionUrls.cleanInput(baseUrl).ifBlank { old?.baseUrl ?: origin }
        val base = if (rawBase == origin) origin else SubscriptionUrls.normalize(rawBase)
            ?.takeIf { SubscriptionUrls.isHttp(it) }
            ?: throw SubscriptionFailure("地址", "INVALID_URL", "资源基址须为完整HTTP(S)地址")
        return editDocument(id, label, origin, SubscriptionDownload(bytes, base))
    }
    suspend fun edit(id: String, label: String, url: String): SubscriptionConfig = editDocument(id, label, url, null)

    /**
     * 接口/站点插件同步入口：稳定 configId 覆盖同一份配置，内容走与文件
     * 导入相同的解析/预检/快照链路（覆盖前存历史、空配置拒绝旧配置保留），
     * 不与手动接口管理冲突。url 为 plugin:// 身份，baseUrl 为真实资源基址。
     */
    suspend fun importPluginConfig(configId: String, label: String, url: String,
        baseUrl: String, bytes: ByteArray): SubscriptionConfig {
        awaitLoaded()
        require(configId.startsWith("yzplugin-")) { "插件配置 id 无效" }
        if (bytes.size > SubscriptionDocument.MAX_BYTES)
            throw SubscriptionFailure("读取", "TOO_LARGE", "配置超过8 MiB大小限制")
        return editDocument(configId, label, url, SubscriptionDownload(bytes, baseUrl))
    }
    private suspend fun editDocument(id: String, label: String, url: String, document: SubscriptionDownload?): SubscriptionConfig {
        awaitLoaded()
        return withContext(Dispatchers.IO) { mutex.withLock {
            // 新一次导入/更新开始（已拿到锁，旧导入必已退出）：清取消标记。
            importCancelRequested = false
            // 猫源展开代次在导入开始时捕获：展开排队等猫源 mutex 期间
            // 用户取消，catalog 拿到锁即抛取消，不把 90 秒展开跑完。
            val catGeneration = dev.yingzhou.app.catnode.CatNodeRuntime
                .currentCancelGeneration()
            var stage = "地址"
            try {
                // 粘贴清洗（整段文字/全角/零宽/换行）+ 中文域名规范化后再校验与下载
                val target = if (document == null) SubscriptionUrls.normalize(SubscriptionUrls.cleanInput(url))
                    ?.takeIf { SubscriptionUrls.isHttp(it) }
                    ?: throw SubscriptionFailure(stage, "INVALID_URL", "地址须为完整的HTTP(S)链接，请检查空格与拼写")
                else url.trim()
                if (all().any { it.id != id && (SubscriptionUrls.normalize(it.url) ?: it.url) == target })
                    throw SubscriptionFailure("重复", "DUPLICATE", "该地址已存在，请编辑或更新已有接口")
                val name = checkedLabel(label)
                stage = "下载"
                val downloaded = document ?: run {
                    // 猫源地址导入即走镜像阶梯：9280 TLS 被掐、raw 国内断连时
                    // 逐镜像重试（kstore 双域名/jsDelivr/gh 代理），原链优先。
                    var last: Exception? = null; var got: SubscriptionDownload? = null
                    for (candidate in CatNodeSource.mirrorUrls(target)) {
                        // 取消必须真停：旧版 catch(Exception) 把 CancellationException
                        // 也吞了继续试下一个镜像，导入一直转、返回键没反应。
                        // 标记与协程双查：只掐 call 时下一镜像会复位传输层标记。
                        if (importCancelRequested) throw CancellationException("导入已取消")
                        currentCoroutineContext().ensureActive()
                        try { got = resources.download(candidate, emptyMap(),
                            SubscriptionDocument.MAX_BYTES, useMirrors = false); break }
                        catch (e: CancellationException) { throw e }
                        catch (e: Exception) {
                            last = e
                            // 超限换镜像还是同一份文件，不再逐个试满阶梯。
                            if ((e as? SubscriptionFailure)?.code == "TOO_LARGE") break
                        }
                    }
                    if (importCancelRequested) throw CancellationException("导入已取消")
                    currentCoroutineContext().ensureActive()
                    got ?: throw (last ?: SubscriptionFailure("下载", "CONNECTION", "下载失败"))
                }
                val bytes = downloaded.bytes
                stage = "格式"
                val parsed = SubscriptionParser.parse(downloaded.url, downloaded.text(), name).copy(
                    id = SubscriptionParser.hash(target).take(24), url = target, importedFromFile = document != null)
                if (document != null) {
                    if (parsed.sites.any { child ->
                        (child.api.startsWith("file:") && child.raw.optString("yzPlaylistText").isBlank()) ||
                            (child.spider.isNotBlank() && ResourceSpec.parse(downloaded.url, child.spider).url.startsWith("file:")) ||
                            ((child.raw.opt("ext") as? String)?.let { ext ->
                                ext.isNotBlank() && !ext.trimStart().startsWith("{") && !ext.trimStart().startsWith("[") &&
                                    !ext.contains("://") && (ext.startsWith(".") || ext.contains('/') || ext.substringBefore('?').endsWith(".json")) &&
                                    SubscriptionParser.resolve(downloaded.url, ext).startsWith("file:")
                            } == true)
                    }) throw SubscriptionFailure("格式", "FILE_BASE_REQUIRED", "文件包含相对资源，请填写原配置HTTP(S)资源基址")
                    parsed.sites.forEach { child ->
                        child.raw.optString("yzPlaylistText").takeIf { it.isNotBlank() }?.let {
                            SubscriptionFormats.validatePlaylist(downloaded.url, it)
                        }
                    }
                }
                // 猫源导入即展开：下载 Node 运行时（首次）+ bundle，/config 站点
                // 展开为可运行站；失败保留占位站，打开时再重试展开，不挡导入。
                var effective = parsed
                val catPlaceholders = parsed.sites.filter {
                    it.kind == AdapterKind.CAT_NODE && it.raw.optString("yzCatBundle").isBlank() }
                if (catPlaceholders.isNotEmpty()) {
                    // 解析期间按了取消就别再启动 Node 展开。
                    if (importCancelRequested) throw CancellationException("导入已取消")
                    currentCoroutineContext().ensureActive()
                    val catResult = runCatching {
                        val expandedSites = org.json.JSONArray()
                        parsed.sites.filter { it.kind != AdapterKind.CAT_NODE }
                            .forEach { expandedSites.put(it.raw) }
                        for (placeholder in catPlaceholders) {
                            val jsUrl = CatNodeSource.jsUrlOf(placeholder.api)
                            val md5 = placeholder.raw.optString("yzCatMd5")
                                .ifBlank { parsed.raw.optString("yzCatNodeMd5") }
                            val (base, catalog) = dev.yingzhou.app.catnode.CatNodeRuntime
                                .catalog(context, jsUrl, md5, catGeneration)
                            val doc = CatNodeSource.expandedDocument(base, jsUrl, md5, catalog)
                            val arr = doc.getJSONArray("sites")
                            for (i in 0 until arr.length()) expandedSites.put(arr.getJSONObject(i))
                        }
                        require(expandedSites.length() > 0) { "猫源目录为空" }
                        val root = JSONObject(parsed.raw.toString()).put("sites", expandedSites)
                        effective = SubscriptionParser.parse(target, root.toString(), name)
                            .copy(id = parsed.id, url = target, importedFromFile = document != null)
                    }
                    // 展开失败不再静默：原因落盘到配置与占位站，导入摘要可见，
                    // 占位站保留，打开时 align 重试展开。
                    if (catResult.exceptionOrNull() is CancellationException)
                        throw catResult.exceptionOrNull() as CancellationException
                    if (importCancelRequested) throw CancellationException("导入已取消")
                    currentCoroutineContext().ensureActive()
                    catResult.exceptionOrNull()?.let { failure ->
                        val reason = (failure as? dev.yingzhou.app.data.YingzhouException)?.message
                            ?: failure.message ?: "未知错误"
                        val root = JSONObject(parsed.raw.toString()).put("yzCatError", reason)
                        val sites = root.optJSONArray("sites")
                        if (sites != null) for (i in 0 until sites.length())
                            sites.optJSONObject(i)?.put("yzCatError", reason)
                        effective = SubscriptionParser.parse(target, root.toString(), name)
                            .copy(id = parsed.id, url = target, importedFromFile = document != null)
                    }
                }
                // 导入预检（Top1）：内存判定通过才允许写入正式配置；
                // 探活以配置本身拉取+解析成功为准——spider/py 站无法用普通
                // GET 探活，硬探会误杀能用的接口。空配置在此拒绝、旧配置保留。
                val preflight = dev.yingzhou.app.data.ConfigImportPreflightRules.judge(
                    dev.yingzhou.app.data.ConfigImportPreflightRules.ProbeResult(
                        siteCount = effective.sites.count {
                            it.kind != AdapterKind.LIVE_M3U && it.kind != AdapterKind.LIVE_TXT },
                        liveGroupCount = effective.liveCount,
                        sampleReachable = true,
                        liveOnly = effective.sites.isNotEmpty() &&
                            effective.liveCount == effective.sites.size,
                    ))
                if (preflight is dev.yingzhou.app.data.ConfigImportPreflightRules.Verdict.Reject)
                    throw SubscriptionFailure("预检", "PREFLIGHT_REJECT", preflight.reason)
                val stable = id.ifBlank { parsed.id }
                val next = effective.copy(id = stable, sites = effective.sites.map { child ->
                    child.copy(id = "sub:$stable:${SubscriptionParser.hash(child.key).take(20)}", groupId = stable)
                })
                // 提交前最后一查：取消落在解析/预检期间时绝不落盘，
                // 否则 UI 已报「已取消导入」配置却悄悄进来了。
                if (importCancelRequested) throw CancellationException("导入已取消")
                currentCoroutineContext().ensureActive()
                // Content-addressed payload is staged before the single index commit; old bytes stay intact.
                stage = "保存"
                // 猫源展开后的目录须落盘，否则重启又变回占位站没数据。
                val effectiveBytes = if (effective !== parsed)
                    effective.raw.toString().toByteArray() else bytes
                val payload = "${SubscriptionParser.digest(effectiveBytes)}.payload"
                if (!File(dir, payload).exists()) atomic(File(dir, payload), effectiveBytes)
                // 覆盖已有配置前先存旧快照（内容变了才存），回滚入口在接口管理。
                val replacedOld = if (id.isBlank()) null else all().firstOrNull { it.id == id }
                val snapshotMeta = replacedOld
                    ?.takeIf { it.raw.toString() != next.raw.toString() }
                    ?.let { runCatching { saveSnapshot(it) }.getOrNull() }
                synchronized(guard) {
                    val s = _state.value
                    require(id.isBlank() || s.configs.any { it.id == id })
                    val updated = if (id.isBlank()) s.configs + next else s.configs.map { if (it.id == id) next else it }
                    val child = if (s.selectedConfigId == stable) preferred(next, s.lastChildren[stable]) else null
                    val changed = s.copy(configs = updated,
                        selectedSiteId = if (s.selectedConfigId == stable) child?.id.orEmpty() else s.selectedSiteId,
                        lastChildren = if (child == null) s.lastChildren else s.lastChildren + (stable to child.id),
                        // 新导入视为刚要用、排最前好找；更新已有配置只在它正是当前配置时续戳，
                        // 免得后台刷新一个没在用的接口把它顶到当前配置前面。
                        lastUsedAt = if (id.isBlank() || s.selectedConfigId == stable)
                            ConfigRecentUseRules.touched(s.lastUsedAt, stable, System.currentTimeMillis())
                            else s.lastUsedAt,
                        errors = s.errors - stable, revision = s.revision + 1,
                        history = if (snapshotMeta == null) s.history
                            else loadHistory())
                    val oldPayloads = payloads
                    payloads = payloads + (stable to payload)
                    try { writeIndex(changed) } catch (e: Exception) { payloads = oldPayloads; throw e }
                    publish(changed)
                }
                next
            } catch (e: CancellationException) { throw e }
            catch (e: SubscriptionLineSelection) { throw e }
            catch (e: Exception) {
                val failure = SubscriptionFailure.from(e, stage)
                synchronized(guard) {
                    val s = _state.value
                    if (id.isNotBlank()) {
                        val failed = s.copy(errors = s.errors + (id to "${failure.message}；原配置已保留"))
                        runCatching { writeIndex(failed) }; _state.value = failed
                    }
                }
                throw failure
            }
        } }
    }
    /** 存一份配置快照并按保留策略清理（每配置最近 5 份）。 */
    private fun saveSnapshot(config: SubscriptionConfig): ConfigSnapshotMeta {
        historyDir.mkdirs()
        val savedAt = System.currentTimeMillis()
        val safeId = config.id.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val snapshotId = "$savedAt-$safeId"
        val json = JSONObject().put("configId", config.id).put("label", config.label)
            .put("url", config.url).put("baseUrl", config.baseUrl)
            .put("importedFromFile", config.importedFromFile)
            .put("stamp", config.updatedAt).put("savedAt", savedAt)
            .put("siteCount", config.sites.size).put("raw", config.raw)
        atomic(File(historyDir, "$snapshotId.json"), json.toString().toByteArray())
        // 每配置保留最近 5 份，超出删最旧（刚存的这份受保护）。
        val mine = loadHistory().filter { it.configId == config.id }.sortedBy { it.savedAt }
        dev.yingzhou.app.data.ConfigImportPreflightRules
            .snapshotsToPrune(mine.map { it.snapshotId }, protectedId = snapshotId)
            .forEach { File(historyDir, "$it.json").delete() }
        return ConfigSnapshotMeta(snapshotId, config.id, config.label, config.url,
            config.sites.size, savedAt)
    }

    private fun loadHistory(): List<ConfigSnapshotMeta> = runCatching {
        historyDir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull { file ->
            runCatching {
                val o = JSONObject(file.readText())
                ConfigSnapshotMeta(file.name.removeSuffix(".json"), o.getString("configId"),
                    o.optString("label"), o.optString("url"), o.optInt("siteCount"),
                    o.optLong("savedAt"))
            }.getOrNull()
        }.sortedByDescending { it.savedAt }
    }.getOrDefault(emptyList())

    /** 回滚到历史快照：回滚前先存当前快照（可反悔），配置已被删则重新加回。 */
    suspend fun rollback(snapshotId: String): SubscriptionConfig {
        awaitLoaded()
        return withContext(Dispatchers.IO) { mutex.withLock {
            val file = File(historyDir, "${snapshotId.replace(Regex("[^A-Za-z0-9_-]"), "_")}.json")
            if (!file.exists()) throw SubscriptionFailure("回滚", "SNAPSHOT_GONE", "这份历史配置已不存在")
            val o = JSONObject(file.readText())
            val configId = o.getString("configId")
            val restored = SubscriptionParser.parse(
                o.optString("baseUrl").ifBlank { o.getString("url") },
                o.getJSONObject("raw").toString(), o.optString("label"), o.optLong("stamp"),
            ).copy(id = configId, url = o.getString("url"),
                importedFromFile = o.optBoolean("importedFromFile"))
            val next = restored.copy(sites = restored.sites.map { child ->
                child.copy(id = "sub:$configId:${SubscriptionParser.hash(child.key).take(20)}",
                    groupId = configId)
            })
            val current = all().firstOrNull { it.id == configId }
            current?.takeIf { it.raw.toString() != next.raw.toString() }
                ?.let { runCatching { saveSnapshot(it) }.getOrNull() }
            val bytes = next.raw.toString().toByteArray()
            val payload = "${SubscriptionParser.digest(bytes)}.payload"
            if (!File(dir, payload).exists()) atomic(File(dir, payload), bytes)
            synchronized(guard) {
                val s = _state.value
                val updated = if (s.configs.any { it.id == configId })
                    s.configs.map { if (it.id == configId) next else it } else s.configs + next
                val child = if (s.selectedConfigId == configId)
                    preferred(next, s.lastChildren[configId]) else null
                val changed = s.copy(configs = updated,
                    selectedSiteId = if (s.selectedConfigId == configId)
                        child?.id.orEmpty() else s.selectedSiteId,
                    lastChildren = if (child == null) s.lastChildren
                        else s.lastChildren + (configId to child.id),
                    lastUsedAt = ConfigRecentUseRules.touched(
                        s.lastUsedAt, configId, System.currentTimeMillis()),
                    errors = s.errors - configId, revision = s.revision + 1,
                    history = loadHistory())
                val oldPayloads = payloads
                payloads = payloads + (configId to payload)
                try { writeIndex(changed) } catch (e: Exception) { payloads = oldPayloads; throw e }
                publish(changed)
            }
            next
        } }
    }

    suspend fun remove(id: String) {
        awaitLoaded()
        withContext(Dispatchers.IO) { mutex.withLock {
            synchronized(guard) {
                val s = _state.value
                require(s.configs.any { it.id == id }) { "接口已不存在" }
                val remaining = s.configs.filterNot { it.id == id }
                val affected = s.selectedConfigId == id || s.configs.firstOrNull { it.id == id }?.sites?.any { it.id == settings.activeSubscriptionSiteId } == true
                val fallback = if (affected) remaining.firstOrNull { preferred(it, s.lastChildren[it.id]) != null } else null
                val child = fallback?.let { preferred(it, s.lastChildren[it.id]) }
                val changed = s.copy(configs = remaining,
                    selectedConfigId = if (affected) fallback?.id ?: "local" else s.selectedConfigId,
                    selectedSiteId = if (affected) child?.id.orEmpty() else s.selectedSiteId,
                    lastChildren = (s.lastChildren - id).let { if (child == null) it else it + (child.groupId to child.id) },
                    // 删掉的配置戳一并清掉；自动顶上的回退配置成为当前配置，续戳排最前。
                    lastUsedAt = ConfigRecentUseRules.pruned(
                        if (child == null) s.lastUsedAt
                        else ConfigRecentUseRules.touched(s.lastUsedAt, child.groupId, System.currentTimeMillis()),
                        remaining.map { it.id }.toSet()),
                    errors = s.errors - id, revision = s.revision + 1)
                writeIndex(changed); publish(changed)
                // Keep immutable payloads/resource cache for existing playback snapshots.
            }
        } }
    }
    private fun checkedLabel(label: String): String = label.trim().also {
        if (it.length > 80 || '\n' in it || '\r' in it)
            throw SubscriptionFailure("名称", "INVALID_LABEL", "名称最多80字，不能包含换行")
    }
    private fun writeIndex(s: SubscriptionState) {
        val entries = JSONArray()
        s.configs.forEach { c -> entries.put(JSONObject().put("id", c.id).put("url", c.url)
            .put("label", c.label).put("stamp", c.updatedAt).put("raw", c.raw).put("baseUrl", c.baseUrl)
            .put("payload", payloads[c.id] ?: "${c.id}.payload").put("importedFromFile", c.importedFromFile)) }
        val json = JSONObject().put("version", 2).put("configs", entries)
            .put("selectedConfigId", s.selectedConfigId).put("selectedSiteId", s.selectedSiteId)
            .put("lastChildren", JSONObject(s.lastChildren))
            .put("lastUsedAt", JSONObject(ConfigRecentUseRules.pruned(s.lastUsedAt, s.configs.map { it.id }.toSet())))
            .put("errors", JSONObject(s.errors)).put("revision", s.revision)
            .put("safeDiagnostics", 1)
        atomic(index, json.toString().toByteArray())
    }
    /** 损坏索引备份：只留最近 3 份，防每次启动损坏都复制一份无限累积。 */
    private fun backupDamagedIndex() {
        runCatching {
            index.copyTo(File(dir, "index.json.bak-${System.currentTimeMillis()}"))
            dir.listFiles { f -> f.name.startsWith("index.json.bak-") }
                ?.sortedByDescending { it.lastModified() }
                ?.drop(3)?.forEach { it.delete() }
        }
    }

    private fun readIndex(): SubscriptionState {
        if (!index.exists()) return SubscriptionState(revision = settings.subscriptionRevision, loaded = true)
        return try {
            val text = index.readText()
            val legacy = text.trimStart().startsWith("[")
            val root = if (legacy) JSONObject() else JSONObject(text)
            val entries = if (legacy) JSONArray(text) else root.getJSONArray("configs")
            val refs = mutableMapOf<String, String>()
            val configs = (0 until entries.length()).mapNotNull { i -> runCatching {
                val e = entries.getJSONObject(i); val url = e.getString("url")
                val id = e.optString("id").ifBlank { SubscriptionParser.hash(url).take(24) }
                val ref = e.optString("payload").ifBlank { "$id.payload" }
                require(ref.matches(Regex("[a-f0-9]+\\.payload")))
                val file = File(dir, ref)
                // The normalized raw snapshot is authoritative; payload stays byte-exact evidence.
                // This also restores non-UTF8 subscriptions and relative URLs after redirects.
                val base = e.optString("baseUrl").ifBlank { url }
                val source = e.optJSONObject("raw")?.takeIf { it.length() > 0 }?.toString() ?: file.readText()
                val c = SubscriptionParser.parse(base, source, e.optString("label"), e.optLong("stamp")).copy(url = url, importedFromFile = e.optBoolean("importedFromFile"))
                refs[id] = ref
                c.copy(id = id, sites = c.sites.map { it.copy(id = "sub:$id:${SubscriptionParser.hash(it.key).take(20)}", groupId = id) })
            }.getOrNull() }
            val indexWarning = if (configs.size < entries.length()) {
                indexDamaged = true
                backupDamagedIndex()
                "接口索引有 ${entries.length() - configs.size} 条记录损坏已隔离，" +
                    "其余 ${configs.size} 个接口可正常使用；原索引已备份，" +
                    "重新导入或更新损坏的接口后重启即可恢复。"
            } else ""

            payloads = refs
            val last = root.optJSONObject("lastChildren")?.let { o -> o.keys().asSequence().associateWith { o.optString(it) } }.orEmpty().toMutableMap()
            val selected = if (legacy) settings.activeSubscriptionSiteId else root.optString("selectedSiteId")
            val child = configs.flatMap { it.sites }.firstOrNull { it.id == selected }
            if (child != null) last[child.groupId] = child.id
            val group = child?.groupId ?: root.optString("selectedConfigId", "local").takeIf { id -> configs.any { it.id == id } } ?: "local"
            val errors = root.optJSONObject("errors")?.let { o -> o.keys().asSequence().associateWith {
                val saved = o.optString(it)
                if (root.optInt("safeDiagnostics") == 1 && saved.length <= 600 && saved.contains("诊断号 ") &&
                    !saved.contains(Regex("https?://|token[=:]|authorization[=:]", RegexOption.IGNORE_CASE))) saved
                else "更新失败，原配置已保留；历史错误无诊断号，请重新更新获取详细阶段"
            } }.orEmpty()
            // 最近使用戳：旧索引没有此字段时，当前正在用的配置补一个戳排最前，
            // 其余保持导入顺序；已有戳的原样恢复并清掉已删配置的孤儿条目。
            val savedUsed = root.optJSONObject("lastUsedAt")?.let { o ->
                o.keys().asSequence().associateWith { o.optLong(it) } }.orEmpty()
            var lastUsed = ConfigRecentUseRules.pruned(savedUsed, configs.map { it.id }.toSet())
            if (group != ConfigRecentUseRules.LOCAL_ID && group !in lastUsed)
                lastUsed = ConfigRecentUseRules.touched(lastUsed, group, System.currentTimeMillis())
            SubscriptionState(configs, group, child?.id.orEmpty(), last, lastUsed, errors,
                maxOf(root.optLong("revision"), settings.subscriptionRevision), true,
                indexWarning = indexWarning)
        } catch (_: Exception) {
            indexDamaged = true
            backupDamagedIndex()
            SubscriptionState(revision = settings.subscriptionRevision, loaded = true,
                indexWarning = "接口索引文件损坏，暂时读不到已导入接口；原文件已备份保留，" +
                    "重新导入接口或恢复备份后重启即可恢复，自定义源不受影响。")
        }
    }
    suspend fun jarFile(site: SubscriptionSite): File = withContext(Dispatchers.IO) {
        awaitLoaded()
        val config = config(site)
        require(site.spider.isNotBlank()) { "站点声明了 CatVod，但没有 spider/JAR" }
        val spec = ResourceSpec.parse(config.baseUrl, site.spider)
        // Guard 打包 jar 常以 .jpg 等伪装扩展名托管（aiwex 实测），按内容
        // （ZIP 头 + classes.dex）判定不看扩展名；上限放宽到 64MiB。
        val file = try {
            resources.resource(spec, SubscriptionParser.scopedHeaders(config.url, spec.url, site.headers), "jar", 64 * 1024 * 1024)
        } catch (e: Exception) {
            val reason = when {
                e.message?.contains("完整性校验") == true ->
                    "spider 文件 MD5 校验对不上，接口可能刚更新，请更新接口后重试"
                e.message?.contains("不是 ZIP/JAR") == true ->
                    "spider 下载到的不是 JAR 文件（可能是防盗链拦截页），请更新接口后重试"
                else -> "spider JAR 下载失败：${e.message ?: e.javaClass.simpleName}，请检查网络后重试"
            }
            throw dev.yingzhou.app.data.YingzhouException("${site.name}：$reason")
        }
        try {
            ZipFile(file).use { zip ->
                require(zip.entries().asSequence().any { it.name.matches(Regex("classes[0-9]*\\.dex")) }) {
                    "JAR 中没有 classes.dex；纯 JVM class JAR 不能直接在 Android 执行"
                }
            }
        } catch (e: Exception) {
            throw dev.yingzhou.app.data.YingzhouException(
                "${site.name}：spider JAR 无法打开（${e.message ?: e.javaClass.simpleName}）")
        }
        file
    }
    suspend fun pythonPath(site: SubscriptionSite): String = withContext(Dispatchers.IO) {
        awaitLoaded()
        val parent = config(site)
        val spec = ResourceSpec.parse(parent.baseUrl, site.api)
        val file = resources.resource(spec, SubscriptionParser.scopedHeaders(parent.url, spec.url, site.headers), "py", 4 * 1024 * 1024)
        python.validateSource(file.absolutePath)
        file.absolutePath
    }
    /** drpy/JS 远程脚本：与 pythonPath 同口径下载缓存（4MiB、scoped headers）。 */
    suspend fun jsPath(site: SubscriptionSite): String = withContext(Dispatchers.IO) {
        awaitLoaded()
        if (!site.api.startsWith("http://") && !site.api.startsWith("https://"))
            throw dev.yingzhou.app.data.YingzhouException(
                "${site.name}：JS 脚本地址缺失（api 不是脚本链接），请更新接口或换同接口其他站")
        val parent = config(site)
        val spec = ResourceSpec.parse(parent.baseUrl, site.api)
        val file = resources.resource(spec, SubscriptionParser.scopedHeaders(parent.url, spec.url, site.headers), "js", 4 * 1024 * 1024)
        file.absolutePath
    }
    companion object {
        internal fun atomic(file: File, bytes: ByteArray) {
            file.parentFile!!.mkdirs()
            val temp = File.createTempFile(".stage-", ".tmp", file.parentFile)
            try { FileOutputStream(temp).use { it.write(bytes); it.fd.sync() }; check(temp.renameTo(file)) { "原子写入失败" } }
            finally { temp.delete() }
        }
    }
}

class ResourceCache(private val dir: File) {
    private val transport = SubscriptionTransport()
    @Synchronized fun resource(spec: ResourceSpec, headers: Map<String, String>, suffix: String, limit: Int): File {
        dir.mkdirs()
        val ref = File(dir, SubscriptionParser.hash(spec.url + headers.toSortedMap().toString() + spec.digest) + ".ref")
        if (ref.exists() && System.currentTimeMillis() - ref.lastModified() < 86_400_000) {
            val file = File(dir, ref.readText().trim())
            if (file.isFile && file.name == "${SubscriptionParser.digest(file.readBytes())}.$suffix") {
                validate(spec, file.readBytes()); return file
            }
        }
        val bytes = fetch(spec.url, headers, limit)
        validate(spec, bytes)
        if (suffix == "jar") require(bytes.size >= 4 && bytes[0] == 80.toByte() && bytes[1] == 75.toByte()) { "spider 下载结果不是 ZIP/JAR" }
        val file = File(dir, "${SubscriptionParser.digest(bytes)}.$suffix")
        if (!file.exists()) {
            // Open first, mark read-only BEFORE writing for Android 14+ dynamic-code policy.
            val stage = File.createTempFile(".code-", ".tmp", dir)
            try {
                FileOutputStream(stage).use { output -> check(stage.setReadOnly()) { "无法将动态代码设为只读" }; output.write(bytes); output.fd.sync() }
                check(stage.renameTo(file)) { "动态代码发布失败" }
            } finally { stage.delete() }
        }
        SubscriptionRepository.atomic(ref, file.name.toByteArray())
        // Stale .ref pointers accumulate forever (excluded from the size
        // bound below); dropping refs older than 7 days only forces a
        // re-validate on next use, content files stay bounded as before.
        val refCutoff = System.currentTimeMillis() - 7L * 86_400_000
        dir.listFiles()?.filter { it.name.endsWith(".ref") && it.lastModified() < refCutoff }
            ?.forEach { it.delete() }
        // Bound cache to 128 MiB; never remove the freshly returned file.
        var size = dir.listFiles()?.sumOf { it.length() } ?: 0
        dir.listFiles()?.filter { it != file && !it.name.endsWith(".ref") }?.sortedBy { it.lastModified() }?.forEach {
            if (size > 128L * 1024 * 1024) { val n = it.length(); if (it.delete()) size -= n }
        }
        return file
    }
    private fun validate(spec: ResourceSpec, bytes: ByteArray) {
        if (spec.algorithm.isNotBlank()) require(SubscriptionParser.digest(bytes, spec.algorithm.replace("sha", "SHA-")) == spec.digest) { "资源完整性校验失败（${spec.algorithm}）" }
    }
    fun fetch(url: String, headers: Map<String, String>, limit: Int): ByteArray = download(url, headers, limit).bytes

    /**
     * 资源下载镜像兜底：spider jar/py/js、直播列表、EPG 此前直连原链，
     * github/raw/kstore 在国内被掐时整站不可用（只有配置导入有镜像阶梯）。
     * 只对 mirrorUrls 认得的域名生效；换镜像时凭据 header 按跨源规则剥离，
     * 地址里的 user:pass@ 已在 mirrorUrls 里对第三方镜像剥掉。
     * 配置导入自己逐镜像试（useMirrors=false），避免两层阶梯叠乘。
     */
    fun download(url: String, headers: Map<String, String>, limit: Int,
        useMirrors: Boolean = true): SubscriptionDownload {
        val candidates = if (useMirrors) CatNodeSource.mirrorUrls(url) else listOf(url)
        if (candidates.size == 1) return transport.download(url, headers, limit)
        var last: Exception? = null
        for ((index, candidate) in candidates.withIndex()) {
            // 取消落在上一镜像失败与下一镜像开始之间时停下：下一镜像的
            // download() 会复位传输层取消标记把取消吞掉。
            if (index > 0 && transport.isCancelRequested())
                throw kotlinx.coroutines.CancellationException("下载已取消")
            try {
                // 跨源镜像连自定义凭据头一并剥（与重定向同一口径），
                // 不能把 x-api-key 之类送给 gh 代理站。
                val scoped = SubscriptionParser.scopedHeaders(url, candidate, headers)
                    .filterKeys { candidate == url || it.lowercase() !in setOf(
                        "host", "referer", "cookie2", "origin", "x-api-key",
                        "api-key", "x-auth-token", "x-access-token", "token") }
                return transport.download(candidate, scoped, limit)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                last = e
                if ((e as? SubscriptionFailure)?.code == "TOO_LARGE") break
            }
        }
        throw last ?: SubscriptionFailure("下载", "CONNECTION", "下载失败")
    }
    fun cancelActiveDownloads() = transport.cancelActiveDownloads()
}
