package dev.yingzhou.app.importing

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Retains ongoing reads/commits across rotation; private journals also survive process recreation. */
internal class PythonImportViewModel : ViewModel() {
    val sessions = mutableStateListOf<PythonImportSession>()
    var operations by mutableIntStateOf(0)
        private set
    var revision by mutableIntStateOf(0)
        private set
    private val cancellation = PythonImportCancellation()
    var error by mutableStateOf("")
        private set
    val busy: Boolean get() = operations > 0
    val sessionIds: List<String> get() = sessions.map { it.id }
    private var restored = false

    fun restore(root: File, ids: List<String>) {
        if (restored) return
        restored = true
        // Snapshot the old IDs before receiving new grants. Restore can never rewrite a live read.
        // 目录扫描+日志解析是文件 IO，不占冷启动主线程；ids 已同步快照。
        operations++
        viewModelScope.launch {
            try {
                val oldIds = withContext(Dispatchers.IO) {
                    (ids + PythonImportSession.pendingIds(root)).distinct()
                }
                if (oldIds.isEmpty()) return@launch
                val recovered = withContext(Dispatchers.IO) {
                    oldIds.mapNotNull { id -> runCatching { PythonImportSession.restore(root, id) }.getOrNull() }
                }
                recovered.filter { !it.acknowledged && it.id !in sessionIds }.forEach { sessions.add(it) }
                if (recovered.size != oldIds.size) error = "部分待导入文件恢复失败，请重新分享。"
            } finally { operations--; revision++ }
        }
    }
    /** Returns only after the delivery identity is durably registered; byte reading stays on IO. */
    fun capture(root: File, attachments: List<PythonImportSession.Attachment>): Boolean {
        val session = runCatching { PythonImportSession.create(root, attachments.size) }
            .getOrElse { error = "文件暂存失败，请重新分享。"; return false }
        val cancelled = cancellation.checkpoint()
        sessions.add(session); operations++
        viewModelScope.launch {
            try { withContext(Dispatchers.IO) {
                session.capture(attachments, cancelled, { viewModelScope.launch { revision++ } })
                if (cancelled()) session.cancel()
            } } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (_: Exception) { error = "文件读取中断，请重新分享。"
            } finally { operations--; revision++ }
        }
        return true
    }
    fun confirm(import: suspend (File, String, String) -> Unit) {
        if (busy) return
        operations++
        val snapshot = sessions.toList()
        val cancelled = cancellation.checkpoint()
        viewModelScope.launch {
            try { withContext(Dispatchers.IO) {
                snapshot.forEach { it.commit(import, cancelled, { viewModelScope.launch { revision++ } }) }
            } } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (_: Exception) { error = "导入中断，已保存的项目会保留。"
            } finally { operations--; revision++ }
        }
    }
    fun cancel() {
        cancellation.cancelAll()
        if (!busy) {
            sessions.forEach { runCatching { it.cancel() }.onFailure { error = "暂存清理失败，请稍后重试。" } }
            revision++
        }
    }
    fun dismiss() {
        if (busy) { cancel(); return }
        cancellation.cancelAll()
        sessions.forEach { session ->
            runCatching { session.acknowledge() }.onFailure { error = "暂存清理失败，请稍后重试。" }
        }
        if (error.isBlank()) sessions.clear()
        revision++
    }
    fun clearError() { error = "" }
}
