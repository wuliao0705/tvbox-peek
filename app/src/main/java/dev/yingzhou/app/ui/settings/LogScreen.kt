package dev.yingzhou.app.ui.settings

import dev.yingzhou.app.ui.YzSwitch

// 作者：无聊
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.diagnostics.AppLog
import dev.yingzhou.app.diagnostics.LogDiagnose
import dev.yingzhou.app.diagnostics.LogEntry
import dev.yingzhou.app.diagnostics.LogFilter
import dev.yingzhou.app.diagnostics.LogLevel
import dev.yingzhou.app.diagnostics.LogStats
import dev.yingzhou.app.diagnostics.levelEnum
import dev.yingzhou.app.ui.SvgIcon
import dev.yingzhou.app.ui.yzLiquidGlass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private enum class ExportKind(val suffix: String) { READABLE("txt"), JSONL("jsonl") }

/**
 * 日志大改：分级（记录门槛 + 级别筛选带计数）、多维筛选（类别/关键词/请求/慢请求）、
 * 诊断摘要（人读结论）、导出（可读报告 / JSONL / 复制 / 分享）、暂停刷新便于阅读。
 * 筛选/统计/诊断逻辑在 diagnostics/LogQuery.kt 纯逻辑层，这里只做呈现与交互。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogScreen(onBack: () -> Unit) {
    val liveRows by AppLog.entries.collectAsStateWithLifecycle()
    val enabled by AppLog.enabled.collectAsStateWithLifecycle()
    val recordLevel by AppLog.minLevel.collectAsStateWithLifecycle()
    var paused by rememberSaveable { mutableStateOf(false) }
    var frozen by remember { mutableStateOf<List<LogEntry>>(emptyList()) }
    val rows = if (paused) frozen else liveRows
    var query by rememberSaveable { mutableStateOf("") }
    var minLevelName by rememberSaveable { mutableStateOf(LogLevel.DEBUG.name) }
    val minLevel = LogLevel.parse(minLevelName)
    var categories by remember { mutableStateOf<Set<String>>(emptySet()) }
    var onlyRequests by rememberSaveable { mutableStateOf(false) }
    var slowOnly by rememberSaveable { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var exportMenu by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf(ExportKind.READABLE) }
    var message by remember { mutableStateOf("") }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    val filter = LogFilter(query, minLevel, categories, onlyRequests, if (slowOnly) 1000 else 0)
    val selected = remember(rows, filter) { filter.apply(rows).asReversed() }
    val stats = remember(rows) { LogStats.of(rows) }
    val hints = remember(rows) { LogDiagnose.summarize(rows) }
    val report = rows.lastOrNull { it.category == "上次退出" }
    // 计数单遍取自 stats（已 groupBy 算好）：此前每个 chip 都 rows.count
    // 全表扫一遍，级别 4 + 类别 N 次 ×1600 条、日志实时刷新时每帧重扫，
    // 诊断页自己先卡。占用是文件 stat，同样只随条数变化重取。
    val levelAtLeast = remember(stats) {
        LogLevel.entries.associateWith { level ->
            stats.byLevel.entries.sumOf { (l, n) -> if (l.rank >= level.rank) n else 0 } }
    }
    val logBytes = remember(rows.size) { AppLog.bytes() }
    val presentCategories = remember(rows) {
        (listOf("上次退出", "换集") + AppLog.knownCategories + rows.map { it.category }).distinct()
            .filter { cat -> rows.any { it.category == cat } || cat in categories }
    }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) scope.launch {
            message = runCatching {
                withContext(Dispatchers.IO) {
                    val body = if (pendingExport == ExportKind.READABLE)
                        AppLog.exportReadable(selected.asReversed(), filter.describe())
                    else AppLog.export(selected.asReversed())
                    context.contentResolver.openOutputStream(uri)?.use { it.write(body.toByteArray()) }
                        ?: error("文件未打开")
                }
                if (pendingExport == ExportKind.READABLE) "诊断报告已导出" else "JSONL 日志已导出"
            }.getOrElse { dev.yingzhou.app.diagnostics.HumanError.describe(it, "导出失败") }
        }
    }
    fun launchExport(kind: ExportKind) {
        pendingExport = kind
        export.launch("yingzhou-log-${System.currentTimeMillis()}.${kind.suffix}")
    }

    BackHandler(onBack = onBack)
    if (confirmClear) dev.yingzhou.app.ui.YzConfirmDialog(
        title = "清空日志？",
        body = "将移除本机已记录的 ${rows.size} 条诊断条目，包括上次退出报告，清空后不能恢复。",
        confirmLabel = "清空", destructive = true,
        onConfirm = {
            message = runCatching { AppLog.clear(); frozen = emptyList(); "日志已清空" }
                .getOrElse { "部分日志清理失败，请重试" }
            confirmClear = false
        },
        onDismiss = { confirmClear = false })

    Scaffold(
        // 顶部只垫一次：页头/TopAppBar 自带状态栏安全区，Scaffold 不再叠一层空区（哥哥 2026-12-26）。
        contentWindowInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom),containerColor = Color.Transparent, topBar = {
        SettingsSubPageHeader("调试日志",
            if (enabled) "记录中 · ${rows.size} 条" else "已关闭 · ${rows.size} 条",
            onBack) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // 页头功能键统一玻璃座（优化16）：低频清空最左、导出次之、
            // 暂停/恢复最高频贴右缘；不再裸 IconButton + 红字 TextButton 混排。
            dev.yingzhou.app.ui.YzIconButton("delete", "清空日志",
                onClick = { confirmClear = true }, enabled = rows.isNotEmpty(),
                tint = MaterialTheme.colorScheme.error)
            Box {
                dev.yingzhou.app.ui.YzIconButton("download", "导出日志",
                    onClick = { exportMenu = true })
                DropdownMenu(exportMenu, onDismissRequest = { exportMenu = false }) {
                    DropdownMenuItem(text = { Text("导出诊断报告（可读）") },
                        onClick = { exportMenu = false; launchExport(ExportKind.READABLE) })
                    DropdownMenuItem(text = { Text("导出 JSONL（机器读）") },
                        onClick = { exportMenu = false; launchExport(ExportKind.JSONL) })
                    DropdownMenuItem(text = { Text("复制筛选结果") }, onClick = {
                        exportMenu = false
                        clipboard.setText(AnnotatedString(
                            AppLog.exportReadable(selected.asReversed(), filter.describe()).take(100_000)))
                        message = "已复制 ${selected.size} 条筛选结果"
                    })
                    DropdownMenuItem(text = { Text("分享诊断报告") }, onClick = {
                        exportMenu = false
                        val body = AppLog.exportReadable(selected.asReversed(), filter.describe()).take(100_000)
                        runCatching {
                            context.startActivity(Intent.createChooser(
                                Intent(Intent.ACTION_SEND).setType("text/plain")
                                    .putExtra(Intent.EXTRA_SUBJECT, "映舟诊断日志")
                                    .putExtra(Intent.EXTRA_TEXT, body), "分享诊断报告"))
                        }.onFailure { message = dev.yingzhou.app.diagnostics.HumanError.describe(it, "分享失败") }
                    })
                }
            }
            dev.yingzhou.app.ui.YzIconButton("refresh", "刷新日志",
                onClick = {
                    paused = false; frozen = emptyList()
                    message = "已刷新 · ${liveRows.size} 条"
                })
            dev.yingzhou.app.ui.YzIconButton(
                if (paused) "play" else "pause",
                if (paused) "恢复刷新" else "暂停刷新",
                onClick = {
                    if (!paused) frozen = liveRows
                    paused = !paused
                    message = if (paused) "已暂停刷新，列表停在当前快照" else "已恢复实时刷新"
                }, selected = paused)

            }
        }
    }) { padding ->
        // 整页单 LazyColumn：统计/诊断/筛选都随列表滚动，不再固定占大半屏、
        // 下面滑不动（2026-12-16 真机反馈）。
        SettingsInnerPageFrame(Modifier.padding(padding)) {
        LazyColumn(Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = dev.yingzhou.app.ui.YzSpace.page, end = dev.yingzhou.app.ui.YzSpace.page, top = SettingsVisualRules.PAGE_TOP_DP.dp, bottom = 16.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
            verticalArrangement = Arrangement.spacedBy(SettingsVisualRules.INNER_GAP_DP.dp)) {
            item(key = "stats") {
            // 统计头：总量/错误/警告/请求/占用，一眼看健康度；开关与记录级别同卡。
            dev.yingzhou.app.ui.YzGlassCard(Modifier.fillMaxWidth(), contentPadding = 0.dp) {
                Column(Modifier.padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${selected.size} / ${stats.total} 条" +
                                if (paused) " · 已暂停" else "",
                                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text("错误 ${stats.errors} · 警告 ${stats.warnings} · 请求 ${stats.requests}" +
                                " · 占用 ${formatBytes(logBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(if (enabled) "记录中" else "已关闭", style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.width(6.dp))
                        YzSwitch(enabled, AppLog::setEnabled)
                    }
                    if (stats.requests > 0) Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        dev.yingzhou.app.ui.YzChip("2xx ${stats.http2xx}", selected = false)
                        dev.yingzhou.app.ui.YzChip("4xx ${stats.http4xx}",
                            selected = stats.http4xx > 0,
                            onClick = { query = "4"; minLevelName = LogLevel.WARN.name })
                        dev.yingzhou.app.ui.YzChip("5xx ${stats.http5xx}",
                            selected = stats.http5xx > 0,
                            onClick = { minLevelName = LogLevel.ERROR.name })
                        if (stats.failedRequests > 0) dev.yingzhou.app.ui.YzChip(
                            "断连 ${stats.failedRequests}", selected = true,
                            onClick = { onlyRequests = true; minLevelName = LogLevel.ERROR.name })
                        if (stats.slowestMs > 0) dev.yingzhou.app.ui.YzChip(
                            "最慢 ${stats.slowestMs}ms · 均 ${stats.averageMs}ms",
                            selected = slowOnly, onClick = { slowOnly = !slowOnly })
                    }
                    Text("地址与令牌自动脱敏，导出同样脱敏。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("记录级别", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LogLevel.entries.forEach { level ->
                            dev.yingzhou.app.ui.YzChip("${level.label}+", selected = recordLevel == level, onClick = { AppLog.setMinLevel(level) }, enabled = enabled)
                        }
                    }
                }
            }
            }
            // 诊断摘要：结论先行，原始条目在下方；默认只露前 3 条，点开看全部。
            item(key = "diagnosis") {
            var diagExpanded by rememberSaveable { mutableStateOf(false) }
            if (rows.isNotEmpty()) dev.yingzhou.app.ui.YzGlassCard(
                Modifier.fillMaxWidth(),
                onClick = { diagExpanded = !diagExpanded }, contentPadding = 0.dp) {
                Column(Modifier.padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SvgIcon("info", null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(6.dp))
                        Text("诊断摘要", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                    (if (diagExpanded) hints else hints.take(3)).forEach { hint ->
                        Text("· $hint", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            }
            item(key = "report") {
            if (report != null && "上次退出" !in categories) dev.yingzhou.app.ui.YzGlassCard(
                Modifier.fillMaxWidth(),
                onClick = {
                    categories = setOf("上次退出"); minLevelName = LogLevel.DEBUG.name; query = ""
                    onlyRequests = false; slowOnly = false
                }, contentPadding = 0.dp) {
                Row(Modifier.padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(report.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = if (report.levelEnum() == LogLevel.ERROR) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurface)
                    Text("查看详情", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            }
            item(key = "search") {
            OutlinedTextField(query, { query = it.take(200) }, Modifier.fillMaxWidth(),
                singleLine = true, shape = dev.yingzhou.app.ui.YzShape.prowCard,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .55f),
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .45f),
                    focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = .65f),
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .6f)),
                placeholder = { Text("筛选关键词 / 类别 / 错误码（如 403）") },
                leadingIcon = { SvgIcon("search", null) },
                trailingIcon = if (query.isNotEmpty()) ({ IconButton(onClick = { query = "" }) {
                    SvgIcon("close", "清除筛选") } }) else null)
            }
            // 级别筛选（带计数）：点哪级看哪级及以上。
            item(key = "levels") {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LogLevel.entries.forEach { level ->
                    val count = levelAtLeast[level] ?: 0
                    dev.yingzhou.app.ui.YzChip("${level.label}+ $count", selected = minLevel == level, onClick = { minLevelName = level.name })
                }
                dev.yingzhou.app.ui.YzChip("仅请求", selected = onlyRequests, onClick = { onlyRequests = !onlyRequests })
                dev.yingzhou.app.ui.YzChip("仅慢 ≥1s", selected = slowOnly, onClick = { slowOnly = !slowOnly })
            }
            }
            // 类别筛选（多选，空=全部）。
            item(key = "categories") {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                dev.yingzhou.app.ui.YzChip("全部类别", selected = categories.isEmpty(), onClick = { categories = emptySet() })
                presentCategories.forEach { category ->
                    val count = stats.byCategory[category] ?: 0
                    dev.yingzhou.app.ui.YzChip("$category $count", selected = category in categories, onClick = {
                        categories = if (category in categories) categories - category else categories + category
                    })
                }
            }
            }
            if (message.isNotBlank()) item(key = "message") {
                Text(message, style = MaterialTheme.typography.labelSmall)
            }
            if (selected.isEmpty()) item(key = "empty") {
                // 空态与全 App 同面（InlineEmptyState），下一步行动收进卡内。
                dev.yingzhou.app.ui.InlineEmptyState(
                    title = when {
                        !enabled -> "日志记录已关闭"
                        rows.isEmpty() -> "暂无日志"
                        else -> "没有匹配的日志"
                    },
                    hint = when {
                        !enabled -> "打开上方开关后自动记录。"
                        rows.isEmpty() -> "操作 App 后将自动记录。"
                        else -> "换个关键词，或清除筛选看全部。"
                    },
                    icon = dev.yingzhou.app.ui.appGlyph("logs"),
                    modifier = Modifier.padding(top = 12.dp),
                    actionLabel = if (rows.isNotEmpty()) "清除筛选" else "",
                    onAction = if (rows.isNotEmpty()) ({
                        query = ""; minLevelName = LogLevel.DEBUG.name; categories = emptySet()
                        onlyRequests = false; slowOnly = false
                    }) else null,
                )
            } else items(selected, key = { it.id }, contentType = { "log" }) { entry -> LogCard(entry) {
                clipboard.setText(AnnotatedString(AppLog.exportReadable(listOf(entry), "单条")))
                message = "已复制该条日志"
            } }
        }
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format(Locale.ROOT, "%.1f MB", bytes / 1048576.0)
}

@Composable
private fun levelColor(level: LogLevel): Color = when (level) {
    LogLevel.ERROR -> MaterialTheme.colorScheme.error
    LogLevel.WARN -> MaterialTheme.colorScheme.tertiary
    LogLevel.INFO -> MaterialTheme.colorScheme.primary
    LogLevel.DEBUG -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun LogCard(e: LogEntry, copy: () -> Unit) {
    val clock = remember(e.time) { SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT).format(Date(e.time)) }
    val level = e.levelEnum()
    var expanded by rememberSaveable(e.id) { mutableStateOf(e.category == "上次退出") }
    val hasDetail = e.detail.isNotBlank() || e.address.isNotBlank()
    // 液态玻璃紧凑条（哥哥 2026-12-26 诊断区块升级）：与全 App 玻璃卡
    // 同面（渐变+sheen+高光描边），级别靠左缘色轨+徽标区分，不再整卡
    // 平涂红/黄；内边距 12/7 收紧，一屏多看几条。错误/警告色轨加宽。
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth()
        .yzLiquidGlass(colors, dev.yingzhou.app.ui.YzShape.prowCard,
            elevation = 2.dp)
        .then(if (hasDetail) Modifier.clickable { expanded = !expanded } else Modifier)) {
        Box(Modifier.matchParentSize()) {
            Box(Modifier.fillMaxHeight()
                .width(if (level == LogLevel.ERROR || level == LogLevel.WARN) 4.dp else 3.dp)
                .background(levelColor(level).copy(alpha = .85f)))
        }
        Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 10.dp, top = 7.dp, bottom = 7.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(shape = dev.yingzhou.app.ui.YzShape.prowBadge, color = levelColor(level).copy(alpha = .14f)) {
                    Text("${level.label} ${level.name}", Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
                        color = levelColor(level))
                }
                Text(e.category, style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                Text(clock, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                IconButton(onClick = copy, modifier = Modifier.size(36.dp)) { SvgIcon("copy", "复制日志", Modifier.size(17.dp)) }
            }
            Text(e.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            val meta = listOfNotNull(
                e.status.takeIf { it != 0 }?.let { "HTTP $it" },
                e.elapsedMs.takeIf { it > 0 }?.let { "$it ms" },
                e.method.takeIf { it.isNotBlank() },
            )
            if (meta.isNotEmpty()) Text(meta.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = if (e.status >= 400) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant)
            if (expanded) {
                if (e.address.isNotBlank()) Text(e.address, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (e.detail.isNotBlank()) Text(e.detail, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (hasDetail) {
                Text("点开看详情", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
