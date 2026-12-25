package dev.yingzhou.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState as rememberDetailScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.BuildConfig
import dev.yingzhou.app.plugin.InstalledPlugin
import dev.yingzhou.app.plugin.PluginPackage
import dev.yingzhou.app.plugin.PluginRuntime
import dev.yingzhou.app.plugin.PluginStore
import dev.yingzhou.app.plugin.PluginExamples
import dev.yingzhou.app.plugin.PluginSignature
import dev.yingzhou.app.plugin.PluginImportRules
import dev.yingzhou.app.plugin.YzPluginManifestRules
import dev.yingzhou.app.plugin.ZoneModules
import dev.yingzhou.app.plugin.PluginCenterRules
import dev.yingzhou.app.plugin.InstallCoordinator
import dev.yingzhou.app.plugin.InstallSource
import dev.yingzhou.app.plugin.CompatPayloadSync
import dev.yingzhou.app.plugin.compat.CompatCandidate
import dev.yingzhou.app.plugin.compat.CompatFormat
import dev.yingzhou.app.plugin.PluginCenterTab
import dev.yingzhou.app.plugin.InterfacePluginRules
import dev.yingzhou.app.plugin.KernelPlugins
import dev.yingzhou.app.plugin.RegistryCategory
import dev.yingzhou.app.plugin.ThemeRegistryInput
import dev.yingzhou.app.plugin.ImportSourceInput
import dev.yingzhou.app.plugin.UnifiedRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.yingzhou.app.ui.InlineEmptyState

