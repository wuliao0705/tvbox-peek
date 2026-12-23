package dev.yingzhou.app.push

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

data class PushPlayState(val input: String = "", val mode: PushMode = PushMode.DIRECT,
    val interfaceAction: InterfaceAction = InterfaceAction.MEDIA_JSON, val busy: Boolean = false,
    val progress: String = "", val error: String = "", val files: List<TorrentMedia> = emptyList(),
    val selected: Int = -1, val parseService: String = "", val opened: Long = 0,
    /** 网盘模式：文件列表对应的 AList 路径（与 files 下标对齐）。 */
    val cloudPaths: List<String> = emptyList(),
    /** 网盘模式：已配置供应商摘要，如「AList 服务、夸克网盘」。 */
    val cloudConfigured: String = "",
    /** 已导入的 .torrent 显示名（input 为 torrent-file:<文件名> 标记）。 */
    val torrentName: String = "",
    /** 手动选择的同目录字幕 content:// 地址（本地文件/直链用）。 */
    val subtitleUri: String = "",
    /** 磁力缓存占用与种子数（关播保留、超配额自动淘汰）。 */
    val cacheBytes: Long = 0, val cacheEntries: Int = 0)

class PushPlayViewModel(application: Application) : AndroidViewModel(application) {
    private val _state = MutableStateFlow(PushPlayState())
    val state = _state.asStateFlow()
    private var job: Job? = null
    private var torrent: TorrentLease? = null
    private var ed2k: Ed2kLease? = null
    val services: List<Pair<String, String>> get() = runCatching { PushResolver(getApplication<Application>()).parseServices() }.getOrDefault(emptyList())
    init { refreshCache() }
    private fun cacheRoot() = File(getApplication<Application>().cacheDir, "push-torrent")
    fun refreshCache() {
        viewModelScope.launch(Dispatchers.IO) {
            val entries = TorrentCacheManager.entries(cacheRoot())
            _state.value = _state.value.copy(
                cacheBytes = entries.sumOf { it.bytes }, cacheEntries = entries.size)
        }
    }
    /** 清理磁力缓存（正在播放的种子不删）。 */
    fun clearCache() {
        viewModelScope.launch(Dispatchers.IO) {
            var freed = TorrentCacheManager.clear(cacheRoot(), TorrentLease.activeCacheNames())
            // 种子本体（filesDir/push-torrents）此前永不清理：并入清理，
            // 但保留推送历史仍引用的种子，免得历史恢复报「已被清理」。
            runCatching {
                val app = getApplication<Application>()
                val referenced = app.getSharedPreferences("push_history_v1", android.content.Context.MODE_PRIVATE)
                    .all.values.filterIsInstance<String>()
                    .flatMap { Regex("torrent-file:([a-f0-9]+\\.torrent)").findAll(it).map { m -> m.groupValues[1] } }
                    .toSet()
                File(app.filesDir, "push-torrents").listFiles()?.forEach { file ->
                    if (file.name !in referenced && file.isFile) {
                        val size = file.length(); if (file.delete()) freed += size
                    }
                }
            }
            val entries = TorrentCacheManager.entries(cacheRoot())
            _state.value = _state.value.copy(cacheBytes = entries.sumOf { it.bytes },
                cacheEntries = entries.size,
                progress = if (freed > 0) "已清理磁力缓存 ${TorrentCacheManager.formatBytes(freed)}" else "没有可清理的磁力缓存")
        }
    }
    /**
     * 导入 .torrent：限长复制到私有目录（filesDir/push-torrents/<sha256>.torrent），
     * 历史恢复不依赖 SAF 授权；损坏/超限文件当场拒绝。
     */
    fun importTorrent(uri: android.net.Uri) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true, error = "", progress = "正在导入种子文件…")
            try {
                val app = getApplication<Application>()
                val (marker, display) = withContext(Dispatchers.IO) {
                    val bytes = app.contentResolver.openInputStream(uri)?.use { input ->
                        val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(64 * 1024)
                        while (true) { val n = input.read(buf); if (n < 0) break
                            require(out.size() + n <= MagnetLink.MAX_TORRENT_BYTES) { "种子文件超过 16 MiB，不是有效的 .torrent" }
                            out.write(buf, 0, n) }
                        out.toByteArray()
                    } ?: error("无法读取所选种子文件")
                    require(MagnetLink.isTorrentBytes(bytes)) { "所选文件不是有效的 .torrent 种子" }
                    val digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
                        .joinToString("") { "%02x".format(it) }
                    val dir = File(app.filesDir, "push-torrents").apply { mkdirs() }
                    val target = File(dir, "$digest.torrent")
                    // 原子落盘：已存在同 digest 直接复用；新写先临时文件再 rename，
                    // 避免重写截断好文件、崩溃后留下损坏种子。
                    if (!target.isFile || target.length() != bytes.size.toLong()) {
                        val tmp = File(dir, "$digest.torrent.tmp")
                        tmp.writeBytes(bytes)
                        if (!tmp.renameTo(target)) { tmp.delete(); error("种子文件保存失败，请重试") }
                    }
                    val name = runCatching {
                        app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                            null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                    }.getOrNull().orEmpty().ifBlank { "种子文件.torrent" }
                    "torrent-file:$digest.torrent" to name
                }
                discard()
                _state.value = _state.value.copy(busy = false, mode = PushMode.MAGNET, input = marker,
                    torrentName = display, files = emptyList(), selected = -1,
                    progress = "已导入种子「$display」，点击获取文件列表")
            } catch (e: Throwable) {
                _state.value = _state.value.copy(busy = false, progress = "",
                    error = e.message?.take(180) ?: "种子导入失败")
            }
        }
    }
    fun attachSubtitle(uri: android.net.Uri) {
        val app = getApplication<Application>()
        runCatching {
            app.contentResolver.takePersistableUriPermission(
                uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val boundInput = _state.value.input; val boundMode = _state.value.mode
        // 复制到私有目录并保留扩展名：content:// 地址常无扩展名，播放器靠扩展名
        // 定字幕 mime，且此前 ExoKernel 只放行 http，本地字幕选了根本不加载。
        viewModelScope.launch {
            val copied = withContext(Dispatchers.IO) {
                runCatching {
                    val name = app.contentResolver.query(uri,
                        arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }.orEmpty()
                    val ext = name.substringAfterLast('.', "").lowercase()
                        .takeIf { it in setOf("srt", "ass", "ssa", "vtt", "ttml", "xml") } ?: "srt"
                    val bytes = app.contentResolver.openInputStream(uri)?.use { input ->
                        val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(64 * 1024)
                        while (true) { val n = input.read(buf); if (n < 0) break
                            require(out.size() + n <= 8 * 1024 * 1024) { "字幕文件超过 8 MiB" }
                            out.write(buf, 0, n) }
                        out.toByteArray()
                    } ?: error("无法读取所选字幕文件")
                    val digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
                        .joinToString("") { "%02x".format(it) }
                    val dir = File(app.filesDir, "push-subtitles").apply { mkdirs() }
                    val target = File(dir, "$digest.$ext")
                    if (!target.isFile) {
                        val tmp = File(dir, "$digest.$ext.tmp"); tmp.writeBytes(bytes)
                        if (!tmp.renameTo(target)) { tmp.delete(); error("字幕文件保存失败，请重试") }
                    }
                    android.net.Uri.fromFile(target).toString()
                }.getOrNull()
            }
            // 复制期间输入/模式已变则丢弃结果，旧字幕不能串到新内容。
            if (_state.value.input != boundInput || _state.value.mode != boundMode) return@launch
            _state.value = if (copied != null) _state.value.copy(subtitleUri = copied,
                progress = "已附加字幕文件，播放时自动加载")
            else _state.value.copy(error = "字幕文件读取失败，请重新选择")
        }
    }
    // 输入/模式变更清手动字幕：给 A 片附加的字幕不能串到无关的 B 片。
    fun input(value: String) { if (!_state.value.busy) { discard(); _state.value = _state.value.copy(input = value, error = "", files = emptyList(), selected = -1, cloudPaths = emptyList(), subtitleUri = "", torrentName = if (value.startsWith("torrent-file:")) _state.value.torrentName else "") } }
    fun mode(value: PushMode) { if (!_state.value.busy) { discard(); _state.value = _state.value.copy(mode = value, error = "", files = emptyList(), selected = -1, cloudPaths = emptyList(), subtitleUri = "", cloudConfigured = cloudSummary()) } }
    private fun cloudStore() = dev.yingzhou.app.cloudpan.CloudPanStore(getApplication<Application>())
    private fun cloudSummary(): String =
        cloudStore().configuredProviders().joinToString("、") { it.label }
    /** 网盘一键配置：粘贴 JSON/键值导入，返回结果说明。 */
    fun importCloudConfig(text: String): String {
        val result = dev.yingzhou.app.cloudpan.CloudPanConfigImport.parse(text)
        if (result.values.isEmpty())
            return "未识别到网盘配置，请粘贴含 alist_server/alist_token 或各网盘凭据的 JSON"
        cloudStore().putAll(result.values)
        _state.value = _state.value.copy(cloudConfigured = cloudSummary(), error = "")
        val names = result.values.keys.mapNotNull {
            dev.yingzhou.app.cloudpan.CloudPanProvider.credentialKeyToProvider[it]?.label
        }.distinct()
        return "已配置：${names.joinToString("、")}" +
            if (result.unknownKeys.isNotEmpty()) "（忽略未知键 ${result.unknownKeys.joinToString(",")}）" else ""
    }
    fun interfaceAction(value: InterfaceAction) { _state.value = _state.value.copy(interfaceAction = value, error = "") }
    fun parseService(value: String) { _state.value = _state.value.copy(parseService = value) }
    fun select(index: Int) { if (!_state.value.busy) _state.value = _state.value.copy(selected = index) }
    fun consumeOpened() { _state.value = _state.value.copy(opened = 0) }
    fun cancel() { job?.cancel(); job = null; discard(); _state.value = _state.value.copy(busy = false, progress = "已取消", files = emptyList(), selected = -1) }
    private fun discard() {
        val old = torrent; torrent = null
        val oldEd2k = ed2k; ed2k = null
        if (old != null || oldEd2k != null) CoroutineScope(Dispatchers.IO).launch {
            runCatching { old?.close() }; runCatching { oldEd2k?.close() }
        }
    }
    fun play() {
        if (_state.value.busy) return
        val request = _state.value
        job = viewModelScope.launch {
            _state.value = _state.value.copy(busy = true, error = "", progress = "正在准备…")
            try {
                val payload: PushPayload; var selected: TorrentMedia? = null
                // 历史 token：磁力存抽取后的链接（整段文案/thunder 原样存恢复必失败）。
                var historyToken = request.input.trim()
                if (request.mode == PushMode.CLOUD) {
                    val selectedPath = request.cloudPaths.getOrNull(request.selected).orEmpty()
                    when (val result = dev.yingzhou.app.cloudpan.CloudPanResolver.resolve(
                        request.input, cloudStore(), selectedPath,
                        progress = { text ->
                            _state.value = _state.value.copy(progress = text) })) {
                        is dev.yingzhou.app.cloudpan.CloudPanResolver.Result.FileList -> {
                            _state.value = _state.value.copy(busy = false, progress = "请选择要播放的文件",
                                files = result.files.mapIndexed { index, file ->
                                    TorrentMedia(index, file.name, file.size, 0) },
                                cloudPaths = result.files.map { it.path },
                                selected = if (result.files.size == 1) 0 else -1)
                            return@launch
                        }
                        is dev.yingzhou.app.cloudpan.CloudPanResolver.Result.Playable ->
                            payload = result.payload
                    }
                } else if (request.mode == PushMode.MAGNET) {
                    val raw = request.input.trim()
                    val ed2kLink = Ed2kLink.extract(raw) ?: raw.takeIf {
                        it.startsWith("thunder://", true)
                    }?.let { MagnetLink.decodeThunder(it) }?.let { Ed2kLink.extract(it) }
                    if (ed2kLink != null) {
                        historyToken = ed2kLink
                        val lease = ed2k ?: Ed2kLease.open(ed2kLink,
                            File(getApplication<Application>().cacheDir, "push-ed2k")) { text ->
                            _state.value = _state.value.copy(progress = text)
                        }.also { opened ->
                            ed2k = opened
                            _state.value = _state.value.copy(
                                files = listOf(opened.file), selected = 0)
                        }
                        selected = lease.file
                        if (request.files.isEmpty()) {
                            _state.value = _state.value.copy(busy = false,
                                progress = "已找到电驴文件，点播放边下边播")
                            return@launch
                        }
                        val url = lease.select()
                        _state.value = _state.value.copy(progress = "正在缓冲电驴首块（最多 60 秒）…")
                        try {
                            withContext(Dispatchers.IO) { lease.awaitBytes(0) }
                        } catch (e: IllegalStateException) {
                            if (e.message?.contains("等待电驴下载片段超时") == true) {
                                _state.value = _state.value.copy(busy = false, progress = "",
                                    error = "电驴首块缓冲超时，做种者较慢。会话已保留，再点播放继续等待")
                                return@launch
                            }
                            throw e
                        }
                        payload = PushPayload(url, lease.info.name, lease.info.extension,
                            subtitle = request.subtitleUri)
                    } else {
                    val source = when {
                        raw.startsWith("torrent-file:") -> {
                            val file = File(File(getApplication<Application>().filesDir, "push-torrents"),
                                raw.removePrefix("torrent-file:"))
                            require(file.isFile) { "种子文件已被清理，请重新导入 .torrent" }
                            file.absolutePath
                        }
                        raw.startsWith("thunder://", true) ->
                            MagnetLink.decodeThunder(raw)?.takeIf { MagnetLink.isValid(it) }
                                ?: error("迅雷链接内层不是磁力链接，请粘贴 magnet 链接或导入 .torrent")
                        else -> {
                            val magnet = MagnetLink.extract(raw) ?: error(MagnetLink.errorMessage(raw))
                            magnet
                        }
                    }
                    historyToken = if (raw.startsWith("torrent-file:")) raw else source
                    val lease = torrent ?: TorrentLease.open(source, cacheRoot()) { text ->
                        _state.value = _state.value.copy(progress = text)
                    }.also { opened ->
                        torrent = opened
                        _state.value = _state.value.copy(
                            files = opened.files,
                            selected = opened.files.singleOrNull()?.index ?: -1,
                        )
                        refreshCache()
                    }
                    val chosen = lease.files.firstOrNull { it.index == _state.value.selected }
                    if (chosen == null) {
                        _state.value = _state.value.copy(busy = false, progress = "请选择要播放的媒体文件")
                        return@launch
                    }
                    selected = chosen
                    val url = withContext(Dispatchers.IO) { lease.select(chosen) }
                    _state.value = _state.value.copy(progress = "正在缓冲首个片段（最多 18 秒）…")
                    try {
                        withContext(Dispatchers.IO) { lease.awaitReady(chosen.offset) { text -> _state.value = _state.value.copy(progress = text) } }
                    } catch (e: IllegalStateException) {
                        // 首片超时不杀会话：保留 lease/文件列表/选中，再点播放继续等，
                        // 否则弱种死循环（等 18 秒→重取元数据→重选→再等）。
                        if (e.message?.contains("等待下载片段超时") == true) {
                            _state.value = _state.value.copy(busy = false, progress = "",
                                error = "首片缓冲超时，做种者较慢。会话已保留，再点播放继续等待（不会重新取文件列表）")
                            return@launch
                        }
                        throw e
                    }
                    // 同目录字幕（种子内）优先，其次手动附加的字幕文件。
                    val subtitle = withContext(Dispatchers.IO) { lease.subtitleUrl(chosen) }
                        ?: request.subtitleUri
                    payload = PushPayload(url, chosen.name.substringAfterLast('/'),
                        chosen.name.substringAfterLast('.'), subtitle = subtitle)
                    }
                } else {
                    val resolved = PushResolver(getApplication<Application>()).resolve(request.input, request.mode, request.parseService) { text -> _state.value = _state.value.copy(progress = text) }
                    payload = if (resolved.subtitle.isBlank() && request.subtitleUri.isNotBlank())
                        resolved.copy(subtitle = request.subtitleUri) else resolved
                }
                ensureActive()
                val lease: AutoCloseable? = torrent ?: ed2k
                torrent = null; ed2k = null // PushPlayback owns cleanup from this point, even if binding fails.
                PushPlayback.play(getApplication<Application>(), payload, historyToken, request.mode, lease, selected)
                _state.value = _state.value.copy(busy = false, progress = "已交给播放器", opened = System.nanoTime(), files = emptyList())
            } catch (e: CancellationException) {
                if (e is TimeoutCancellationException) _state.value = _state.value.copy(busy = false, error = "请求超时，未发现可用媒体或做种者，请重试", progress = "")
                else _state.value = _state.value.copy(busy = false)
                discard()
            } catch (e: Throwable) {
                discard()
                val message = when {
                    e is dev.yingzhou.app.cloudpan.CloudPanException ->
                        "${e.message}\n${e.diagnosis.advice}".take(900)
                    e is java.io.IOException -> "网络读取失败，请检查地址后重试"
                    e.message?.contains("http", true) == true && !e.message.orEmpty().startsWith("请求失败 HTTP") -> "解析失败，请检查地址或选择其他解析服务"
                    else -> e.message?.takeIf { it.isNotBlank() }?.take(180) ?: "推送失败，请检查输入后重试"
                }
                _state.value = _state.value.copy(busy = false, error = message, progress = "")
            }
        }
    }
    override fun onCleared() { cancel(); super.onCleared() }
}
