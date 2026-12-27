package dev.yingzhou.app.ui.music

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.music.MusicStore
import dev.yingzhou.app.plugin.PluginRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// 作者：无聊
// Lx 音源预置/链接导入：粘贴脚本直链后下载并导入，成功后回调刷新插件列表。
@Composable
fun LxPresetPicker(
    store: MusicStore,
    onMessage: (String) -> Unit,
    showHeader: Boolean = true,
    onImported: () -> Unit = {},
) {
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        if (showHeader) Text("Lx 音源预置")
        Row(Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("音源脚本链接") },
                placeholder = { Text("https://.../latest.js") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Button(
                enabled = !busy && url.isNotBlank(),
                onClick = {
                    val target = url.trim()
                    busy = true
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                val script = PluginRuntime.httpGet(target)
                                    ?: error("下载失败")
                                store.import(script, target.substringAfterLast('/').ifBlank { "latest.js" }).getOrThrow()
                            }
                        }
                        busy = false
                        result.onSuccess { plugin ->
                            url = ""
                            onImported()
                            onMessage("已导入音源：" + plugin.meta.name)
                        }.onFailure { e ->
                            onMessage("导入失败：" + (e.message ?: e.javaClass.simpleName))
                        }
                    }
                },
            ) { Text(if (busy) "导入中" else "导入") }
        }
    }
}
