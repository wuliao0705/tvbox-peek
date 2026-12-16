package dev.yingzhou.app.data

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.python.PythonSourceRepository
import dev.yingzhou.app.subscription.AdapterKind
import dev.yingzhou.app.subscription.SubscriptionSite
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.io.File

/** Private atomic metadata. Deletion retains script bytes and never evicts live Python leases. */
class LocalSourceStore(
    context: Context,
    private val settings: SettingsStore,
    validatePython: suspend (String) -> Unit,
    private val beforeLoad: suspend () -> Unit = {},
) {
    private val app = context.applicationContext
    private val files = LocalSourceFiles(app, validatePython)
    private val metadata = LocalSourceMetadata()
    private val lock = Any()
    private val disk = AtomicFile(File(app.filesDir, "local_sources/metadata.json").apply { parentFile?.mkdirs() })
    private val mutableState = MutableStateFlow(LocalSourceState())
    val state: StateFlow<LocalSourceState> = mutableState.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var selectionWrite: Job? = null

    suspend fun flush() { selectionWrite?.join() }

    private fun queueSelection(next: LocalSourceState) {
        metadata.state = next; mutableState.value = next
        settings.customRevision = settings.customRevision + 1
        selectionWrite = scope.launch {
            synchronized(lock) {
                try { commit(state.value, bumpRevision = false) }
                catch (_: Exception) { mutableState.value = state.value.copy(error = "选择保存失败，脚本文件已保留，请重启后重新选择") }
            }
        }
    }

    init { scope.launch { beforeLoad(); load() } }
    private fun load() = synchronized(lock) {
        try {
            if (disk.baseFile.exists() || File(disk.baseFile.path + ".bak").exists())
                disk.openRead().use { metadata.read(it.readBytes().toString(Charsets.UTF_8)) }
            var next = metadata.migrate(files.sourcesDir.listFiles()?.toList().orEmpty(), settings.activeSourcePath, settings::extendFor)
            val legacyCms = settings.cmsApiUrl
            val cmsToken = "cms:${LocalSourceMetadata.hash(legacyCms)}"
            if (legacyCms.isNotBlank() && cmsToken !in metadata.tombstones && next.entries.none { it.url == legacyCms }) {
                val migrated = metadata.draftRecord(LocalSourceDraft("原 HTTP 站源", LocalSourceKind.HTTP, legacyCms))
                next = next.copy(entries = next.entries + migrated,
                    selectedId = next.selectedId.ifBlank { if (settings.activeSubscriptionSiteId.isBlank()) migrated.id else "" })
            }
            val migratedTokens = metadata.tombstones.toMutableSet().apply {
                // Mark the legacy setting consumed even if its HTTP record is edited later.
                if (legacyCms.isNotBlank()) add(cmsToken)
            }
            // Restoring catalog/selection metadata is not a change to active source content.
            commit(next, migratedTokens, bumpRevision = false)
            if (settings.activeSubscriptionSiteId.isBlank()) syncSelection(active())
        } catch (_: Exception) {
            // Never overwrite corrupt metadata or resurrect tombstones after a failed read.
            mutableState.value = LocalSourceState(loaded = true, error = "自定义源元数据读取失败，原文件已保留；请恢复备份后重启")
        }
    }
    suspend fun awaitLoaded() { state.first { it.loaded } }
    fun groupName(): String = state.value.groupName
    fun count(): Int = state.value.entries.size
    fun active(): LocalSource? = state.value.entries.firstOrNull { it.id == state.value.selectedId }
    fun recordByPath(path: String): LocalSource? = state.value.entries.firstOrNull { it.path == path }
    fun displayName(uri: Uri): String = files.displayName(uri)

    private fun ready() { check(state.value.loaded && state.value.error.isBlank()) { state.value.error.ifBlank { "自定义源正在加载" } } }
    private fun commit(next: LocalSourceState, deleted: Set<String> = metadata.tombstones, bumpRevision: Boolean = true) {
        val bytes = metadata.json(next, deleted).toByteArray(Charsets.UTF_8)
        val output = disk.startWrite()
        try { output.write(bytes); disk.finishWrite(output) }
        catch (e: Throwable) { disk.failWrite(output); throw e }
        val deletedSnapshot = deleted.toList()
        metadata.state = next
        metadata.tombstones.clear(); metadata.tombstones.addAll(deletedSnapshot)
        mutableState.value = next
        if (bumpRevision) settings.customRevision = settings.customRevision + 1
    }
    private fun syncSelection(record: LocalSource?) {
        settings.activeSubscriptionSiteId = ""
        settings.activeCustomSourceId = record?.id.orEmpty()
        settings.activeSourcePath = record?.takeIf { it.kind == LocalSourceKind.PYTHON }?.path.orEmpty()
        if (record == null) settings.cmsApiUrl = ""
        if (record?.kind == LocalSourceKind.PYTHON) settings.setExtendFor(record.path, record.extString)
    }
    /** Must run only when the main route has selected interface group=local. */
    fun activate(id: String) = synchronized(lock) {
        ready()
        val record = state.value.entries.firstOrNull { it.id == id } ?: error("站源已删除")
        queueSelection(state.value.copy(selectedId = id)); syncSelection(record)
    }
    fun clearActive() = synchronized(lock) {
        ready(); queueSelection(state.value.copy(selectedId = "")); syncSelection(null)
    }
    suspend fun renameGroup(name: String) = withContext(Dispatchers.IO) { synchronized(lock) {
        ready(); require(name.trim().isNotEmpty() && name.length <= 80) { "组名须为1至80字" }
        commit(state.value.copy(groupName = name.trim()), bumpRevision = false)
    } }
    /** Persist a full id permutation without changing active selection, source identity or content revision. */
    suspend fun reorder(ids: List<String>) {
        // Snapshot before suspension so a caller cannot mutate the requested permutation during IO.
        val requested = ids.toList()
        withContext(Dispatchers.IO) {
            awaitLoaded()
            synchronized(lock) {
                ready()
                val current = state.value
                val next = current.reordered(requested)
                if (next !== current) commit(next, bumpRevision = false)
            }
        }
    }
    suspend fun create(draft: LocalSourceDraft): LocalSource = withContext(Dispatchers.IO) {
        awaitLoaded(); require(draft.kind == LocalSourceKind.HTTP) { "脚本请通过手机文件导入" }
        synchronized(lock) { save(draft) }
    }
    suspend fun importFromUri(uri: Uri, draft: LocalSourceDraft): LocalSource = withContext(Dispatchers.IO) {
        awaitLoaded(); LocalSourceJson.validate(draft)
        val (file, meta) = files.fromUri(uri, draft.kind)
        try { synchronized(lock) { save(draft, file.absolutePath, meta) } }
        catch (e: Throwable) { file.delete(); throw e }
    }
    /** External deliveries already copied temporary URI bytes into private staging. Never selects a source. */
    suspend fun importSharedPython(input: () -> java.io.InputStream, name: String, deliveryKey: String): LocalSource = withContext(Dispatchers.IO) {
        awaitLoaded()
        require(deliveryKey.matches(Regex("shared_[0-9a-f-]{36}_[0-9]{1,2}"))) { "导入身份无效" }
        synchronized(lock) {
            ready()
            state.value.entries.firstOrNull { it.sourceKey == deliveryKey }
        }?.let { return@withContext it }
        val draft = LocalSourceDraft(name, LocalSourceKind.PYTHON, sourceKey = deliveryKey)
        LocalSourceJson.validate(draft)
        val (file, meta) = input().use { files.stageSharedPython(it) }
        try {
            val importContext = currentCoroutineContext()
            importContext.ensureActive()
            synchronized(lock) {
                importContext.ensureActive()
                state.value.entries.firstOrNull { it.sourceKey == deliveryKey }?.also { file.delete() }
                    ?: save(draft, file.absolutePath, meta)
            }
        } catch (e: Throwable) { file.delete(); throw e }
    }
    /**
     * 内置脚本落盘（不选中、不改首页源）；用户删过则不复活。
     * 已落盘的旧版必须随包更新：旧逻辑"有记录就返回"，资产更新永远到不了
     * 手机（内置精选停在旧版只有 2 部、黄果停在无分类旧版）。现比对资产
     * 字节与落盘文件，不同则换新文件并更新记录（id/选择不变）。
     */
    suspend fun ensureBundledPython(name: String, sourceKey: String, input: () -> java.io.InputStream): LocalSource? =
        withContext(Dispatchers.IO) {
            awaitLoaded()
            val existing = synchronized(lock) {
                ready()
                if ("bundled:$sourceKey" in metadata.tombstones) return@withContext null
                state.value.entries.firstOrNull { it.sourceKey == sourceKey }
            }
            val assetBytes = input().use { it.readBytes() }
            if (existing != null) {
                val current = runCatching { File(existing.path).readBytes() }.getOrNull()
                if (current != null && current.contentEquals(assetBytes)) return@withContext existing
            }
            val draft = LocalSourceDraft(name, LocalSourceKind.PYTHON, sourceKey = sourceKey)
            LocalSourceJson.validate(draft)
            val (file, meta) = files.stage(assetBytes.inputStream(), LocalSourceKind.PYTHON)
            try {
                synchronized(lock) {
                    val now = state.value.entries.firstOrNull { it.sourceKey == sourceKey }
                    when {
                        now == null -> save(draft, file.absolutePath, meta)
                        now.path == file.absolutePath -> now
                        else -> {
                            val updated = now.copy(name = name, path = file.absolutePath,
                                scriptMeta = meta, updatedAt = System.currentTimeMillis())
                            commit(state.value.copy(entries = state.value.entries.map {
                                if (it.id == now.id) updated else it }))
                            if (state.value.selectedId == now.id) syncSelection(updated)
                            updated
                        }
                    }
                }
            } catch (e: Throwable) { file.delete(); throw e }
        }
    suspend fun update(id: String, draft: LocalSourceDraft, replacementUri: Uri? = null): LocalSource = withContext(Dispatchers.IO) {
        awaitLoaded(); LocalSourceJson.validate(draft)
        val staged = replacementUri?.let { files.fromUri(it, draft.kind) }
        try { synchronized(lock) { save(draft, staged?.first?.absolutePath.orEmpty(), staged?.second.orEmpty(), id) } }
        catch (e: Throwable) { staged?.first?.delete(); throw e }
    }
    private fun save(draft: LocalSourceDraft, path: String = "", meta: String = "", id: String? = null): LocalSource {
        ready()
        val old = id?.let { key -> state.value.entries.firstOrNull { it.id == key } ?: error("站源已删除") }
        val record = metadata.draftRecord(draft, path, meta, old)
        val deleted = metadata.tombstones.toMutableSet()
        if (old != null && old.path.isNotBlank() && old.path != record.path) deleted.add(old.path)
        val entries = if (old == null) state.value.entries + record else state.value.entries.map { if (it.id == id) record else it }
        val changesActive = settings.activeSubscriptionSiteId.isBlank() && settings.activeCustomSourceId == record.id
        commit(state.value.copy(entries = entries), deleted, bumpRevision = changesActive)
        if (changesActive) syncSelection(record)
        return record
    }
    suspend fun clone(id: String, name: String): LocalSource = withContext(Dispatchers.IO) {
        awaitLoaded()
        val old = state.value.entries.firstOrNull { it.id == id } ?: error("站源已删除")
        val draft = LocalSourceDraft(name, old.kind, old.url, extString = old.extString,
            headerJSON = old.headerJSON, httpKind = old.httpKind)
        if (old.kind == LocalSourceKind.HTTP) synchronized(lock) { save(draft) }
        else {
            val (file, meta) = File(old.path).inputStream().use { files.stage(it, old.kind) }
            try { synchronized(lock) { save(draft, file.absolutePath, meta) } }
            catch (e: Throwable) { file.delete(); throw e }
        }
    }
    suspend fun remove(id: String) = withContext(Dispatchers.IO) {
        awaitLoaded()
        synchronized(lock) {
            ready()
            val record = state.value.entries.firstOrNull { it.id == id } ?: return@synchronized
            val active = state.value.selectedId == id
            val deleted = metadata.tombstones.toMutableSet().apply {
                if (record.path.isNotBlank()) add(record.path)
                // 内置源删了不复活：builtin_ 与 huangguo_ 都算（旧逻辑漏黄果，删了又回来）。
                if (record.sourceKey.startsWith("builtin_") ||
                    record.sourceKey.startsWith("huangguo_")) add("bundled:${record.sourceKey}")
                if (record.url.isNotBlank()) add("cms:${LocalSourceMetadata.hash(record.url)}")
            }
            commit(state.value.copy(entries = state.value.entries.filterNot { it.id == id },
                selectedId = if (active) "" else state.value.selectedId), deleted,
                bumpRevision = active && settings.activeSubscriptionSiteId.isBlank())
            if (active && settings.activeSubscriptionSiteId.isBlank()) syncSelection(null)
        }
    }
    fun siteOf(record: LocalSource): SubscriptionSite? {
        if (record.kind == LocalSourceKind.PYTHON) return null
        val kind = if (record.kind == LocalSourceKind.JS) AdapterKind.JAVASCRIPT else record.httpKind
        val raw = JSONObject().put("key", record.sourceKey).put("name", record.name)
            .put("api", record.location).put("type", if (kind == AdapterKind.T4) 4 else if (kind == AdapterKind.JAVASCRIPT) 3 else 1)
            .put("ext", LocalSourceJson.extend(record.extString)).put("header", JSONObject(record.headerJSON))
        return SubscriptionSite(record.id, GROUP_ID, record.sourceKey, record.name, kind, record.location, "",
            LocalSourceJson.headers(record.headerJSON), raw)
    }
    companion object {
        const val GROUP_ID = "local"
        @Volatile private var instance: LocalSourceStore? = null
        fun get(context: Context): LocalSourceStore = instance ?: synchronized(this) {
            instance ?: run {
                AppGraph.init(context)
                val productionPythonSourceRepo = PythonSourceRepository(AppGraph.pythonBridge)
                LocalSourceStore(context.applicationContext, AppGraph.settings, validatePython = { path ->
                    val result = productionPythonSourceRepo.validateSource(path)
                    require(result.optBoolean("syntax_valid")) { "Python 全文检查未通过" }
                }, beforeLoad = { AppGraph.content.subscriptions.awaitLoaded() }).also { instance = it }
            }
        }
    }
}
