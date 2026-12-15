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
    val selected: Int = -1, val parseService: String = "", val opened: Long = 0)

class PushPlayViewModel(application: Application) : AndroidViewModel(application) {
    private val _state = MutableStateFlow(PushPlayState())
    val state = _state.asStateFlow()
    private var job: Job? = null
    private var torrent: TorrentLease? = null
    val services: List<Pair<String, String>> get() = runCatching { PushResolver(getApplication()).parseServices() }.getOrDefault(emptyList())
    fun input(value: String) { if (!_state.value.busy) { discard(); _state.value = _state.value.copy(input = value, error = "", files = emptyList(), selected = -1) } }
    fun mode(value: PushMode) { if (!_state.value.busy) { discard(); _state.value = _state.value.copy(mode = value, error = "", files = emptyList(), selected = -1) } }
    fun interfaceAction(value: InterfaceAction) { _state.value = _state.value.copy(interfaceAction = value, error = "") }
    fun parseService(value: String) { _state.value = _state.value.copy(parseService = value) }
    fun select(index: Int) { if (!_state.value.busy) _state.value = _state.value.copy(selected = index) }
    fun consumeOpened() { _state.value = _state.value.copy(opened = 0) }
    fun cancel() { job?.cancel(); job = null; discard(); _state.value = _state.value.copy(busy = false, progress = "已取消", files = emptyList(), selected = -1) }
    private fun discard() { val old = torrent; torrent = null; if (old != null) CoroutineScope(Dispatchers.IO).launch { old.close() } }
    fun play() {
        if (_state.value.busy) return
        val request = _state.value
        job = viewModelScope.launch {
            _state.value = _state.value.copy(busy = true, error = "", progress = "正在准备…")
            try {
                val payload: PushPayload; var selected: TorrentMedia? = null
                if (request.mode == PushMode.MAGNET) {
                    require(request.input.trim().startsWith("magnet:")) { "请输入 magnet:?xt=urn:btih:… 磁力链接" }
                    if (torrent == null) {
                        torrent = TorrentLease.open(request.input.trim(), File(getApplication<Application>().cacheDir, "push-torrent")) { text -> _state.value = _state.value.copy(progress = text) }
                        _state.value = _state.value.copy(files = torrent!!.files, selected = if (torrent!!.files.size == 1) torrent!!.files.first().index else -1)
                    }
                    val lease = torrent!!
                    selected = lease.files.firstOrNull { it.index == _state.value.selected }
                    if (selected == null) {
                        _state.value = _state.value.copy(busy = false, progress = "请选择要播放的媒体文件")
                        return@launch
                    }
                    val url = withContext(Dispatchers.IO) { lease.select(selected) }
                    _state.value = _state.value.copy(progress = "正在缓冲首个片段（最多 18 秒）…")
                    withContext(Dispatchers.IO) { lease.awaitReady(selected.offset) { text -> _state.value = _state.value.copy(progress = text) } }
                    payload = PushPayload(url, selected.name.substringAfterLast('/'), selected.name.substringAfterLast('.'))
                } else payload = PushResolver(getApplication()).resolve(request.input, request.mode, request.parseService) { text -> _state.value = _state.value.copy(progress = text) }
                ensureActive()
                val lease = torrent
                torrent = null // PushPlayback owns cleanup from this point, even if binding fails.
                PushPlayback.play(getApplication(), payload, request.input.trim(), request.mode, lease, selected)
                _state.value = _state.value.copy(busy = false, progress = "已交给播放器", opened = System.nanoTime(), files = emptyList())
            } catch (e: CancellationException) {
                if (e is TimeoutCancellationException) _state.value = _state.value.copy(busy = false, error = "请求超时，未发现可用媒体或做种者，请重试", progress = "")
                else _state.value = _state.value.copy(busy = false)
                discard()
            } catch (e: Throwable) {
                discard()
                val message = when {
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
