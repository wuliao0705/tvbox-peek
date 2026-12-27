package dev.yingzhou.app.ui.reader
import androidx.compose.foundation.shape.RoundedCornerShape

import dev.yingzhou.app.ui.yzOutlinedTextFieldColors

import dev.yingzhou.app.ui.YzShape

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
    // 完整备份（本地文件）：书源/书签/替换/本地书清单，不上 WebDAV。
    val fullBackup = remember(context) { FullBackupService(context) }
    var fullBytes by remember { mutableStateOf<ByteArray?>(null) }
    var fullPreview by remember { mutableStateOf<FullBackupCodec.Preview?>(null) }
    var confirmFullRestore by remember { mutableStateOf(false) }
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
    val fullExporter = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) action {
            progressLabel = "正在整理完整备份…"
            val bytes = fullBackup.export()
            val p = FullBackupCodec.preview(bytes)
            withContext(Dispatchers.IO) {
                context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
                    ?: error("无法写入导出文件")
            }
            "完整备份已导出：${p.books} 本书、${p.sources} 个书源、${p.bookmarkBooks} 本书的书签、${p.replaceRules} 条替换、${p.localBooks} 本本地书清单。不含 Cookie/密码/本地书文件。"
        }
    }
    val fullImporter = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) action {
            progressLabel = "正在读取并校验完整备份…"
            val bytes = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        require(out.size().toLong() + count <= FullBackupCodec.MAX_BYTES) {
                            "完整备份超过 64 MiB" }
                        out.write(buffer, 0, count)
                    }
                    out.toByteArray()
                } ?: error("无法读取所选文件")
            }
            fullPreview = FullBackupCodec.preview(bytes)
            fullBytes = bytes
            "完整备份预览已就绪，尚未修改本地记录"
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
    val busyEscape = dev.yingzhou.app.ui.rememberBusyEscape(busy)
    AlertDialog(onDismissRequest = { if (!busy || busyEscape) onDismiss() }, title = { Text("阅读备份与恢复") }, text = {
        Column(Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ReaderSectionHeader("WebDAV 账号", "仅在点击验证、上传或查看备份时连接服务器。凭据加密保存在本机。")
            OutlinedTextField(url, { url = it.take(2048); changed() }, Modifier.fillMaxWidth(), enabled = !busy,
                label = { Text("HTTPS 服务地址") }, placeholder = { Text("https://dav.example.com/dav/") }, singleLine = true, colors = yzOutlinedTextFieldColors(), shape = RoundedCornerShape(12.dp))
            OutlinedTextField(username, { username = it.take(512); changed() }, Modifier.fillMaxWidth(), enabled = !busy, label = { Text("用户名") }, singleLine = true, colors = yzOutlinedTextFieldColors(), shape = RoundedCornerShape(12.dp))
            OutlinedTextField(password, { password = it.take(4000); changed() }, Modifier.fillMaxWidth(), enabled = !busy,
                label = { Text("密码 / 应用专用密码") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), colors = yzOutlinedTextFieldColors(), shape = RoundedCornerShape(12.dp))
            OutlinedTextField(directory, { directory = it.take(1024); changed() }, Modifier.fillMaxWidth(), enabled = !busy,
                label = { Text("备份子目录") }, supportingText = { Text("相对于服务地址；上传时创建子目录") }, singleLine = true, colors = yzOutlinedTextFieldColors(), shape = RoundedCornerShape(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { action { val c = config(); withContext(Dispatchers.IO) { ReadingDavConfig.save(c) }; "账号已加密保存；尚未验证连接" } },
                    enabled = !busy, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("保存账号") }
                OutlinedButton(onClick = { action { progressLabel = "验证 WebDAV 目录…"; val missing = ReadingWebDav(config()).verify(); if (missing) "连接成功；备份目录尚未创建，上传时会创建指定目录" else "连接成功，备份目录可读取；写入权限将在上传时验证" } },
                    enabled = !busy, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("验证连接") }
            }
            Spacer(Modifier.height(2.dp))
            ReaderSectionHeader("实际备份范围")
            Text("书架基础信息、分组和置顶、目录章节位置，以及阅读排版、点击分区、纯文本/富文本阅读偏移。不会上传书源脚本、原始章节令牌、Cookie、请求头或账号。", style = MaterialTheme.typography.bodySmall)
            Text("恢复需要本机已有对应书源；缺失书源及含认证信息的书籍地址会跳过。恢复后重新载入本机目录，不包含正文和封面缓存。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = { action {
                progressLabel = "正在整理本地备份…"
                val dav = ReadingWebDav(config()); val bytes = backup.exportBackup(); val p = ReadingBackupCodec.preview(bytes)
                progressLabel = "正在上传安全备份…"
                dav.upload(bytes); remote = null
                "已上传 ${p.books} 本书、${p.positions} 项阅读偏移。未覆盖或删除任何旧备份。"
            } }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("主动上传阅读备份") }
            OutlinedButton(onClick = { action {
                progressLabel = "正在读取 WebDAV 目录…"
                val dav = ReadingWebDav(config()); remote = dav.list(); selected = null; downloaded = null; preview = null
                if (remote.isNullOrEmpty()) if (dav.isDirectoryMissing) "连接成功；备份目录尚未创建，主动上传时会创建指定目录" else "该目录暂无映舟阅读备份"
                else "已读取 ${remote!!.size} 个备份；请选择一个预览"
            } }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("查看已有备份") }
            if (remote != null && remote!!.isEmpty())
                ReaderEmptyState("暂无阅读备份", "主动上传一次后，这里会出现可恢复的备份。")
            remote?.forEach { item ->
                ReaderChoiceRow(item.name, selected = selected == item,
                    subtitle = (if (item.size >= 0) "${item.size / 1024} KiB" else "大小未知") +
                        if (item.modified.isNotBlank()) " · ${item.modified}" else "",
                    enabled = !busy && item.size <= ReadingBackupCodec.MAX_BYTES,
                    onClick = { action {
                        progressLabel = "正在下载备份并校验…"
                        selected = null; downloaded = null; preview = null
                        val bytes = ReadingWebDav(config()).download(item)
                        val p = ReadingBackupCodec.preview(bytes)
                        selected = item; downloaded = bytes; preview = p
                        "预览已就绪，尚未修改本地记录"
                    } })
            }
            preview?.let { p ->
                Spacer(Modifier.height(2.dp))
                ReaderSectionHeader("恢复预览")
                Text("备份时间：${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(p.createdAt))}", style = MaterialTheme.typography.bodySmall)
                Text("${p.books} 本书 · ${p.groups} 个分组 · ${p.positions} 项阅读偏移 · ${p.preferences} 项阅读偏好", style = MaterialTheme.typography.bodyMedium)
                Text("合并恢复：保留较新的本地章节和偏移；相同时间优先本地。没有时间记录的既有偏好仅补缺，不覆盖。不会移除本地书籍。", style = MaterialTheme.typography.bodySmall)
                Button(onClick = { confirmRestore = true }, enabled = !busy && selected != null && downloaded != null, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("确认合并恢复") }
            }
            Spacer(Modifier.height(2.dp))
            ReaderSectionHeader("完整备份（本地文件）")
            Text("含书源 JSON、书签、替换规则、本地书清单与上述书架进度；永不含 Cookie、密码、登录信息和本地书文件本体。只导出到你选的文件，不上传。恢复前自动留一份恢复前快照。",
                style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    runCatching { fullExporter.launch("映舟阅读完整备份.json") }
                        .onFailure { message = "没有可用的文件选择器"; failed = true }
                }, enabled = !busy, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("导出完整备份") }
                OutlinedButton(onClick = {
                    runCatching { fullImporter.launch(arrayOf("application/json", "*/*")) }
                        .onFailure { message = "没有可用的文件选择器"; failed = true }
                }, enabled = !busy, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("从文件恢复") }
            }
            fullPreview?.let { p ->
                Text("完整备份预览：${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(p.createdAt))} · ${p.books} 本书 · ${p.sources} 个书源 · ${p.bookmarkBooks} 本书的书签 · ${p.replaceRules} 条替换 · ${p.localBooks} 本本地书清单",
                    style = MaterialTheme.typography.bodyMedium)
                Text("合并恢复：书源按地址合并（保启用状态），已有书签不覆盖，本地书缺文件需重新导入。恢复前自动快照。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = { confirmFullRestore = true }, enabled = !busy && fullBytes != null,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("确认恢复完整备份") }
            }
            if (busy) {
                if (progressLabel.isNotBlank()) Text(progressLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LinearProgressIndicator(Modifier.fillMaxWidth())
                if (busyEscape) dev.yingzhou.app.ui.BusyEscapeHint()
            }
            if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall,
                color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }, confirmButton = { TextButton(onClick = onDismiss, enabled = !busy || busyEscape) { Text("完成") } })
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
    if (confirmFullRestore) AlertDialog(
        onDismissRequest = { confirmFullRestore = false },
        title = { Text("确认恢复完整备份？") },
        text = { Text("将合并书源、书签、替换与书架进度；恢复前自动保存快照，本地书文件不在备份内。") },
        confirmButton = { TextButton(onClick = {
            confirmFullRestore = false
            action {
                progressLabel = "正在恢复完整备份（先留快照）…"
                val bytes = fullBytes ?: error("预览已失效")
                val result = fullBackup.restore(bytes)
                fullBytes = null; fullPreview = null
                "完整恢复完成：书源 ${result.sourcesAdded} 个（跳过 ${result.sourcesSkipped}），书架新增 ${result.booksAdded}、更新 ${result.booksUpdated}，书签 ${result.bookmarkBooks} 本" +
                    if (result.localMissing > 0) "；${result.localMissing} 本本地书缺文件，请重新导入原文件" else ""
            }
        }, enabled = !busy) { Text("确认恢复") } },
        dismissButton = { TextButton(onClick = { confirmFullRestore = false }) { Text("取消") } }
    )
}
