package dev.yingzhou.app.ui.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.reader.sync.*
import kotlinx.coroutines.*
import java.text.DateFormat
import java.util.Date

/** Archive-style explicit account actions. Opening/loading this dialog never starts network I/O. */
@Composable
fun ReadingSyncDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val backup = remember(context) { ReadingBackupService(context) }
    var url by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var directory by remember { mutableStateOf("Yingzhou/Reading") }
    var busy by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    var progressLabel by remember { mutableStateOf("") }
    var confirmRestore by remember { mutableStateOf(false) }
    var remote by remember { mutableStateOf<List<ReadingRemoteBackup>?>(null) }
    var selected by remember { mutableStateOf<ReadingRemoteBackup?>(null) }
    var downloaded by remember { mutableStateOf<ByteArray?>(null) }
    var preview by remember { mutableStateOf<ReadingBackupPreview?>(null) }
    fun config() = ReadingDavConfig(url, username, password, directory)
    fun changed() { remote = null; selected = null; downloaded = null; preview = null; message = "" }
    fun action(block: suspend () -> String) {
        if (busy) return
        busy = true; failed = false; message = ""; progressLabel = "准备中…"
        scope.launch {
            try { message = block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                failed = true
                message = when (e) {
                    is ReadingSyncException -> e.message.orEmpty()
                    else -> "操作未完成，请检查 HTTPS 地址、账号、目录权限和备份格式；本地书架未清除"
                }
            } finally { busy = false }
        }
    }
    LaunchedEffect(Unit) {
        try {
            val saved = withContext(Dispatchers.IO) { ReadingDavConfig.load() }
            if (saved != null) { url = saved.url; username = saved.username; password = saved.password; directory = saved.directory }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true; message = "已存账号暂时不可读，请重试；不会覆盖原凭据" }
        finally { busy = false }
    }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text("阅读备份与恢复") }, text = {
        Column(Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("WebDAV 账号", style = MaterialTheme.typography.titleSmall)
            Text("仅在点击验证、上传或查看备份时连接服务器。凭据加密保存在本机。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(url, { url = it.take(2048); changed() }, Modifier.fillMaxWidth(), enabled = !busy,
                label = { Text("HTTPS 服务地址") }, placeholder = { Text("https://dav.example.com/dav/") }, singleLine = true)
            OutlinedTextField(username, { username = it.take(512); changed() }, Modifier.fillMaxWidth(), enabled = !busy, label = { Text("用户名") }, singleLine = true)
            OutlinedTextField(password, { password = it.take(4000); changed() }, Modifier.fillMaxWidth(), enabled = !busy,
                label = { Text("密码 / 应用专用密码") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
            OutlinedTextField(directory, { directory = it.take(1024); changed() }, Modifier.fillMaxWidth(), enabled = !busy,
                label = { Text("备份子目录") }, supportingText = { Text("相对于服务地址；上传时创建子目录") }, singleLine = true)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { action { val c = config(); withContext(Dispatchers.IO) { ReadingDavConfig.save(c) }; "账号已加密保存；尚未验证连接" } },
                    enabled = !busy, modifier = Modifier.weight(1f)) { Text("保存账号") }
                OutlinedButton(onClick = { action { progressLabel = "验证 WebDAV 目录…"; val missing = ReadingWebDav(config()).verify(); if (missing) "连接成功；备份目录尚未创建，上传时会创建指定目录" else "连接成功，备份目录可读取；写入权限将在上传时验证" } },
                    enabled = !busy, modifier = Modifier.weight(1f)) { Text("验证连接") }
            }
            HorizontalDivider()
            Text("实际备份范围", style = MaterialTheme.typography.titleSmall)
            Text("书架基础信息、分组和置顶、目录章节位置，以及阅读排版、点击分区、纯文本/富文本阅读偏移。不会上传书源脚本、原始章节令牌、Cookie、请求头或账号。", style = MaterialTheme.typography.bodySmall)
            Text("恢复需要本机已有对应书源；缺失书源及含认证信息的书籍地址会跳过。恢复后重新载入本机目录，不包含正文和封面缓存。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = { action {
                progressLabel = "正在整理本地备份…"
                val dav = ReadingWebDav(config()); val bytes = backup.exportBackup(); val p = ReadingBackupCodec.preview(bytes)
                progressLabel = "正在上传安全备份…"
                dav.upload(bytes); remote = null
                "已上传 ${p.books} 本书、${p.positions} 项阅读偏移。未覆盖或删除任何旧备份。"
            } }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("主动上传阅读备份") }
            OutlinedButton(onClick = { action {
                progressLabel = "正在读取 WebDAV 目录…"
                val dav = ReadingWebDav(config()); remote = dav.list(); selected = null; downloaded = null; preview = null
                if (remote.isNullOrEmpty()) if (dav.isDirectoryMissing) "连接成功；备份目录尚未创建，主动上传时会创建指定目录" else "该目录暂无映舟阅读备份"
                else "已读取 ${remote!!.size} 个备份；请选择一个预览"
            } }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("查看已有备份") }
            remote?.forEach { item ->
                OutlinedButton(onClick = { action {
                    progressLabel = "正在下载备份并校验…"
                    selected = null; downloaded = null; preview = null
                    val bytes = ReadingWebDav(config()).download(item)
                    val p = ReadingBackupCodec.preview(bytes)
                    selected = item; downloaded = bytes; preview = p
                    "预览已就绪，尚未修改本地记录"
                } }, enabled = !busy && item.size <= ReadingBackupCodec.MAX_BYTES, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth()) {
                        Text(item.name, style = MaterialTheme.typography.labelMedium)
                        Text((if (item.size >= 0) "${item.size / 1024} KiB" else "大小未知") + if (item.modified.isNotBlank()) " · ${item.modified}" else "", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            preview?.let { p ->
                HorizontalDivider()
                Text("恢复预览", style = MaterialTheme.typography.titleSmall)
                Text("备份时间：${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(p.createdAt))}", style = MaterialTheme.typography.bodySmall)
                Text("${p.books} 本书 · ${p.groups} 个分组 · ${p.positions} 项阅读偏移 · ${p.preferences} 项阅读偏好", style = MaterialTheme.typography.bodyMedium)
                Text("合并恢复：保留较新的本地章节和偏移；相同时间优先本地。没有时间记录的既有偏好仅补缺，不覆盖。不会移除本地书籍。", style = MaterialTheme.typography.bodySmall)
                Button(onClick = { confirmRestore = true }, enabled = !busy && selected != null && downloaded != null, modifier = Modifier.fillMaxWidth()) { Text("确认合并恢复") }
            }
            if (busy) {
                if (progressLabel.isNotBlank()) Text(progressLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall,
                color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }, confirmButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("完成") } })
    if (confirmRestore) AlertDialog(
        onDismissRequest = { confirmRestore = false },
        title = { Text("确认合并恢复？") },
        text = { Text("恢复将合并书架与阅读进度，不会删除本地书籍；无法撤销。请确认使用刚才预览的备份。") },
        confirmButton = { TextButton(onClick = {
            confirmRestore = false
            action {
                progressLabel = "正在合并到本机…"
                val bytes = downloaded ?: error("预览已失效")
                val result = backup.restore(bytes)
                downloaded = null; preview = null; selected = null
                "恢复完成：新增 ${result.added} 本，更新 ${result.updated} 本，跳过 ${result.skippedSources} 本；合并 ${result.positions} 项偏移、${result.preferences} 项偏好。"
            }
        }, enabled = !busy) { Text("确认恢复") } },
        dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text("取消") } }
    )
}
