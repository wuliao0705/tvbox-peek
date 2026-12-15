package dev.yingzhou.app.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.yingzhou.app.data.LocalSourceDraft
import dev.yingzhou.app.data.LocalSourceStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class CustomSourcesViewModel(val store: LocalSourceStore) : ViewModel() {
    val state = store.state
    val busy = MutableStateFlow(false)
    val error = MutableStateFlow("")
    val message = MutableStateFlow("")
    private fun action(success: String, done: () -> Unit = {}, work: suspend () -> Unit) {
        if (busy.value) return
        busy.value = true; error.value = ""
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { store.awaitLoaded(); work() }
                message.value = success; done()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                // Exception text may contain URL tokens or script contents; never surface or log it.
                error.value = if (e is IllegalArgumentException || e is IllegalStateException)
                    e.message?.takeIf { !it.contains("://") && !it.contains("\n") }?.take(160)
                        ?: "操作失败，请检查填写内容；原记录未更改"
                else "导入或保存失败，请检查文件权限与脚本全文语法；原记录未更改"
            } finally { busy.value = false }
        }
    }
    fun select(id: String, done: () -> Unit) = action("已选择自定义站源", done) { store.activate(id) }
    fun rename(name: String, done: () -> Unit) = action("接口名称已保存", done) { store.renameGroup(name) }
    fun reorder(ids: List<String>) = action("排序已保存") { store.reorder(ids) }
    fun remove(id: String, done: () -> Unit) = action("记录已删除；脚本保留供历史与后台使用", done) { store.remove(id) }
    fun clone(id: String, name: String, done: () -> Unit) = action("已复制为新记录、新 key 和新脚本文件", done) { store.clone(id, name) }
    fun save(id: String?, draft: LocalSourceDraft, uri: Uri?, done: () -> Unit) = action("站源已保存", done) {
        if (id != null) store.update(id, draft, uri)
        else if (uri != null) store.importFromUri(uri, draft)
        else store.create(draft)
    }
}
