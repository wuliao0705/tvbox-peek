package dev.yingzhou.app.ui.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.python.SourceInfo
import dev.yingzhou.app.python.PythonSourceRepository
import dev.yingzhou.app.python.SourceImportFiles
import dev.yingzhou.app.python.PythonUnavailableException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class SettingsViewModel : ViewModel() {

    private val settings = AppGraph.settings
    private val bridge = AppGraph.pythonBridge
    private val repo: PythonSourceRepository = PythonSourceRepository(bridge)

    private val _cmsUrl = MutableStateFlow(settings.cmsApiUrl)
    val cmsUrl: StateFlow<String> = _cmsUrl.asStateFlow()

    private val _extend = MutableStateFlow(settings.sourceExtend)
    val extend: StateFlow<String> = _extend.asStateFlow()

    private val _activePath = MutableStateFlow(settings.activeSourcePath)
    val activePath: StateFlow<String> = _activePath.asStateFlow()

    private val _sources = MutableStateFlow<List<SourceInfo>>(emptyList())
    val sources: StateFlow<List<SourceInfo>> = _sources.asStateFlow()

    private val _message = MutableStateFlow<Message?>(null)
    val message: StateFlow<Message?> = _message.asStateFlow()

    private val _pythonStatus = MutableStateFlow("未启动")
    val pythonStatus: StateFlow<String> = _pythonStatus.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val subscriptions = AppGraph.content.subscriptions
    val subscriptionUrl = MutableStateFlow("")
    val subscriptionName = MutableStateFlow("")
    val subscriptionQuery = MutableStateFlow("")
    val subscriptionState = subscriptions.state
    val subscriptionError = MutableStateFlow("")

    data class InterfaceLines(val lines: List<dev.yingzhou.app.subscription.SubscriptionLine>, val invalidCount: Int)
    val subscriptionLines = MutableStateFlow<InterfaceLines?>(null)
    private var selectedLineAction: ((dev.yingzhou.app.subscription.SubscriptionLine) -> Unit)? = null
    private var interfaceJob: Job? = null

    /** 导入中按返回/取消真退出：取消协程 + 掐断在飞下载，busy 立刻释放。 */
    fun cancelInterfaceAction() {
        // busy 与 Python 检查等共用：没有接口任务时不误报「已取消导入」，
        // 也不把别人的 busy 清掉。
        val job = interfaceJob ?: return
        interfaceJob = null
        job.cancel()
        subscriptions.cancelActiveDownloads()
        _busy.value = false
        subscriptionLines.value = null; selectedLineAction = null
        subscriptionError.value = ""
        _message.value = Message("已取消导入")
    }
    fun dismissSubscriptionLines() {
        if (_busy.value) cancelInterfaceAction()
        subscriptionLines.value = null; selectedLineAction = null
    }
    fun chooseSubscriptionLine(index: Int) {
        if (_busy.value) return
        val line = subscriptionLines.value?.lines?.getOrNull(index) ?: return
        val action = selectedLineAction ?: return
        subscriptionLines.value = null; selectedLineAction = null
        action(line)
    }
    private fun offerLines(selection: dev.yingzhou.app.subscription.SubscriptionLineSelection, id: String,
        name: String, success: String, onSuccess: () -> Unit, visited: Set<String> = emptySet()) {
        val path = visited + selection.origin
        val lines = selection.unvisited(path)
        if (path.size >= 12 || lines.isEmpty()) {
            subscriptionLines.value = null; selectedLineAction = null
            subscriptionError.value = "线路存在循环或层级超过12层，请使用直接配置地址；原配置已保留"
            return
        }
        subscriptionLines.value = InterfaceLines(lines, selection.invalidCount + selection.lines.size - lines.size)
        selectedLineAction = { line -> importAddress(id, name.ifBlank { line.name }, line.url, success, path, onSuccess) }
    }
    private fun importAddress(id: String, name: String, url: String, success: String,
        visited: Set<String> = emptySet(), onSuccess: () -> Unit = {}) {
        var imported: dev.yingzhou.app.subscription.SubscriptionConfig? = null
        interfaceAction(success, onSuccess,
            { offerLines(it, id, name, success, onSuccess, visited + url) },
            successText = {
                // 直播分流明示：接口入口导进 M3U/TXT 时告诉用户去直播区块看。
                imported?.liveNote?.takeIf { it.isNotBlank() }
                    ?.let { "已导入，$it" } ?: success
            }) {
            imported = subscriptions.edit(id, name, url)
        }
    }
    private fun interfaceAction(success: String, onSuccess: () -> Unit = {},
        onLines: ((dev.yingzhou.app.subscription.SubscriptionLineSelection) -> Unit)? = null,
        successText: () -> String = { success }, action: suspend () -> Unit) {
        if (_busy.value) return
        _busy.value = true
        var self: Job? = null
        self = viewModelScope.launch {
            subscriptionError.value = ""
            try { action(); _message.value = Message(successText()); onSuccess() }
            catch (e: CancellationException) { throw e }
            catch (e: dev.yingzhou.app.subscription.SubscriptionLineSelection) {
                if (onLines != null) onLines(e) else subscriptionError.value = "此接口含多线路，请重新选择接口地址"
            }
            catch (e: Exception) {
                subscriptionError.value = dev.yingzhou.app.subscription.SubscriptionFailure.from(e, "操作").message.orEmpty()
            }
            finally { if (interfaceJob === self) { _busy.value = false; interfaceJob = null } }
        }
        interfaceJob = self
    }
    fun importSubscription(onSuccess: () -> Unit = {}) = importAddress("", subscriptionName.value, subscriptionUrl.value,
        "接口已导入，可选择接口内的站点") {
        subscriptionUrl.value = ""; subscriptionName.value = ""; onSuccess()
    }
    fun importSubscriptionFile(context: Context, uri: Uri, name: String, id: String = "", baseUrl: String = "", onSuccess: () -> Unit = {}) =
        interfaceAction(if (id.isBlank()) "文件配置已导入" else "文件配置已更新", onSuccess,
            { offerLines(it, id, name, "所选线路已导入", onSuccess) }) {
            val bytes = withContext(Dispatchers.IO) {
                try {
                    context.contentResolver.openInputStream(uri)?.use {
                        dev.yingzhou.app.subscription.SubscriptionDocument.readBounded(it)
                    } ?: throw java.io.IOException()
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { throw dev.yingzhou.app.subscription.SubscriptionFailure.from(e, "读取") }
            }
            subscriptions.importFile(bytes, name, id, baseUrl)
        }
    fun updateSubscription(id: String) = interfaceAction("接口已更新", onLines = {
        val old = subscriptions.all().firstOrNull { c -> c.id == id }
        offerLines(it, id, old?.label.orEmpty(), "接口已更新", {}, setOfNotNull(old?.url))
    }) { subscriptions.update(id) }
    fun editSubscription(id: String, name: String, url: String, onSuccess: () -> Unit = {}) = interfaceAction("接口已保存", onSuccess,
        { offerLines(it, id, name, "接口已保存", onSuccess, setOf(url)) }) {
        val old = subscriptions.all().firstOrNull { it.id == id } ?: error("接口已不存在")
        if (old.url == url.trim()) {
            try { subscriptions.rename(id, name) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { throw dev.yingzhou.app.subscription.SubscriptionFailure.from(e, "保存") }
        } else subscriptions.edit(id, name, url)
    }
    fun removeSubscription(id: String) = interfaceAction("接口已删除") { subscriptions.remove(id) }
    fun rollbackSubscription(snapshotId: String) = interfaceAction("已回滚到历史配置") { subscriptions.rollback(snapshotId) }
    fun selectSubscriptionConfig(id: String) {
        try { subscriptions.selectConfig(id) }
        catch (_: Exception) { subscriptionError.value = "接口暂不可选，请等待加载完成" }
    }
    fun selectSubscriptionSite(id: String) {
        try { subscriptions.select(id); _message.value = Message("已选择站点，返回首页加载") }
        catch (_: Exception) { subscriptionError.value = "站点已不存在，请重新选择" }
    }
    fun deactivateSubscription() { subscriptions.deactivate() }

    data class Message(val text: String, val isError: Boolean = false)

    fun clearMessage() {
        _message.value = null
    }

    fun onCmsUrlChange(value: String) {
        _cmsUrl.value = value
    }

    fun onExtendChange(value: String) {
        _extend.value = value
    }

    fun saveCmsUrl() {
        val url = _cmsUrl.value.trim()
        if (url.isNotEmpty() && !url.startsWith("http://") && !url.startsWith("https://")) {
            _message.value = Message("CMS 地址必须以 http:// 或 https:// 开头", true)
            return
        }
        settings.cmsApiUrl = url
        _cmsUrl.value = settings.cmsApiUrl
        _message.value = Message(
            if (url.isEmpty()) "已清空 CMS 地址" else "已保存 CMS 地址"
        )
    }

    fun saveExtend() {
        settings.sourceExtend = _extend.value
        _extend.value = settings.sourceExtend
        _message.value = Message("已保存源参数 extend")
    }

    fun refreshSources() {
        viewModelScope.launch {
            _sources.value = try {
                repo.listSources(AppGraph.sourcesDir.absolutePath)
            } catch (e: Exception) {
                _message.value = Message("读取源目录失败：${e.message}", true)
                emptyList()
            }
        }
    }

    fun checkPython() {
        viewModelScope.launch {
            _busy.value = true
            _pythonStatus.value = "启动中…"
            try {
                val version = repo.ping()
                _pythonStatus.value = "Python $version 就绪"
            } catch (e: Exception) {
                _pythonStatus.value = "不可用：${e.message}"
                _message.value = Message("Python 启动失败：${e.message}", true)
            } finally {
                _busy.value = false
            }
        }
    }

    /** Copy exact bytes, check the complete source, then atomically publish it. */
    fun importFromUri(context: Context, uri: Uri) {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            var staged: File? = null
            try {
                val originalName = queryDisplayName(context, uri) ?: "imported_${System.currentTimeMillis()}.py"
                val safeName = SourceImportFiles.safeName(originalName)
                val temp = withContext(Dispatchers.IO) {
                    AppGraph.sourcesDir.mkdirs()
                    File.createTempFile(".import-", ".tmp", AppGraph.sourcesDir).also { staged = it }
                }
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        SourceImportFiles.copyBounded(input, temp)
                    } ?: throw IllegalStateException("读取所选文件失败")
                }
                val validated = try {
                    repo.validateSource(temp.absolutePath)
                    true
                } catch (e: PythonUnavailableException) {
                    // Keep import usable even when Python is temporarily unavailable.
                    false
                }
                val destination = File(AppGraph.sourcesDir, safeName)
                withContext(Dispatchers.IO) { SourceImportFiles.commit(temp, destination) }
                staged = null
                try {
                    repo.evict(destination.absolutePath)
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    // Content-hash based loading also detects the next generation.
                }
                deactivateSubscription()
                settings.activeSourcePath = destination.absolutePath
                _activePath.value = destination.absolutePath
                _extend.value = settings.sourceExtend
                refreshSources()
                val check = if (validated) "全文语法检查通过" else "全文语法检查待Python就绪后执行"
                _message.value = Message("已导入 $safeName（${destination.length() / 1024} KB），$check，返回首页加载分类")
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                _message.value = Message("导入失败：${e.message}", true)
            } finally {
                staged?.let { file -> withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { file.delete() } }
                _busy.value = false
            }
        }
    }

    fun useSource(path: String) {
        deactivateSubscription()
        settings.activeSourcePath = path
        _activePath.value = path
        // 切源后回填该源自己保存的 extend（per-path），避免串用上个源的参数
        _extend.value = settings.sourceExtend
        viewModelScope.launch {
            try {
                val info = repo.info(path, settings.sourceExtend)
                _message.value = Message("已切换：${info.name}（${info.style} 式源）")
            } catch (e: Exception) {
                _message.value = Message("已切换，但源加载失败：${e.message}", true)
            }
        }
    }

    fun deleteSource(path: String) {
        viewModelScope.launch {
            try {
                val deleted = withContext(Dispatchers.IO) {
                    val file = File(path); !file.exists() || file.delete()
                }
                check(deleted) { "源文件删除失败，请重试" }
                repo.evict(path)
                if (settings.activeSourcePath == path) {
                    settings.activeSourcePath = ""
                    _activePath.value = ""
                }
                refreshSources()
                _message.value = Message("已删除该源")
            } catch (e: Exception) {
                _message.value = Message("删除失败：${e.message}", true)
            }
        }
    }

    fun installDemo(context: Context) {
        viewModelScope.launch {
            _busy.value = true
            try {
                val folder = File(context.filesDir, "offline-demo")
                withContext(Dispatchers.IO) {
                    folder.mkdirs()
                    for (name in listOf("demo_source.py", "demo.mp4", "poster.jpg", "demo.srt", "demo.xml")) {
                        context.assets.open("demo/$name").use { input ->
                            File(folder, name).outputStream().use { output -> input.copyTo(output) }
                        }
                    }
                }
                val path = File(folder, "demo_source.py").absolutePath
                subscriptions.awaitLoaded()
                subscriptions.selectConfig("local")
                AppGraph.content.local.awaitLoaded()
                settings.activeCustomSourceId = ""
                settings.activeSourcePath = path
                settings.sourceExtend = ""
                _extend.value = ""
                _activePath.value = path
                repo.evict(path)
                val info = repo.info(path, "")
                _message.value = Message("${info.name}已启用，返回首页可测试封面、分页、播放与字幕")
            } catch (e: Exception) {
                _message.value = Message("离线自检初始化失败：${e.message}", true)
            } finally { _busy.value = false }
        }
    }

    fun clearActiveSource() {
        settings.activeSourcePath = ""
        _activePath.value = ""
        _message.value = Message("已停用 Python 源，将使用 CMS 源")
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            }
        } catch (e: Exception) {
            null
        }
    }

}
