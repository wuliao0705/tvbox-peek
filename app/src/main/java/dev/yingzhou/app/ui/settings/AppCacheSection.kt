package dev.yingzhou.app.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.yingzhou.app.data.AppCacheManager
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Insert as a single SettingsHubScreen LazyColumn item: item { AppCacheSection() }. */
@Composable
fun AppCacheSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val manager = remember(context) { AppCacheManager(context) }
    val scope = rememberCoroutineScope()
    var size by remember { mutableStateOf<AppCacheManager.Size?>(null) }
    var busy by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var readFailed by remember { mutableStateOf(false) }
    var feedbackError by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh++
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(manager, refresh) {
        // 清理进行中回前台不并发读大小，避免旧读取结果覆盖清理结果。
        if (busy) return@LaunchedEffect
        loading = true
        readFailed = false
        if (feedbackError) feedback = null
        feedbackError = false
        try {
            val result = manager.size()
            size = result
            if (result.failedCount > 0) {
                readFailed = true
                feedbackError = true
                feedback = "部分缓存无法读取，显示大小可能不完整。可重新读取，或尝试清理。"
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            size = null
            readFailed = true
            feedbackError = true
            feedback = "读取缓存大小失败，请重新读取后再试。"
        }
        finally { loading = false }
    }
    SettingsSection("缓存与存储", modifier = modifier) {
                SettingsNavigationRow("应用缓存",
                    when {
                        busy -> "正在清理，请稍候"
                        loading -> "正在计算缓存大小…"
                        readFailed && (size?.bytes ?: 0L) == 0L -> "部分缓存无法读取，暂时无法确认大小"
                        size == null -> "暂时无法读取缓存大小"
                        size?.bytes == 0L -> "暂无可清理缓存"
                        readFailed -> "已读取 ${formatCacheBytes(size!!.bytes)}，结果可能不完整"
                        else -> "${formatCacheBytes(size!!.bytes)} · 图片与网络请求"
                    }, onClick = { confirm = true }, enabled = !busy && !loading, icon = "storage")
        if (feedback != null || busy || loading || readFailed) Column(
            Modifier.fillMaxWidth().padding(start = dev.yingzhou.app.ui.YzSpace.page, end = dev.yingzhou.app.ui.YzSpace.page, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            feedback?.let {
                Text(it, style = MaterialTheme.typography.bodySmall,
                    color = if (feedbackError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            if (busy || loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (readFailed && !busy && !loading) {
                OutlinedButton(onClick = { refresh++ }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("重新读取")
                }
            }
        }
        SettingsDivider()
        // 磁力缓存（最高 8GB）此前不进设置统计、清理也清不到，用户以为清了其实没清。
        MagnetCacheRow(refresh)
    }
    val busyEscape = dev.yingzhou.app.ui.rememberBusyEscape(busy)
    if (confirm) dev.yingzhou.app.ui.YzConfirmDialog(
        title = "清除应用缓存？",
        body = "将清理图片和网络请求缓存（封面及图集图片），需要时会重新下载。\n\n" +
            "保留书源、书架、收藏、历史、阅读进度、主题和壁纸，以及账户数据。当前播放和下载暂存不会清理。",
        confirmLabel = "确认清理", destructive = true,
        confirmEnabled = !busy, cancelEnabled = !busy || busyEscape,
        dismissible = !busy || busyEscape,
        extraContent = { if (busyEscape) dev.yingzhou.app.ui.BusyEscapeHint() },
        onConfirm = {
            if (!busy) {
                busy = true
                confirm = false
                feedback = null
                feedbackError = false
                scope.launch {
                    try {
                        val result = manager.clear()
                        size = AppCacheManager.Size(result.remainingBytes, result.failedCount)
                        readFailed = result.failedCount > 0
                        feedbackError = result.failedCount > 0
                        feedback = "已清理 ${formatCacheBytes(result.removedBytes)}，剩余 ${formatCacheBytes(result.remainingBytes)}。" +
                            if (result.failedCount > 0) "有 ${result.failedCount} 项未能清理，可点击应用缓存重试。" else "新请求可能继续生成缓存。"
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) {
                        feedbackError = true
                        feedback = "清理未完成，请点击应用缓存重试，或重新读取大小。"
                        readFailed = true
                    }
                    finally { busy = false }
                }
            }
        },
        onDismiss = { if (!busy || busyEscape) confirm = false },
    )
}

private fun formatCacheBytes(bytes: Long): String {
    val value = bytes.coerceAtLeast(0)
    return when {
        value < 1024 -> "$value B"
        value < 1024L * 1024 -> String.format(Locale.ROOT, "%.1f KiB", value / 1024.0)
        value < 1024L * 1024 * 1024 -> String.format(Locale.ROOT, "%.1f MiB", value / (1024.0 * 1024))
        else -> String.format(Locale.ROOT, "%.2f GiB", value / (1024.0 * 1024 * 1024))
    }
}

/** 磁力缓存行：大小/种子数/清理（正在播放的种子不删，历史引用的种子本体保留）。 */
@Composable
private fun MagnetCacheRow(refresh: Int) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var bytes by remember { mutableLongStateOf(-1L) }
    var entries by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(refresh, reload) {
        val list = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            dev.yingzhou.app.push.TorrentCacheManager.entries(
                java.io.File(context.cacheDir, "push-torrent"))
        }
        bytes = list.sumOf { it.bytes }; entries = list.size
    }
    SettingsNavigationRow("磁力缓存",
        when {
            busy -> "正在清理，请稍候"
            bytes < 0 -> "正在计算缓存大小…"
            bytes == 0L -> "暂无磁力缓存"
            else -> "${formatCacheBytes(bytes)} · $entries 个种子，点按清理"
        },
        // 优化27-A 防误触：与上方应用缓存同口径，点按先确认再清理，
        // 不再一触即删（最高 8GB，误删要重新下载）。
        onClick = { if (!busy && bytes > 0L) confirm = true },
        enabled = !busy && bytes > 0L, icon = "storage")
    if (confirm) dev.yingzhou.app.ui.YzConfirmDialog(
        title = "清除磁力缓存？",
        body = "将清理 ${formatCacheBytes(bytes)} 磁力缓存（$entries 个种子）。" +
            "正在播放的种子和历史引用的种子本体不会删；其余下次播放需重新下载。",
        confirmLabel = "确认清理", destructive = true,
        confirmEnabled = !busy,
        onConfirm = {
            confirm = false
            if (busy || bytes <= 0L) return@YzConfirmDialog
            busy = true; note = ""
            scope.launch {
                val freed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    var total = dev.yingzhou.app.push.TorrentCacheManager.clear(
                        java.io.File(context.cacheDir, "push-torrent"),
                        dev.yingzhou.app.push.TorrentLease.activeCacheNames())
                    runCatching {
                        val referenced = context.getSharedPreferences(
                            "push_history_v1", android.content.Context.MODE_PRIVATE)
                            .all.values.filterIsInstance<String>()
                            .flatMap { Regex("torrent-file:([a-f0-9]+\\.torrent)")
                                .findAll(it).map { m -> m.groupValues[1] } }.toSet()
                        java.io.File(context.filesDir, "push-torrents").listFiles()?.forEach { file ->
                            if (file.name !in referenced && file.isFile) {
                                val size = file.length(); if (file.delete()) total += size
                            }
                        }
                    }
                    total
                }
                note = if (freed > 0) "已清理磁力缓存 ${formatCacheBytes(freed)}（正在播放的种子未删）"
                    else "没有可清理的磁力缓存"
                busy = false; reload++
            }
        },
        onDismiss = { confirm = false })
    if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = dev.yingzhou.app.ui.YzSpace.page, end = dev.yingzhou.app.ui.YzSpace.page, bottom = 8.dp))
}