// 作者：无聊
// 插件仓库页（重置路A）：设置「插件仓库」功能区落点，自有页头 +
// 自有底栏页签（已安装/可安装/导入/更新 + 返回主页，优化36 同规格
// dock）。底栏只主页+设置，五区块装插件启用才出现；本页是未装时
// 唯一安装入口（插件中心区块装上后底栏键也落本页）。四来源与
// 更新统一走 InstallCoordinator，签名无效拒装不进确认页，歧义
// 弹选格式，落盘后 CompatPayloadSync 同步接口/书源/主题。文件/
// 粘贴/链接/示例导入带来源+权限+信任档确认、启停/卸载/更新/回退、
// 权限展示；插件只描述数据与页面，宿主原生渲染，脚本沙箱运行。

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PluginManagerScreen(onBack: () -> Unit, onExitHome: () -> Unit = onBack) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { PluginStore(context) }
    var plugins by remember { mutableStateOf(store.list()) }
    var pasteText by remember { mutableStateOf("") }
    var urlText by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var pendingForce by remember {
        mutableStateOf<InstallCoordinator.PreparedInstall?>(null) }
    // 安装前确认（来源/权限/信任档/新区块+转换差异），确认后才落盘。
    var pendingInstall by remember {
        mutableStateOf<InstallCoordinator.PreparedInstall?>(null) }
    // 更新确认原因（信任档/签名者变更等），随安装确认一并明示。
    var pendingInstallReason by remember { mutableStateOf("") }
    // 多重格式匹配待用户选格式（选后带 forcedFormat 重跑同一链路）。
    var pendingAmbiguous by remember { mutableStateOf<AmbiguousImport?>(null) }
    fun refresh() { plugins = store.list() }
    // 落盘同步：接口进订阅仓、书源进阅读书源库、主题进主题库；
    // 安装/启停/卸载/回退后全量对账，失败明示不静默。
    fun syncPayloads(forceIds: Set<String> = emptySet()) {
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    CompatPayloadSync.sync(store, context,
                        dev.yingzhou.app.AppGraph.content.subscriptions, forceIds)
                }
            }
            result.onSuccess {
                if (it.summary.isNotBlank()) message =
                    (if (message.isBlank()) "" else message + " · ") + it.summary
            }.onFailure {
                message = dev.yingzhou.app.diagnostics.HumanError.sanitize(
                    it.message, "插件同步失败")
            }
        }
    }
    // 确认后落盘：逐包 store.install（签名无效在 Store 层亦硬拒），
    // 降级/同版覆盖走 pendingForce 强制重装，不静默覆盖。
    fun installPrepared(
        prepared: InstallCoordinator.PreparedInstall,
        force: Boolean = false,
    ): Boolean {
        if (!force && prepared.needsForce) {
            pendingForce = prepared
            message = prepared.persistPlans.first { !it.canProceed }.message +
                "。可点导入页下方按钮强制重装。"
            return false
        }
        var ok = true
        val installedNames = mutableListOf<String>()
        for (pkg in prepared.packages) {
            runCatching { store.install(pkg, force) }
                .onSuccess { installedNames +=
                    "${it.manifest.name} ${it.manifest.version}" }
                .onFailure {
                    ok = false
                    if (!force && it.message?.contains("不是升级") == true) {
                        pendingForce = prepared
                        message = it.message + "。可点导入页下方按钮强制重装。"
                    } else message = dev.yingzhou.app.diagnostics.HumanError
                        .sanitize(it.message, "安装失败")
                }
            if (!ok) break
        }
        if (ok) {
            message = "已安装 " + installedNames.joinToString("、")
            refresh()
            syncPayloads(prepared.packages.map { it.manifest.id }.toSet())
        }
        return ok
    }
    // 统一入口：四来源与更新都先过协调器（哈希→转换→签名→确认页），
    // 拒装直接明示、歧义弹选格式、通过才进确认弹窗。
    fun stageInstall(
        bytes: ByteArray,
        source: InstallSource,
        sourceDetail: String,
        expectedSha256: String? = null,
        forcedFormat: CompatFormat? = null,
        reason: String = "",
    ) {
        when (val outcome = InstallCoordinator.prepare(
            bytes, source, sourceDetail, expectedSha256,
            existing = store.list(), appVersion = BuildConfig.VERSION_NAME,
            forcedFormat = forcedFormat)) {
            is InstallCoordinator.Outcome.Ready -> {
                pendingInstall = outcome.prepared
                pendingInstallReason = reason
            }
            is InstallCoordinator.Outcome.Rejected -> message = outcome.message
            is InstallCoordinator.Outcome.Ambiguous -> pendingAmbiguous =
                AmbiguousImport(bytes, source, sourceDetail, expectedSha256,
                    outcome.candidates, outcome.message)
        }
    }
    val filePicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val block = ByteArray(16384)
                        while (true) {
                            val n = input.read(block); if (n < 0) break
                            require(out.size() + n <= PluginPackage.MAX_PACKAGE) {
                                "插件包超过 4 MiB" }
                            out.write(block, 0, n)
                        }
                        out.toByteArray()
                    } ?: error("读不到所选文件")
                    bytes to (uri.lastPathSegment
                        ?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                        ?: PluginImportRules.SOURCE_FILE)
                }
            }.onSuccess { (bytes, name) ->
                    stageInstall(bytes, InstallSource.FILE, name) }
                .onFailure { message = dev.yingzhou.app.diagnostics.HumanError.sanitize(it.message, "插件解析失败") }
        }
    }
    // 功能设计升级（37H）：搜索 + 启用状态筛选，插件多了不用逐个翻。
    // 仓库页底栏页签：已安装/可安装/导入/更新，末位返回主页。
    var centerTab by remember { mutableStateOf(PluginCenterTab.INSTALLED) }
    var query by remember { mutableStateOf("") }
    var statusFilter by remember { mutableIntStateOf(0) } // 0 全部 1 已启用 2 已禁用
    val enabledCount = plugins.count { it.enabled }
    val visible = plugins.filter { plugin ->
        (statusFilter == 0 || (statusFilter == 1) == plugin.enabled) &&
            (query.isBlank() || listOf(plugin.manifest.name, plugin.manifest.author,
                plugin.manifest.id).any { it.contains(query.trim(), ignoreCase = true) })
    }

    // 统一注册表仍读 hiddenNav 登记迁移期内置区块；根底栏重置后
    // 只认已启用插件区块，内置开关不再决定底栏显隐。
    val appearanceStore = remember { dev.yingzhou.app.ui.appearance.AppearanceStore.get(context) }
    val appearance by appearanceStore.state.collectAsState()
    // 优化40 统一注册表：内核启停/首选、主题、导入源计数同表管理。
    val kernelStore = remember { dev.yingzhou.app.player.kernel.KernelOptionsStore(context) }
    var kernelDisabled by remember { mutableStateOf(kernelStore.disabledKernels()) }
    var kernelPreferred by remember { mutableStateOf(kernelStore.read().preferredKernel) }
    val kernelCaps = remember(context) {
        dev.yingzhou.app.player.kernel.KernelRegistry.capabilities(context) }
    val themeLibrary = remember { dev.yingzhou.app.themes.ThemeLibrary.get(context) }
    val themeState by themeLibrary.state.collectAsState()
    val localSources = remember { dev.yingzhou.app.data.LocalSourceStore.get(context) }
    val localSourceState by localSources.state.collectAsState()
    val summary = PluginCenterRules.summarize(plugins)
    Scaffold(
        // 顶部只垫一次：页头/TopAppBar 自带状态栏安全区，Scaffold 不再叠一层空区（哥哥 2026-12-26）。
        contentWindowInsets = WindowInsets(0, 0, 0, 0) // 底栏自带 navigationBarsPadding，Scaffold 顶/底都不再叠,containerColor = Color.Transparent, topBar = {
        // 仓库页自有页头：插件仓库身份 + 已装/启用真值。
        SettingsSubPageHeader(
            title = dev.yingzhou.app.plugin.PluginRepositoryRules.SECTION_TITLE,
            subtitle = "已装 ${summary.total} · 已启用 ${summary.enabled} · 区块插件 ${summary.zonePlugins} · 接口包 ${summary.interfacePlugins}",
            onBack = onBack, eyebrow = PluginCenterRules.EYEBROW)
    }, bottomBar = {
        // 2026-12-25 收紧：插件仓库自有页签改紧凑小 dock（图标+小字，
        // 高约 54dp），不再用大底栏占屏；末位返回主页仍是退出动作。
        PluginRepoTabBar(centerTab, onTab = { centerTab = it },
            onExitHome = onExitHome)
    }) { padding ->
        SettingsInnerPageFrame(Modifier.padding(padding)) {
        LazyColumn(Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (message.isNotBlank()) item(key = "center-message") {
                // 路F：结果消息与快捷导入同一行式，不再一行 primary 小字混在正文里。
                SettingsMessageRow(message) { message = "" }
            }
            if (centerTab == PluginCenterTab.AVAILABLE) {
            item {
                // 可安装目录（重置路A）：五区块未装不占底栏、入口隐藏；
                // 已装停用可在此启用装回底栏，未装去导入页装文件/链接。
                val statuses = dev.yingzhou.app.plugin.PluginRepositoryRules
                    .statuses(plugins)
                PluginRepoGroup("功能区块",
                    "${statuses.count { it.bottomBarVisible }}/${statuses.size} 已上底栏") {
                    statuses.forEachIndexed { index, status ->
                        if (index > 0) PluginRepoDivider()
                        val zone = status.zone
                        val subtitle = SettingsVisualRules.compactOneLine(
                            zone.description + " · " + status.statusLabel +
                                (status.installedVersion?.let { " · v$it" } ?: ""), 40)
                        val installedId = status.installedPluginId
                        if (installedId != null) {
                            PluginCompactSwitchRow(zone.icon, zone.title, subtitle,
                                status.bottomBarVisible) { enabled ->
                                store.setEnabled(installedId, enabled)
                                refresh()
                                syncPayloads(if (enabled) setOf(installedId) else emptySet())
                                message = if (enabled)
                                    "已启用「${zone.title}」，底栏已出现"
                                else "已停用「${zone.title}」，入口消失、数据保留"
                            }
                        } else {
                            PluginCompactRow(zone.icon, zone.title, subtitle,
                                trailing = "去导入") {
                                centerTab = PluginCenterTab.IMPORT
                                message = "从文件或链接安装「${zone.title}」插件，签名无效会被拒绝"
                            }
                        }
                    }
                }
            }
            item {
                // 优化40 全 App 插件化统一注册表：内核/接口站点/导入源/
                // 搜索源/主题/玩功能与区块同表。启停作用于归属对象本身
                // （内核停用集、插件 enabled、主题切换），不造假开关。
                val registry = UnifiedRegistry.build(
                    zones = ZoneModules.registry(
                        BuildConfig.VERSION_NAME, appearance.hiddenNav, plugins),
                    kernelDisabled = kernelDisabled,
                    kernelAvailable = kernelCaps.filter { it.available }
                        .map { it.id }.toSet(),
                    kernelPreferred = kernelPreferred,
                    plugins = plugins,
                    themes = themeState.themes.map { theme ->
                        ThemeRegistryInput(
                            key = theme.key, name = theme.manifest.name,
                            version = theme.manifest.version,
                            active = themeState.active == theme.key,
                            builtin = theme.manifest.id.startsWith("yingzhou."))
                    },
                    importSources = ImportSourceInput(
                        customCount = localSourceState.entries.size,
                        customSelectedName = localSourceState.entries
                            .firstOrNull { it.id == localSourceState.selectedId }
                            ?.name.orEmpty(),
                        interfacePluginCount = summary.interfacePlugins,
                        interfaceEnabledCount = plugins.count {
                            it.enabled &&
                                InterfacePluginRules.isInterfacePlugin(it.manifest) }),
                )
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    UnifiedRegistry.grouped(registry)
                        .filterKeys { it != RegistryCategory.ZONE }
                        .forEach { (category, entries) ->
                            if (entries.isEmpty()) {
                                PluginRepoGroup(category.label, "暂无") {
                                    PluginCompactRow("plug", "暂无登记项",
                                        "装对应插件后会出现在这里", trailing = "")
                                }
                            } else PluginRepoGroup(category.label,
                                "${entries.count { it.enabled }}/${entries.size}") {
                                entries.forEachIndexed { index, entry ->
                                    if (index > 0) PluginRepoDivider()
                                    val subtitle = SettingsVisualRules
                                        .registryCompactSubtitle(
                                            entry.form.label, entry.version, entry.detail)
                                    val icon = when (category) {
                                        RegistryCategory.KERNEL -> "play"
                                        RegistryCategory.THEME -> "palette"
                                        RegistryCategory.IMPORT_SOURCE -> "source"
                                        RegistryCategory.SEARCH_SOURCE -> "search"
                                        else -> "plug"
                                    }
                                    when {
                                        category == RegistryCategory.KERNEL &&
                                            entry.canToggle ->
                                            PluginCompactSwitchRow(icon, entry.title,
                                                subtitle + if (entry.selected) " · 首选" else "",
                                                entry.enabled,
                                                trailingAction = if (entry.enabled &&
                                                    !entry.selected) "设首选" else null,
                                                onTrailingAction = {
                                                    val error = KernelPlugins.selectionError(
                                                        entry.ownerId, kernelDisabled,
                                                        kernelCaps.filter { it.available }
                                                            .map { it.id }.toSet())
                                                    if (error != null) message = error
                                                    else {
                                                        kernelStore.write(kernelStore.read()
                                                            .copy(preferredKernel = entry.ownerId))
                                                        kernelPreferred = entry.ownerId
                                                        message = "首选内核已设为「${entry.title}」"
                                                    }
                                                }) { enabled ->
                                                kernelDisabled = kernelStore
                                                    .setKernelEnabled(entry.ownerId, enabled)
                                                kernelPreferred =
                                                    kernelStore.read().preferredKernel
                                                message = if (enabled)
                                                    "已启用「${entry.title}」内核"
                                                else "已停用「${entry.title}」内核，不再被选中"
                                            }
                                        category == RegistryCategory.KERNEL ->
                                            PluginCompactRow(icon, entry.title,
                                                subtitle + if (entry.selected) " · 首选" else "",
                                                trailing = if (entry.selected) "使用中" else "设首选") {
                                                val error = KernelPlugins.selectionError(
                                                    entry.ownerId, kernelDisabled,
                                                    kernelCaps.filter { it.available }
                                                        .map { it.id }.toSet())
                                                if (error != null) message = error
                                                else {
                                                    kernelStore.write(kernelStore.read()
                                                        .copy(preferredKernel = entry.ownerId))
                                                    kernelPreferred = entry.ownerId
                                                    message = "首选内核已设为「${entry.title}」"
                                                }
                                            }
                                        category == RegistryCategory.THEME ->
                                            PluginCompactRow(icon, entry.title, subtitle,
                                                trailing = if (entry.selected) "使用中" else "切换") {
                                                if (!entry.selected) scope.launch {
                                                    runCatching { themeLibrary.apply(entry.ownerId) }
                                                        .onSuccess { message = "已切换主题「${entry.title}」" }
                                                        .onFailure {
                                                            message = dev.yingzhou.app.diagnostics
                                                                .HumanError.sanitize(it.message, "主题切换失败")
                                                        }
                                                }
                                            }
                                        entry.canToggle ->
                                            PluginCompactSwitchRow(icon, entry.title, subtitle,
                                                entry.enabled) { enabled ->
                                                store.setEnabled(entry.ownerId, enabled)
                                                refresh()
                                                syncPayloads(if (enabled) setOf(entry.ownerId) else emptySet())
                                                message = if (enabled) "已启用「${entry.title}」"
                                                    else "已停用「${entry.title}」，入口消失、数据保留"
                                            }
                                        else ->
                                            PluginCompactRow(icon, entry.title, subtitle,
                                                trailing = "去导入") {
                                                centerTab = PluginCenterTab.IMPORT
                                            }
                                    }
                                }
                            }
                        }
                }
            }
            }
            if (centerTab == PluginCenterTab.IMPORT) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PluginRepoGroup("导入插件", "签名无效拒装") {
                        PluginCompactRow("download", "从文件导入",
                            ".yzp / JSON / py 源，选文件后确认安装", trailing = "选择") {
                            filePicker.launch(arrayOf("*/*"))
                        }
                    }
                    PluginRepoGroup("链接导入", "") {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(urlText, { urlText = it },
                                label = { Text("https 插件链接") },
                                placeholder = { Text("可带 #sha256=校验值") },
                                singleLine = true, modifier = Modifier.fillMaxWidth())
                            dev.yingzhou.app.ui.YzTonalButton(
                                if (busy) "下载中…" else "从链接安装", onClick = {
                                busy = true
                                scope.launch {
                                    runCatching {
                                        withContext(Dispatchers.IO) {
                                            val link = PluginImportRules.parseLink(urlText)
                                            val bytes = PluginRuntime.httpGetBytes(
                                                link.url, maxBytes = PluginPackage.MAX_PACKAGE)
                                            Triple(bytes, link.sourceLabel, link.expectedSha256)
                                        }
                                    }.onSuccess { (bytes, source, sha) ->
                                        stageInstall(bytes, InstallSource.LINK, source,
                                            expectedSha256 = sha)
                                    }.onFailure {
                                        message = dev.yingzhou.app.diagnostics.HumanError
                                            .sanitize(it.message, "下载失败")
                                    }
                                    busy = false
                                }
                            }, enabled = urlText.isNotBlank() && !busy,
                                modifier = Modifier.fillMaxWidth())
                        }
                    }
                    PluginRepoGroup("粘贴导入", "") {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(pasteText, { pasteText = it },
                                label = { Text("粘贴 JSON 或 py 源") },
                                minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth())
                            dev.yingzhou.app.ui.YzPrimaryButton("安装粘贴内容", onClick = {
                                stageInstall(pasteText.toByteArray(Charsets.UTF_8),
                                    InstallSource.PASTE, PluginImportRules.SOURCE_PASTE)
                                pasteText = ""
                            }, enabled = pasteText.isNotBlank() && !busy,
                                modifier = Modifier.fillMaxWidth())
                        }
                    }
                    pendingForce?.let { prepared ->
                        dev.yingzhou.app.ui.YzDangerButton(
                            "强制重装 ${prepared.main.manifest.name} ${prepared.main.manifest.version}",
                            onClick = { installPrepared(prepared, force = true); pendingForce = null },
                            modifier = Modifier.fillMaxWidth())
                    }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    // 示例插件收次要位置：小文字键一行，不与三入口同级。
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("示例：", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = {
                            stageInstall(PluginExamples.readingDemoJson()
                                .toByteArray(Charsets.UTF_8),
                                InstallSource.EXAMPLE, PluginImportRules.SOURCE_EXAMPLE)
                        }) { Text("阅读示例") }
                        TextButton(onClick = {
                            stageInstall(PluginExamples.watchChallengeDemoJson()
                                .toByteArray(Charsets.UTF_8),
                                InstallSource.EXAMPLE, PluginImportRules.SOURCE_EXAMPLE)
                        }) { Text("观影挑战") }
                        TextButton(onClick = {
                            stageInstall(PluginExamples.randomPickDemoJson()
                                .toByteArray(Charsets.UTF_8),
                                InstallSource.EXAMPLE, PluginImportRules.SOURCE_EXAMPLE)
                        }) { Text("今晚看什么") }
                    }
                }
            }
            }
            if (centerTab == PluginCenterTab.INSTALLED) {
            item {
                PluginRepoGroup("已安装",
                    if (plugins.isEmpty()) "暂无" else "已启用 $enabledCount/${plugins.size}") {
                    if (plugins.isEmpty()) {
                        PluginCompactRow("plug", "暂无插件",
                            "到「导入」从文件、链接或粘贴安装", trailing = "去导入") {
                            centerTab = PluginCenterTab.IMPORT
                        }
                    } else {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(query, { query = it.take(80) },
                                label = { Text("搜索插件") }, singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                trailingIcon = {
                                    if (query.isNotEmpty()) TextButton(onClick = { query = "" }) { Text("清空") }
                                })
                            Row(Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                listOf("全部 ${plugins.size}", "已启用 $enabledCount",
                                    "已禁用 ${plugins.size - enabledCount}").forEachIndexed { index, label ->
                                    dev.yingzhou.app.ui.YzChip(label, selected = statusFilter == index,
                                        onClick = { statusFilter = index })
                                }
                            }
                            // 批量操作走三级（文字键），与单插件的启用芯片区分层级；
                            // 只在确有可批量对象时出现，不摆无效按键。
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (enabledCount < plugins.size) TextButton(onClick = {
                                    plugins.filterNot { it.enabled }.forEach { store.setEnabled(it.manifest.id, true) }
                                    refresh(); message = "已全部启用（${plugins.size} 个）"; syncPayloads(plugins.map { it.manifest.id }.toSet())
                                }) { Text("全部启用") }
                                if (enabledCount > 0) TextButton(onClick = {
                                    plugins.filter { it.enabled }.forEach { store.setEnabled(it.manifest.id, false) }
                                    refresh(); message = "已全部禁用，插件文件保留"; syncPayloads()
                                }) { Text("全部禁用") }
                            }
                        }
                    }
                }
            }
            if (plugins.isNotEmpty() && visible.isEmpty()) {
                item {
                    InlineEmptyState("没有匹配的插件", "换个关键词，或清空搜索与状态筛选看全部。",
                        icon = dev.yingzhou.app.ui.appGlyph("search"),
                        actionLabel = "查看全部",
                        onAction = { query = ""; statusFilter = 0 })
                }
            }
            items(visible, key = { it.manifest.id }) { plugin ->
                PluginRow(plugin, store, onChanged = { refresh() },
                    onSyncPayloads = { forceIds -> syncPayloads(forceIds) },
                    onMessage = { message = it }, scope = scope,
                    onPreparedInstall = { prepared, reason, auto ->
                        if (auto) installPrepared(prepared)
                        else {
                            pendingInstall = prepared
                            pendingInstallReason = reason
                        }
                    },
                    onUninstall = { target ->
                        scope.launch {
                            val note = withContext(Dispatchers.IO) {
                                CompatPayloadSync.beforeRemove(store, context, target)
                            }
                            store.remove(target.manifest.id); refresh()
                            message = "已卸载 ${target.manifest.name}" +
                                if (note.isNotBlank()) " · $note" else ""
                            syncPayloads()
                        }
                    })
            }
            }
            if (centerTab == PluginCenterTab.UPDATES) {
                // 优化38 更新页签：只列声明了更新地址的插件，检查/回退
                // 与已装页同一 PluginRow 同一链路（路5 验签：只有官方
                // 验签+同签名者自动装，其余走确认），不另造一套更新逻辑。
                val candidates = PluginCenterRules.updateCandidates(plugins)
                item(key = "updates-head") {
                    PluginRepoGroup("插件更新",
                        "可检查 ${candidates.size} 个") {}
                }
                if (candidates.isEmpty()) item(key = "updates-empty") {
                    InlineEmptyState(
                        "暂无可更新的插件",
                        if (plugins.isEmpty()) "还没有已装插件，先到「导入」安装。"
                        else "已装插件未声明更新地址，新版可重新导入覆盖。",
                        icon = dev.yingzhou.app.ui.appGlyph("refresh"),
                        modifier = Modifier.padding(16.dp))
                }
                items(candidates, key = { "update:" + it.manifest.id }) { plugin ->
                    PluginRow(plugin, store, onChanged = { refresh() },
                        onSyncPayloads = { forceIds -> syncPayloads(forceIds) },
                        onMessage = { message = it }, scope = scope,
                        onPreparedInstall = { prepared, reason, auto ->
                            if (auto) installPrepared(prepared)
                            else {
                                pendingInstall = prepared
                                pendingInstallReason = reason
                            }
                        },
                        onUninstall = { target ->
                            scope.launch {
                                val note = withContext(Dispatchers.IO) {
                                    CompatPayloadSync.beforeRemove(store, context, target)
                                }
                                store.remove(target.manifest.id); refresh()
                                message = "已卸载 ${target.manifest.name}" +
                                    if (note.isNotBlank()) " · $note" else ""
                                syncPayloads()
                            }
                        })
                }
            }
        }
        }
    }
    pendingInstall?.let { prepared ->
        val sheet = prepared.confirmSheet
        dev.yingzhou.app.ui.YzConfirmDialog(
            title = (if (sheet.isUpdate) "更新" else "安装") +
                "「${sheet.pluginName}」${sheet.version}？",
            body = InstallCoordinator.confirmBody(prepared, pendingInstallReason),
            confirmLabel = if (sheet.isUpdate) "确认更新" else "确认安装",
            onConfirm = { pendingInstall = null; pendingInstallReason = ""
                installPrepared(prepared) },
            onDismiss = { pendingInstall = null; pendingInstallReason = "" })
    }
    // 歧义选格式：候选带置信分与理由，用户选定后重跑同一链路。
    pendingAmbiguous?.let { ambiguous ->
        AlertDialog(
            onDismissRequest = { pendingAmbiguous = null },
            title = { Text("选择导入格式") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(ambiguous.message,
                        style = MaterialTheme.typography.bodySmall)
                    ambiguous.candidates.forEach { candidate ->
                        dev.yingzhou.app.ui.YzTonalButton(
                            "${candidate.format.label}（置信 ${candidate.confidence}）",
                            onClick = {
                                pendingAmbiguous = null
                                stageInstall(ambiguous.bytes, ambiguous.source,
                                    ambiguous.sourceDetail,
                                    ambiguous.expectedSha256,
                                    forcedFormat = candidate.format)
                            }, modifier = Modifier.fillMaxWidth())
                        if (candidate.reasons.isNotEmpty()) Text(
                            candidate.reasons.joinToString("；"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { pendingAmbiguous = null }) {
                    Text("取消导入")
                }
            })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PluginRow(
    plugin: InstalledPlugin, store: PluginStore,
    onChanged: () -> Unit, onMessage: (String) -> Unit,
    scope: kotlinx.coroutines.CoroutineScope,
    onPreparedInstall: (InstallCoordinator.PreparedInstall, String, Boolean) -> Unit =
        { _, _, _ -> },
    onSyncPayloads: (Set<String>) -> Unit = {},
    onUninstall: (InstalledPlugin) -> Unit = {},
) {
    val m = plugin.manifest
    var testing by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var confirmingRemove by remember { mutableStateOf(false) }
    var showDetail by remember { mutableStateOf(false) }
    // 紧凑行：彩色图标+名称+一行副题+开关，点「详情」才看长说明。
    PluginRepoGroup("", "") {
        PluginCompactSwitchRow(
            icon = m.zone?.icon ?: "plug",
            title = m.name,
            subtitle = SettingsVisualRules.pluginCompactSubtitle(
                typeLabel(m.type?.name), m.version, plugin.enabled) +
                if (m.author.isNotBlank()) " · ${m.author}" else "",
            checked = plugin.enabled,
            trailingAction = "详情",
            onTrailingAction = { showDetail = true },
        ) { next ->
            store.setEnabled(m.id, next); onChanged()
            onSyncPayloads(if (next) setOf(m.id) else emptySet())
        }
    }
    if (showDetail) AlertDialog(
        onDismissRequest = { showDetail = false },
        title = { Text("${m.name} ${m.version}",
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) },
        text = {
        Column(Modifier.verticalScroll(rememberDetailScroll()),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${m.name} ${m.version}", Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                // 路F：启停状态徽标与标题同行，扫读先知（此前只靠下方芯片选中色）。
                Box(Modifier.clip(dev.yingzhou.app.ui.YzShape.prowBadge)
                    .background(if (plugin.enabled)
                        MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .55f))
                    .padding(horizontal = 9.dp, vertical = 3.dp)) {
                    Text(SettingsVisualRules.pluginStateLabel(plugin.enabled),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (plugin.enabled) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
            Text("${typeLabel(m.type?.name)} · 作者 ${m.author}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(if (InterfacePluginRules.isInterfacePlugin(m))
                    InterfacePluginRules.contentSummary(m) +
                        if (plugin.enabled) "（已同步）" else "（停用中，站点未挂载）"
                else if (m.dataKind.isNotBlank())
                    "数据型载荷：" + when (m.dataKind) {
                        "book_source" -> "书源（启用同步进阅读书源库）"
                        "theme" -> "主题（启用同步进主题库）"
                        "haikuo_rule" -> "海阔规则（引擎承载，规则原文落盘）"
                        else -> m.dataKind
                    } + if (plugin.enabled) "（已启用）" else "（停用中）"
                else "运行时：${if (m.entry.endsWith(".py")) "Python" else "JavaScript"} · 能力：${m.capabilities.sorted().joinToString("、")}" +
                if (m.homeGroup.isNotBlank()) " · 首页分组 ${m.homeGroup}" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            // 详情里简介看全，列表行只一行副题。
            val pluginDesc = SettingsVisualRules.pluginRowDescription(m.description)
            if (pluginDesc.isNotBlank()) Text(pluginDesc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            // 路5 信任档展示：验签结果与自动更新待遇明示，不冒充官方。
            val trust = remember(m.id, plugin.scriptSha256) {
                PluginSignature.verify(m, plugin.scriptSha256)
            }
            m.zone?.let { zone ->
                Text("功能区块：底栏「${zone.title}」" +
                    if (plugin.enabled) "（已挂载）" else "（停用中，未挂载）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("信任档：${trust.label} · " +
                if (trust.autoUpdateAllowed) "可自动更新" else "禁止自动更新",
                style = MaterialTheme.typography.bodySmall,
                color = if (trust.status == PluginSignature.Status.INVALID)
                    MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(PluginCenterRules.permissionSummary(m) +
                if (m.slots.isNotEmpty()) "\n入口：" + m.slots.joinToString("、") {
                    YzPluginManifestRules.slotLabel(it.slot) + "「" + it.title + "」" } else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                dev.yingzhou.app.ui.YzChip(SettingsVisualRules.pluginStateLabel(plugin.enabled), selected = plugin.enabled, onClick = { val next = !plugin.enabled; store.setEnabled(m.id, next); onChanged(); onSyncPayloads(if (next) setOf(m.id) else emptySet()) })
                dev.yingzhou.app.ui.YzChip(
                    if (checking) "检查中…" else "检查更新", selected = false,
                    enabled = !checking, onClick = {
                    if (m.updateUrl.isBlank()) { onMessage("${m.name} 未声明更新地址"); return@YzChip }
                    checking = true
                    scope.launch {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                val link = PluginImportRules.parseLink(m.updateUrl)
                                val bytes = PluginRuntime.httpGetBytes(
                                    link.url, maxBytes = PluginPackage.MAX_PACKAGE)
                                link to bytes
                            }
                        }.onSuccess { (link, bytes) ->
                            // 更新并入统一链路：协调器验哈希/转换/签名，
                            // 签名无效拒装；官方验签+同签名者才自动装，
                            // 其余走确认页（来源/权限/信任档/差异明示）。
                            when (val outcome = InstallCoordinator.prepare(
                                bytes, InstallSource.UPDATE, link.sourceLabel,
                                expectedSha256 = link.expectedSha256,
                                existing = store.list(),
                                appVersion = BuildConfig.VERSION_NAME)) {
                                is InstallCoordinator.Outcome.Rejected ->
                                    onMessage("更新已拒绝：${outcome.message}")
                                is InstallCoordinator.Outcome.Ambiguous ->
                                    onMessage("更新包格式不明确：" +
                                        outcome.candidates.joinToString("、") {
                                            it.format.label } +
                                        "，请到导入页手动导入选择格式")
                                is InstallCoordinator.Outcome.Ready -> {
                                    val prepared = outcome.prepared
                                    val pkg = prepared.main
                                    if (!YzPluginManifestRules.isUpgrade(
                                            m, pkg.manifest)) {
                                        onMessage("${m.name} 已是最新 ${m.version}")
                                    } else {
                                        val decision = PluginSignature
                                            .updateDecision(plugin, pkg.manifest,
                                                pkg.scriptSha256)
                                        when (decision.mode) {
                                            PluginSignature.UpdateMode.REJECT ->
                                                onMessage(decision.reason)
                                            PluginSignature.UpdateMode.AUTO ->
                                                onPreparedInstall(prepared,
                                                    decision.reason, true)
                                            PluginSignature.UpdateMode.CONFIRM -> {
                                                onMessage("发现新版 " +
                                                    "${pkg.manifest.version}，请确认后更新")
                                                onPreparedInstall(prepared,
                                                    decision.reason, false)
                                            }
                                        }
                                    }
                                }
                            }
                        }.onFailure { onMessage("检查更新失败：${it.message}") }
                        checking = false
                    }
                })
                if (store.hasBackup(m.id)) dev.yingzhou.app.ui.YzChip("回退上一版",
                    selected = false, onClick = {
                        val restored = store.rollback(m.id)
                        if (restored != null) {
                            onMessage("已回退 ${m.name} 到 ${restored.manifest.version}"); onChanged(); onSyncPayloads(setOf(m.id))
                        } else onMessage("没有可回退的备份")
                    })
                // 危险操作降为三级文字键 + 二次确认，不再与检查更新同级误触。
                TextButton(onClick = { showDetail = false; confirmingRemove = true }) {
                    Text("卸载", color = MaterialTheme.colorScheme.error)
                }
            }
            if (!InterfacePluginRules.isInterfacePlugin(m) && m.dataKind.isBlank()) dev.yingzhou.app.ui.YzTonalButton(
                if (testing) "试运行中…" else if (!plugin.enabled) "试运行（需先启用）" else "试运行",
                onClick = {
                testing = true
                scope.launch {
                    runCatching {
                        withContext(Dispatchers.IO) {
                            val capability = m.capabilities.firstOrNull { it in setOf("home", "search", "detail") }
                                ?: m.capabilities.first()
                            val kv = store.kv(m.id)
                            // 插件间通道：试运行同样带共享/事件会话，
                            // 发布事件真投递给订阅者。
                            val bus = dev.yingzhou.app.plugin.PluginBusHost(store)
                            val session = bus.session(plugin)
                            val result = PluginRuntime.callAny(plugin, store.scriptText(m.id), capability,
                                """{"keyword":"测试","page":1}""", kv,
                                onKvChanged = { store.saveKv(m.id, it) },
                                // 优化28：连续失败达上限自动停用并刷新列表，防坏插件反复拖慢。
                                onAutoDisable = { store.setEnabled(it, false) },
                                interop = session)
                            bus.dispatch(session)
                            result
                        }
                    }.onSuccess { onMessage("${m.name} 试运行成功，返回 ${it.length} 字符 JSON") }
                        .onFailure { onMessage("${m.name} 试运行失败：${it.message}") }
                    testing = false
                }
            }, enabled = plugin.enabled && !testing, modifier = Modifier.fillMaxWidth())
            if (checking || testing) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        },
        confirmButton = {
            TextButton(onClick = { showDetail = false }) { Text("关闭") }
        },
        dismissButton = {})
    if (confirmingRemove) dev.yingzhou.app.ui.YzConfirmDialog(
        title = "卸载插件？",
        body = "将卸载「${m.name} ${m.version}」${if (plugin.enabled) "，它当前已启用，卸载后相关入口会消失" else ""}。插件的本地数据一并移除，重新安装需再次提供插件包。",
        confirmLabel = "确认卸载", destructive = true,
        onConfirm = {
            confirmingRemove = false; onUninstall(plugin)
        },
        onDismiss = { confirmingRemove = false })
}

/**
 * 插件仓库紧凑件（2026-12-25 哥哥真机判「插件中心十分难看」重做）：
 * 小节标题一行 + 紧凑列表行（彩色图标块 34dp + 名称 + 一行副题 +
 * 右侧开关/状态/箭头），长说明进详情弹窗，不再大字大卡平铺长文。
 */
@Composable
private fun PluginRepoGroup(
    title: String,
    trailing: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxWidth()
        .clip(dev.yingzhou.app.ui.YzShape.prowControl)
        .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = .55f))
        .padding(vertical = 2.dp)) {
        if (title.isNotBlank()) Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
            if (trailing.isNotBlank()) Text(trailing,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        content()
    }
}

@Composable
private fun PluginRepoDivider() {
    Box(Modifier.padding(start = 58.dp, end = 12.dp).fillMaxWidth().height(1.dp)
        .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = .35f)))
}

@Composable
private fun PluginCompactRow(
    icon: String,
    title: String,
    subtitle: String,
    trailing: String,
    onClick: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick)
        .heightIn(min = 52.dp)
        .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        dev.yingzhou.app.ui.YzGlassIconTile(glyph = icon, seed = title, size = 34.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (trailing.isNotBlank()) Text(trailing,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary, maxLines = 1)
        dev.yingzhou.app.ui.SvgIcon("chevron", null, Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PluginCompactSwitchRow(
    icon: String,
    title: String,
    subtitle: String,
    checked: Boolean,
    trailingAction: String? = null,
    onTrailingAction: (() -> Unit)? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
        .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        dev.yingzhou.app.ui.YzGlassIconTile(glyph = icon, seed = title,
            size = 34.dp, active = checked)
        Column(Modifier.weight(1f)
            .then(if (onTrailingAction != null)
                Modifier.clickable(onClick = onTrailingAction) else Modifier),
            verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (checked) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (trailingAction != null && onTrailingAction != null)
            TextButton(onClick = onTrailingAction,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                Text(trailingAction, style = MaterialTheme.typography.labelMedium)
            }
        dev.yingzhou.app.ui.YzSwitch(checked = checked,
            onCheckedChange = onCheckedChange)
    }
}

/** 仓库页签紧凑 dock：四页签 + 返回主页，图标 18dp + 小字。 */
@Composable
private fun PluginRepoTabBar(
    selected: PluginCenterTab,
    onTab: (PluginCenterTab) -> Unit,
    onExitHome: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().navigationBarsPadding()
        .padding(horizontal = 10.dp, vertical = 6.dp)
        .clip(dev.yingzhou.app.ui.YzShape.prowControl)
        .background(c.surfaceContainerHigh.copy(alpha = .72f))
        .padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        PluginCenterTab.entries.forEach { tab ->
            val active = tab == selected
            Column(Modifier.weight(1f)
                .clip(dev.yingzhou.app.ui.YzShape.prowControl)
                .background(if (active) c.primary.copy(alpha = .14f)
                    else Color.Transparent)
                .clickable { onTab(tab) }
                .padding(vertical = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(1.dp)) {
                dev.yingzhou.app.ui.SvgIcon(tab.icon, tab.title,
                    Modifier.size(18.dp),
                    tint = if (active) c.primary else c.onSurfaceVariant)
                Text(tab.title, style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    color = if (active) c.primary else c.onSurfaceVariant,
                    maxLines = 1)
            }
        }
        Column(Modifier.weight(1f)
            .clip(dev.yingzhou.app.ui.YzShape.prowControl)
            .clickable(onClick = onExitHome)
            .padding(vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(1.dp)) {
            dev.yingzhou.app.ui.SvgIcon("arrow", "返回主页",
                Modifier.size(18.dp), tint = c.onSurfaceVariant)
            Text("返回主页", style = MaterialTheme.typography.labelSmall,
                color = c.onSurfaceVariant, maxLines = 1)
        }
    }
}

private fun typeLabel(type: String?): String = when (type) {
    "VIDEO" -> "影视"; "SHORTDRAMA" -> "短剧"; "COMIC" -> "漫画"; "LIVE" -> "直播"
    "MUSIC" -> "音乐"; "NOVEL" -> "小说"; "AUDIOBOOK" -> "听书"; "SLEEP" -> "音频"
    "TOOL" -> "工具"; "FEATURE" -> "功能"; "INTERFACE" -> "接口包"
    else -> "插件"
}


/** 歧义导入暂存：保留原始字节与来源，用户选格式后重跑协调器。 */
private data class AmbiguousImport(
    val bytes: ByteArray,
    val source: InstallSource,
    val sourceDetail: String,
    val expectedSha256: String?,
    val candidates: List<CompatCandidate>,
    val message: String,
)
