package dev.yingzhou.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import dev.yingzhou.app.ui.medialist.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.subscription.SubscriptionConfig
import dev.yingzhou.app.subscription.configsByRecentUse
import dev.yingzhou.app.subscription.SubscriptionUrls
import dev.yingzhou.app.ui.InlineEmptyState

/**
 * 粘贴清洗：整段粘贴（长度跳变）或带空白/零宽/全角符号时立刻洗成纯地址，
 * 逐字输入不打扰。掩码框里看不见脏字符，必须在粘贴当下就处理。
 */
internal fun cleanPastedUrl(old: String, new: String): String {
    val pasteLike = new.length - old.length > 1 ||
        new.any { it.isWhitespace() || it in "\u200B\u200C\u200D\uFEFF" || it.code in 0xFF01..0xFF5E }
    return if (pasteLike) SubscriptionUrls.cleanInput(new) else new
}

/** Tap an interface to use it; site selection stays separate. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InterfaceManagementScreen(vm: SettingsViewModel, onSelectSites: ((String) -> Unit)? = null,
    onLocalManage: (() -> Unit)? = null, customSourceCount: Int? = null,
    initialSubscriptionUrl: String? = null, onBack: (() -> Unit)? = null) {
    val localState by dev.yingzhou.app.AppGraph.content.local.state.collectAsState()
    val state by vm.subscriptionState.collectAsState()
    val query by vm.subscriptionQuery.collectAsState()
    val sources by vm.sources.collectAsState()
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val busy by vm.busy.collectAsState()
    val busyEscape = dev.yingzhou.app.ui.rememberBusyEscape(busy)
    val error by vm.subscriptionError.collectAsState()
    val lineSelection by vm.subscriptionLines.collectAsState()
    val message by vm.message.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var adding by remember { mutableStateOf(false) }
    var fileImport by remember { mutableStateOf(false) }
    var fileTarget by remember { mutableStateOf<SubscriptionConfig?>(null) }
    LaunchedEffect(initialSubscriptionUrl) {
        initialSubscriptionUrl?.takeIf { it.isNotBlank() }?.let {
            vm.subscriptionUrl.value = it
            adding = true
        }
    }
    var editing by remember { mutableStateOf<SubscriptionConfig?>(null) }
    var deleting by remember { mutableStateOf<SubscriptionConfig?>(null) }
    var rollingBack by remember { mutableStateOf<dev.yingzhou.app.subscription.ConfigSnapshotMeta?>(null) }
    var siteGroup by remember { mutableStateOf<String?>(null) }
    var localFallback by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.refreshSources() }
    LaunchedEffect(message) { message?.let { snackbar.showSnackbar(it.text); vm.clearMessage() } }
    val canAdd = state.loaded && !busy
    // 功能设计升级（37H）：状态筛选与搜索叠加，当前/本地/网络/异常一眼分开。
    var statusFilter by remember { mutableIntStateOf(0) } // 0 全部 1 当前使用 2 本地文件 3 网络接口 4 有异常
    val errorCount = state.configs.count { state.errors[it.id] != null }
    // 与切换接口弹层同一口径：最近使用的排最前，搜索/筛选在此序上叠加。
    val filtered = state.configsByRecentUse().filter { config ->
        (config.label.contains(query, true) || interfaceHost(config.url).contains(query, true)) &&
            when (statusFilter) {
                1 -> config.id == state.selectedConfigId
                2 -> config.importedFromFile
                3 -> !config.importedFromFile
                4 -> state.errors[config.id] != null
                else -> true
            }
    }
    Scaffold(containerColor = Color.Transparent, topBar = {
        MediaTopBar("接口管理", onBack) {
            MediaAction(dev.yingzhou.app.ui.appGlyph("folder"), "导入文件", canAdd) { fileTarget = null; fileImport = true }
            MediaAction(dev.yingzhou.app.ui.appGlyph("add"), "新增接口", canAdd, tint = MaterialTheme.colorScheme.primary) { adding = true }
        }
    }, snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(),
            contentPadding = PaddingValues(bottom = 24.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current)) {
            item {
                MediaQuery(query, { vm.subscriptionQuery.value = it }, "搜索接口名称或域名",
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                if (state.loaded && state.configs.isNotEmpty()) {
                    val currentLabel = state.configs.firstOrNull { it.id == state.selectedConfigId }?.label
                        ?: if (state.selectedConfigId == "local") "本地自定义站源" else "未选择"
                    Text("当前使用：$currentLabel · 共 ${state.configs.size} 个接口" +
                        if (errorCount > 0) " · $errorCount 个有异常" else "",
                        Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (errorCount > 0) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("全部 ${state.configs.size}", "当前使用",
                            "本地文件 ${state.configs.count { it.importedFromFile }}",
                            "网络接口 ${state.configs.count { !it.importedFromFile }}",
                            "有异常 $errorCount").forEachIndexed { index, label ->
                            dev.yingzhou.app.ui.YzChip(label, selected = statusFilter == index,
                                enabled = index != 4 || errorCount > 0,
                                onClick = { statusFilter = index })
                        }
                    }
                }
                if (!state.loaded || busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (error.isNotBlank()) Text(error, Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
            item(key = "builtin-custom-interface") {
                Row(Modifier.fillMaxWidth().clickable(enabled = canAdd, onClickLabel = "使用本地接口") {
                    vm.selectSubscriptionConfig("local")
                }.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    SourceSummary(localState.groupName.ifBlank { "自定义站源" },
                        "本地 · ${customSourceCount ?: sources.size} 个站源", state.selectedConfigId == "local", dev.yingzhou.app.ui.appGlyph("folder"))
                    TextButton(onClick = { onLocalManage?.invoke() ?: run { localFallback = true } }) { Text("管理") }
                }
                MediaDivider(Modifier.padding(horizontal = 16.dp))
            }
            item {
                Row(Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp, end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("导入的接口", style = MaterialTheme.typography.titleSmall)
                    Text(if (filtered.size == state.configs.size) filtered.size.toString()
                        else "${filtered.size}/${state.configs.size}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (state.loaded && filtered.isEmpty()) Box(
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    InlineEmptyState(
                        if (state.configs.isEmpty()) "还没有接口" else "没有匹配的接口",
                        if (state.configs.isEmpty()) "从右上角添加地址或导入文件。"
                        else "换个关键词，或清空搜索与状态筛选看看全部接口。",
                        icon = dev.yingzhou.app.ui.appGlyph("globe"),
                        actionLabel = if (state.configs.isEmpty()) "添加接口" else "查看全部",
                        onAction = if (state.configs.isEmpty()) ({ adding = true })
                            else ({ vm.subscriptionQuery.value = ""; statusFilter = 0 }),
                    )
                }
            }
            items(filtered, key = { it.id }) { config ->
                val current = config.id == state.selectedConfigId
                val refreshOnTap = current && !config.importedFromFile
                val origin = if (config.importedFromFile) "本地文件" else interfaceHost(config.url)
                val currentSite = config.sites.firstOrNull { it.id == state.selectedSiteId }
                Row(Modifier.fillMaxWidth().clickable(enabled = !busy,
                    onClickLabel = if (refreshOnTap) "更新接口" else "使用接口") {
                    if (refreshOnTap) vm.updateSubscription(config.id) else vm.selectSubscriptionConfig(config.id)
                }.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    SourceSummary(config.label, "${config.importSummary} · $origin", current,
                        if (config.importedFromFile) dev.yingzhou.app.ui.appGlyph("folder") else dev.yingzhou.app.ui.appGlyph("link"),
                        detail = if (current) currentSite?.name ?: "请选择站点" else null,
                        error = state.errors[config.id])
                    TextButton(onClick = { onSelectSites?.invoke(config.id) ?: run { siteGroup = config.id } },
                        enabled = !busy) { Text("选择站点") }
                    SourceOverflow(config.label, !busy) { dismiss ->
                        SourceMenuAction(if (config.importedFromFile) "重新选择文件" else "更新", dev.yingzhou.app.ui.appGlyph("refresh")) {
                            dismiss()
                            if (config.importedFromFile) { fileTarget = config; fileImport = true }
                            else vm.updateSubscription(config.id)
                        }
                        SourceMenuAction("编辑", dev.yingzhou.app.ui.appGlyph("edit")) { dismiss(); editing = config }
                        SourceMenuAction("复制链接", dev.yingzhou.app.ui.appGlyph("copy")) {
                            dismiss()
                            clipboard.setText(androidx.compose.ui.text.AnnotatedString(config.url))
                        }
                        SourceMenuAction("删除", dev.yingzhou.app.ui.appGlyph("delete"), destructive = true) { dismiss(); deleting = config }
                    }
                }
                MediaDivider(Modifier.padding(start = 50.dp, end = 16.dp))
            }
            if (state.history.isNotEmpty()) {
                item {
                    Text("历史配置", Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.titleSmall)
                    Text("更新接口前自动保存旧版，每接口留最近 5 份；回滚前也会先存当前版，可反悔。",
                        Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(state.history, key = { it.snapshotId }) { snap ->
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                            Text(snap.label.ifBlank { "未命名接口" },
                                style = MaterialTheme.typography.bodyLarge, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            Text("${java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA).format(java.util.Date(snap.savedAt))} · ${snap.siteCount} 个站点 · ${interfaceHost(snap.url).ifBlank { "本地文件" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { rollingBack = snap }, enabled = !busy) { Text("回滚") }
                    }
                    MediaDivider(Modifier.padding(start = 16.dp, end = 16.dp))
                }
            }
        }
    }
    if (lineSelection == null) {
        if (fileImport) FileConfigurationEditor(fileTarget, vm) { fileImport = false; fileTarget = null }
        if (adding || editing != null) InterfaceEditor(editing, vm) { adding = false; editing = null }
    }
    lineSelection?.let { selection ->
        AlertDialog(onDismissRequest = { vm.dismissSubscriptionLines() }, title = { Text("选择接口线路") }, text = {
            Column {
                Text("检测到 ${selection.lines.size} 条线路，选择后才下载。导入后仍需选择接口内站点。", style = MaterialTheme.typography.bodySmall)
                if (selection.invalidCount > 0) Text("已隔离 ${selection.invalidCount} 条无效线路", style = MaterialTheme.typography.bodySmall)
                if (busyEscape) dev.yingzhou.app.ui.BusyEscapeHint()
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(selection.lines.size, key = { index -> selection.lines[index].url }) { index ->
                        val line = selection.lines[index]
                        ListItem(headlineContent = { Text(line.name) },
                            supportingContent = { Text(interfaceHost(line.url)) },
                            modifier = Modifier.clickable(enabled = !busy) { vm.chooseSubscriptionLine(index) })
                    }
                }
            }
        }, confirmButton = {}, dismissButton = { TextButton(onClick = { vm.dismissSubscriptionLines() }, enabled = !busy || busyEscape) { Text("取消") } })
    }
    deleting?.let { config -> AlertDialog(onDismissRequest = { deleting = null }, title = { Text("删除接口？") },
        text = { Text("删除「${config.label}」及其 ${config.sites.size} 个站点？" +
            (if (config.id == state.selectedConfigId) "它正是当前使用的接口，删除后需要重新选择接口。" else "") +
            "正在播放的内容会继续，接口地址删除后需重新导入。") },
        confirmButton = { TextButton(onClick = { deleting = null; vm.removeSubscription(config.id) }) {
            Text("确认删除", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } }) }
    rollingBack?.let { snap -> AlertDialog(onDismissRequest = { rollingBack = null },
        title = { Text("回滚到历史配置？") },
        text = { Text("把「${snap.label}」恢复成 ${java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA).format(java.util.Date(snap.savedAt))} 保存的版本（${snap.siteCount} 个站点）？当前版本会先自动存一份，回滚后还能再切回来。") },
        confirmButton = { TextButton(onClick = { rollingBack = null; vm.rollbackSubscription(snap.snapshotId) }) { Text("确认回滚") } },
        dismissButton = { TextButton(onClick = { rollingBack = null }) { Text("取消") } }) }
    siteGroup?.let { InterfaceSiteDialog(it, vm) { siteGroup = null } }
    if (localFallback) androidx.compose.ui.window.Dialog(onDismissRequest = { localFallback = false },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            SettingsScreen(onBack = { localFallback = false }, vm = vm, isRoot = false)
        }
    }
}

internal fun interfaceHost(url: String): String = runCatching { java.net.URI(url).host.orEmpty() }.getOrDefault("")

@Composable
private fun InterfaceEditor(config: SubscriptionConfig?, vm: SettingsViewModel, onDismiss: () -> Unit) {
    var name by androidx.compose.runtime.saveable.rememberSaveable(config?.id) { mutableStateOf(config?.label ?: vm.subscriptionName.value) }
    var url by androidx.compose.runtime.saveable.rememberSaveable(config?.id) { mutableStateOf(config?.url ?: vm.subscriptionUrl.value) }
    // 默认明文：粘贴的地址要能当场核对，圆点掩码只会把脏字符藏到报错时。
    var reveal by remember(config?.id) { mutableStateOf(true) }
    val busy by vm.busy.collectAsState()
    val busyEscape = dev.yingzhou.app.ui.rememberBusyEscape(busy)
    val error by vm.subscriptionError.collectAsState()
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    LaunchedEffect(config?.id) { vm.subscriptionError.value = "" }
    AlertDialog(onDismissRequest = { if (!busy || busyEscape) onDismiss() }, title = { Text(if (config == null) "新增接口" else "编辑接口") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { if (it.length <= 80) name = it }, label = { Text("接口名称") },
                    placeholder = { Text("例如：我的片库") }, singleLine = true, enabled = !busy)
                OutlinedTextField(url, { url = cleanPastedUrl(url, it) }, label = { Text(if (config?.importedFromFile == true) "文件标识" else "接口地址") }, singleLine = true, enabled = !busy && config?.importedFromFile != true,
                    placeholder = { Text("https://…") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri,
                        imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                        autoCorrectEnabled = false),
                    visualTransformation = if (reveal) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    MediaAction(if (reveal) dev.yingzhou.app.ui.appGlyph("eye-off") else dev.yingzhou.app.ui.appGlyph("eye"),
                        if (reveal) "隐藏地址" else "显示地址") { reveal = !reveal }
                    MediaAction(dev.yingzhou.app.ui.appGlyph("copy"), "复制地址", enabled = url.isNotBlank()) {
                        clipboard.setText(androidx.compose.ui.text.AnnotatedString(url))
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (busyEscape) dev.yingzhou.app.ui.BusyEscapeHint()
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                Text(if (config == null) "粘贴整段文字会自动提取地址。导入后可选择站点。"
                    else "改名无需下载。新地址加载成功后才会替换原接口。",
                    style = MaterialTheme.typography.bodySmall)
            }
        }, confirmButton = {
            TextButton(enabled = !busy && name.isNotBlank() && url.isNotBlank(), onClick = {
                url = SubscriptionUrls.cleanInput(url)
                if (config == null) {
                    vm.subscriptionName.value = name; vm.subscriptionUrl.value = url; vm.importSubscription(onDismiss)
                } else vm.editSubscription(config.id, name, url, onDismiss)
            }) { Text(if (busy) "处理中…" else if (config == null) "导入" else "保存") }
        }, dismissButton = { TextButton(onClick = onDismiss, enabled = !busy || busyEscape) { Text("取消") } })
}

@Composable
internal fun InterfaceSiteDialog(groupId: String, vm: SettingsViewModel, onDismiss: () -> Unit) {
    val state by vm.subscriptionState.collectAsState()
    val config = state.configs.firstOrNull { it.id == groupId }
    var query by remember(groupId) { mutableStateOf("") }
    var onlyUsable by remember(groupId) { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(config?.label ?: "选择站点") }, text = {
        Column {
            config?.let { Text(it.importSummary, style = MaterialTheme.typography.bodySmall) }
            MediaQuery(query, { query = it }, "搜索站点")
            val allSites = config?.sites.orEmpty()
            val usableCount = allSites.count { it.runtimeSupported }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                dev.yingzhou.app.ui.YzChip("全部 ${allSites.size}", selected = !onlyUsable,
                    onClick = { onlyUsable = false })
                dev.yingzhou.app.ui.YzChip("可使用 $usableCount", selected = onlyUsable,
                    enabled = usableCount > 0, onClick = { onlyUsable = true })
            }
            val sites = allSites.filter {
                (!onlyUsable || it.runtimeSupported) &&
                    (it.name.contains(query, true) || it.key.contains(query, true))
            }
            if (query.isNotBlank() || onlyUsable) Text("显示 ${sites.size}/${allSites.size} 个站点",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn(Modifier.heightIn(max = 400.dp)) {
                if (sites.isEmpty()) item {
                    InlineEmptyState(
                        if (query.isEmpty()) "暂无站点" else "没有匹配的站点",
                        if (query.isEmpty() && !onlyUsable) "该接口还没有返回站点，稍后重新导入看看。"
                        else "换个关键词，或查看全部站点。",
                        icon = dev.yingzhou.app.ui.appGlyph("globe"),
                        actionLabel = if (query.isEmpty() && !onlyUsable) "" else "查看全部",
                        onAction = if (query.isEmpty() && !onlyUsable) null
                            else ({ query = ""; onlyUsable = false }),
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
                items(sites, key = { it.id }) { site ->
                    Row(Modifier.fillMaxWidth().clickable(enabled = site.runtimeSupported) { vm.selectSubscriptionSite(site.id); onDismiss() }
                        .heightIn(min = 48.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(site.name, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                            if (site.usabilityNote.isNotBlank()) Text(site.usabilityNote, style = MaterialTheme.typography.bodySmall)
                            else if (!site.runtimeSupported && site.unsupportedReason.isNotBlank()) Text(site.unsupportedReason,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (site.id == state.selectedSiteId) Icon(dev.yingzhou.app.ui.appGlyph("check"), "当前站点", Modifier.size(22.dp),
                            tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
}

/** File import remains a separate user action; it never disguises a network failure. */
@Composable
private fun FileConfigurationEditor(config: SubscriptionConfig?, vm: SettingsViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var name by androidx.compose.runtime.saveable.rememberSaveable(config?.id) { mutableStateOf(config?.label.orEmpty()) }
    var base by androidx.compose.runtime.saveable.rememberSaveable(config?.id) {
        mutableStateOf(config?.baseUrl?.takeIf { it.startsWith("http://") || it.startsWith("https://") }.orEmpty())
    }
    var selected by remember { mutableStateOf<android.net.Uri?>(null) }
    var revealBase by remember(config?.id) { mutableStateOf(true) }
    val busy by vm.busy.collectAsState()
    val busyEscape = dev.yingzhou.app.ui.rememberBusyEscape(busy)
    val error by vm.subscriptionError.collectAsState()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { selected = it }
    LaunchedEffect(config?.id) { vm.subscriptionError.value = "" }
    AlertDialog(onDismissRequest = { if (!busy || busyEscape) onDismiss() }, title = { Text(if (config == null) "导入配置文件" else "更新文件配置") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("选择 TVBox 配置、站点数组或直播 M3U/TXT 文件（最大 8 MiB）。多线路将先显示选择页。部分站点仍需联网。", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(name, { if (it.length <= 80) name = it }, label = { Text("接口名称") }, enabled = !busy, singleLine = true)
            OutlinedTextField(base, { base = cleanPastedUrl(base, it) }, label = { Text("原配置地址（可选）") }, enabled = !busy, singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri,
                    imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                    autoCorrectEnabled = false),
                visualTransformation = if (revealBase) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                supportingText = { Text("仅在文件含相对路径时填写，不会访问此地址。") })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                MediaAction(if (revealBase) dev.yingzhou.app.ui.appGlyph("eye-off") else dev.yingzhou.app.ui.appGlyph("eye"),
                    if (revealBase) "隐藏地址" else "显示地址") { revealBase = !revealBase }
            }
            TextButton(onClick = { picker.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }, enabled = !busy) {
                Text(if (selected == null) "选择配置文件" else "已选择文件，点此重选")
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (busyEscape) dev.yingzhou.app.ui.BusyEscapeHint()
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        } },
        confirmButton = { TextButton(enabled = !busy && selected != null && name.isNotBlank(), onClick = {
            selected?.let { vm.importSubscriptionFile(context, it, name, config?.id.orEmpty(), base, onDismiss) }
        }) { Text(if (busy) "导入中…" else "导入") } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy || busyEscape) { Text("取消") } })
}
