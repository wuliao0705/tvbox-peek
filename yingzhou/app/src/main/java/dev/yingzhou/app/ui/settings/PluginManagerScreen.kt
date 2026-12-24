package dev.yingzhou.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import dev.yingzhou.app.plugin.PluginSlots
import dev.yingzhou.app.plugin.PluginExamples
import dev.yingzhou.app.plugin.PluginSignature
import dev.yingzhou.app.plugin.PluginImportRules
import dev.yingzhou.app.plugin.YzPluginManifestRules
import dev.yingzhou.app.plugin.ZoneModuleKind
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
// 优化38 插件中心特色区块：插件模式单独成区块（映舟特色），自有页头 +
// 自有底栏页签（已装/导入/区块/更新 + 返回主页，优化36 同规格 dock），
// 接线施工（2026-12-24 路A）：四来源与更新统一走 InstallCoordinator
// （转换器+状态机+确认页模型），签名无效拒装不进确认页，歧义弹选格式，
// 落盘后 CompatPayloadSync 同步接口/书源/主题。
// 入口在首页船舱菜单首位 + 设置目录保留。功能全保留路5/路9：文件/粘贴/
// 链接/示例导入带来源+权限+信任档确认、启停/卸载/更新/回退、区块开关、
// 权限展示；插件只描述数据与页面，宿主原生渲染，脚本在沙箱运行。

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
    // 优化38 中心底栏页签：已装/导入/区块/更新，末位返回主页退出区块。
    var centerTab by remember { mutableStateOf(PluginCenterTab.INSTALLED) }
    var query by remember { mutableStateOf("") }
    var statusFilter by remember { mutableIntStateOf(0) } // 0 全部 1 已启用 2 已禁用
    val enabledCount = plugins.count { it.enabled }
    val visible = plugins.filter { plugin ->
        (statusFilter == 0 || (statusFilter == 1) == plugin.enabled) &&
            (query.isBlank() || listOf(plugin.manifest.name, plugin.manifest.author,
                plugin.manifest.id).any { it.contains(query.trim(), ignoreCase = true) })
    }

    // 优化37 功能区块注册表：内置区块停用集=hiddenNav（与外观页底栏
    // 区块同一开关、双写旧存储），插件区块停用=PluginStore.enabled。
    val appearanceStore = remember { dev.yingzhou.app.ui.appearance.AppearanceStore.get(context) }
    val appearance by appearanceStore.state.collectAsState()
    val zoneStore = remember { dev.yingzhou.app.convenience.ZoneVisibilityStore(context) }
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
    fun setBuiltinEnabled(zoneId: String, enabled: Boolean) {
        appearanceStore.update {
            it.copy(hiddenNav = if (enabled) it.hiddenNav - zoneId else it.hiddenNav + zoneId)
        }
        zoneStore.setVisible(zoneId, enabled)
    }
    val summary = PluginCenterRules.summarize(plugins)
    Scaffold(containerColor = Color.Transparent, topBar = {
        // 优化38 自有页头：特色区块身份 + 已装/启用真值，不再挂「设置」眉题。
        SettingsSubPageHeader(
            title = PluginCenterRules.TITLE,
            subtitle = "已装 ${summary.total} · 已启用 ${summary.enabled} · 区块插件 ${summary.zonePlugins} · 接口包 ${summary.interfacePlugins}",
            onBack = onBack, eyebrow = PluginCenterRules.EYEBROW)
    }, bottomBar = {
        // 优化36/38 自有底栏：与阅读/直播/音乐同一 GlassBottomBar dock
        // 同规格，4 页签 + 宿主统一「返回主页」末位共 5 键。
        dev.yingzhou.app.ui.GlassBottomBar(
            selectedIndex = centerTab.ordinal,
            onSelect = { index ->
                if (PluginCenterRules.isExitIndex(index)) onExitHome()
                else PluginCenterRules.tabForIndex(index)?.let { centerTab = it }
            },
            modifier = Modifier.navigationBarsPadding(),
            style = dev.yingzhou.app.ui.LocalThemeNavigation.current,
            zoneTabs = PluginCenterRules.bottomTabs)
    }) { padding ->
        SettingsInnerPageFrame(Modifier.padding(padding)) {
        LazyColumn(Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = dev.yingzhou.app.ui.YzSpace.page, end = dev.yingzhou.app.ui.YzSpace.page, top = 14.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (message.isNotBlank()) item(key = "center-message") {
                // 路F：结果消息与快捷导入同一行式，不再一行 primary 小字混在正文里。
                SettingsMessageRow(message) { message = "" }
            }
            if (centerTab == PluginCenterTab.INSTALLED) {
            item {
                // 优化25 总览舱（11/18 同语言）：规模与插槽一眼看清。
                val slotMap = PluginSlots.resolve(plugins)
                SettingsSection("插件总览",
                    description = "共 ${plugins.size} 个 · 已启用 $enabledCount · 已禁用 ${plugins.size - enabledCount} · 已注册插槽 ${PluginSlots.totalCount(plugins)} 个",
                    trailing = "${plugins.size}") {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (slotMap.isEmpty()) Text("暂无插槽入口：启用声明了插槽的插件后，入口会出现在这里与对应位置。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        slotMap.entries.sortedBy { it.key }.forEach { (slot, entries) ->
                            Text("${YzPluginManifestRules.slotLabel(slot)}：" +
                                entries.joinToString("、") { "${it.title}（${it.pluginName}）" },
                                style = MaterialTheme.typography.bodySmall)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            dev.yingzhou.app.ui.YzTonalButton("导入插件", onClick = {
                                centerTab = PluginCenterTab.IMPORT
                            }, modifier = Modifier.weight(1f))
                            dev.yingzhou.app.ui.YzTonalButton("功能区块", onClick = {
                                centerTab = PluginCenterTab.ZONES
                            }, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
            }
            if (centerTab == PluginCenterTab.ZONES) {
            item {
                // 优化37：全部区块插件模式——内置与外来插件区块同一注册表、
                // 同一启停：停用摘入口、数据保留、再启用装回（如实标注形态）。
                val modules = ZoneModules.registry(
                    BuildConfig.VERSION_NAME, appearance.hiddenNav, plugins)
                SettingsSection("功能区块（插件模式）",
                    description = "阅读/直播/音乐/导入源与插件区块同表管理；停用只摘入口、数据保留",
                    trailing = "${modules.count { it.enabled }}/${modules.size}") {
                    Column(Modifier.padding(vertical = 4.dp)) {
                        modules.forEach { state ->
                            val decl = state.decl
                            val subtitle = ZoneModules.kindLabel(decl.kind) +
                                " · v${decl.version} · 权限 " +
                                decl.permissions.joinToString("、") {
                                    YzPluginManifestRules.permissionLabel(it) } +
                                "\n" + ZoneModules.disableNote(decl)
                            if (decl.canDisable) {
                                SettingsSwitchRow(decl.title, subtitle, state.enabled,
                                    onCheckedChange = { enabled ->
                                        if (decl.kind == ZoneModuleKind.PLUGIN) {
                                            store.setEnabled(decl.ownerId, enabled); refresh(); syncPayloads(if (enabled) setOf(decl.ownerId) else emptySet())
                                        } else setBuiltinEnabled(decl.zoneId, enabled)
                                        message = if (enabled) "已启用「${decl.title}」区块，入口已装回底栏"
                                            else "已停用「${decl.title}」区块，入口消失、数据保留"
                                    }, icon = decl.icon)
                            } else {
                                SettingsNavigationRow(decl.title, subtitle,
                                    onClick = {}, icon = decl.icon)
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
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("统一注册表 · " + UnifiedRegistry.summaryLine(registry),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    UnifiedRegistry.grouped(registry)
                        .filterKeys { it != RegistryCategory.ZONE }
                        .forEach { (category, entries) ->
                            SettingsSection(category.label,
                                description = when (category) {
                                    RegistryCategory.KERNEL ->
                                        "内核插件启停与首选：停用后不被选择/自动回退选中，.so 仍随包"
                                    RegistryCategory.THEME ->
                                        "主题包点按切换为当前主题，旧主题保留可切回"
                                    RegistryCategory.IMPORT_SOURCE ->
                                        "导入源登记：增删切换在各自管理页，接口包在本中心装卸"
                                    else -> "启停作用于归属插件，停用即从对应位置消失"
                                },
                                trailing = "${entries.count { it.enabled }}/${entries.size}") {
                                Column(Modifier.padding(vertical = 4.dp)) {
                                    if (entries.isEmpty()) Text("暂无登记项",
                                        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    entries.forEach { entry ->
                                        val subtitle = entry.form.label +
                                            (if (entry.version.isBlank()) ""
                                            else " · v${entry.version}") +
                                            "\n" + entry.detail
                                        when {
                                            category == RegistryCategory.KERNEL &&
                                                entry.canToggle ->
                                                SettingsSwitchRow(entry.title, subtitle,
                                                    entry.enabled,
                                                    onCheckedChange = { enabled ->
                                                        kernelDisabled = kernelStore
                                                            .setKernelEnabled(
                                                                entry.ownerId, enabled)
                                                        kernelPreferred =
                                                            kernelStore.read().preferredKernel
                                                        message = if (enabled)
                                                            "已启用「${entry.title}」内核插件"
                                                        else "已停用「${entry.title}」内核插件，选择与回退不再选中它"
                                                    }, icon = "play")
                                            category == RegistryCategory.KERNEL ->
                                                SettingsChoiceRow(entry.title, subtitle,
                                                    selected = entry.selected,
                                                    onClick = {
                                                        val error = KernelPlugins
                                                            .selectionError(entry.ownerId,
                                                                kernelDisabled,
                                                                kernelCaps.filter {
                                                                    it.available }
                                                                    .map { it.id }.toSet())
                                                        if (error != null) message = error
                                                        else {
                                                            kernelStore.write(kernelStore
                                                                .read().copy(
                                                                    preferredKernel =
                                                                        entry.ownerId))
                                                            kernelPreferred = entry.ownerId
                                                            message = "首选内核已设为「${entry.title}」，对下一次播放生效"
                                                        }
                                                    })
                                            category == RegistryCategory.THEME ->
                                                SettingsChoiceRow(entry.title, subtitle,
                                                    selected = entry.selected,
                                                    onClick = {
                                                        if (!entry.selected) scope.launch {
                                                            runCatching {
                                                                themeLibrary.apply(entry.ownerId)
                                                            }.onSuccess {
                                                                message = "已切换主题「${entry.title}」"
                                                            }.onFailure {
                                                                message = dev.yingzhou.app
                                                                    .diagnostics.HumanError
                                                                    .sanitize(it.message,
                                                                        "主题切换失败")
                                                            }
                                                        }
                                                    })
                                            entry.canToggle ->
                                                SettingsSwitchRow(entry.title, subtitle,
                                                    entry.enabled,
                                                    onCheckedChange = { enabled ->
                                                        store.setEnabled(
                                                            entry.ownerId, enabled)
                                                        refresh(); syncPayloads(if (enabled) setOf(entry.ownerId) else emptySet())
                                                        message = if (enabled)
                                                            "已启用「${entry.title}」"
                                                        else "已停用「${entry.title}」，对应入口消失、数据保留"
                                                    }, icon = "plug")
                                            else ->
                                                SettingsNavigationRow(entry.title,
                                                    subtitle, onClick = {},
                                                    icon = "source")
                                        }
                                        // 内核行附首选选择：可停用内核启用时可设首选。
                                        if (category == RegistryCategory.KERNEL &&
                                            entry.canToggle && entry.enabled &&
                                            !entry.selected) {
                                            TextButton(onClick = {
                                                val error = KernelPlugins.selectionError(
                                                    entry.ownerId, kernelDisabled,
                                                    kernelCaps.filter { it.available }
                                                        .map { it.id }.toSet())
                                                if (error != null) message = error
                                                else {
                                                    kernelStore.write(kernelStore.read()
                                                        .copy(preferredKernel =
                                                            entry.ownerId))
                                                    kernelPreferred = entry.ownerId
                                                    message = "首选内核已设为「${entry.title}」，对下一次播放生效"
                                                }
                                            }, Modifier.padding(start = 16.dp)) {
                                                Text("设为首选内核")
                                            }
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
                SettingsSection("导入插件", description = "文件、粘贴或 https 链接导入（.yzp/JSON，链接可带 #sha256=校验值；也认 py 源/书源/海阔规则/主题/TVBox 接口，转换差异确认页明示）。签名无效拒装。功能插件可带来新区块，接口/书源/主题启用后同步到对应位置，脚本在沙箱运行。") {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            dev.yingzhou.app.ui.YzTonalButton("从文件导入插件", onClick = {
                                filePicker.launch(arrayOf("*/*"))
                            }, modifier = Modifier.weight(1f))
                            dev.yingzhou.app.ui.YzTonalButton("安装示例阅读插件", onClick = {
                                stageInstall(
                                    PluginExamples.readingDemoJson().toByteArray(Charsets.UTF_8),
                                    InstallSource.EXAMPLE,
                                    PluginImportRules.SOURCE_EXAMPLE)
                            }, modifier = Modifier.weight(1f))
                        }
                        // 玩功能扩展示例：单插槽、最小权限，走同一确认安装链路。
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            dev.yingzhou.app.ui.YzTonalButton("示例·观影挑战", onClick = {
                                stageInstall(
                                    PluginExamples.watchChallengeDemoJson().toByteArray(Charsets.UTF_8),
                                    InstallSource.EXAMPLE,
                                    PluginImportRules.SOURCE_EXAMPLE)
                            }, modifier = Modifier.weight(1f))
                            dev.yingzhou.app.ui.YzTonalButton("示例·今晚看什么", onClick = {
                                stageInstall(
                                    PluginExamples.randomPickDemoJson().toByteArray(Charsets.UTF_8),
                                    InstallSource.EXAMPLE,
                                    PluginImportRules.SOURCE_EXAMPLE)
                            }, modifier = Modifier.weight(1f))
                        }
                        OutlinedTextField(pasteText, { pasteText = it }, label = { Text("粘贴插件/书源/接口 JSON 或 py 源") },
                            minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth())
                        dev.yingzhou.app.ui.YzPrimaryButton("安装粘贴的插件", onClick = {
                            stageInstall(pasteText.toByteArray(Charsets.UTF_8),
                                InstallSource.PASTE, PluginImportRules.SOURCE_PASTE)
                            pasteText = ""
                        }, enabled = pasteText.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(urlText, { urlText = it }, label = { Text("插件链接（https，可带 #sha256=校验值）") },
                            singleLine = true, modifier = Modifier.fillMaxWidth())
                        dev.yingzhou.app.ui.YzTonalButton(
                            if (busy) "下载中…" else "从 URL 安装", onClick = {
                            busy = true
                            scope.launch {
                                runCatching {
                                    withContext(Dispatchers.IO) {
                                        // 链接先校验（https/域名/校验值格式），下载后
                                        // 交协调器验 #sha256= 并转换确认。
                                        val link = PluginImportRules.parseLink(urlText)
                                        val bytes = PluginRuntime.httpGetBytes(
                                            link.url, maxBytes = PluginPackage.MAX_PACKAGE)
                                        Triple(bytes, link.sourceLabel,
                                            link.expectedSha256)
                                    }
                                }.onSuccess { (bytes, source, sha) ->
                                    stageInstall(bytes, InstallSource.LINK,
                                        source, expectedSha256 = sha)
                                }
                                    .onFailure { message = dev.yingzhou.app.diagnostics.HumanError.sanitize(it.message, "下载失败") }
                                busy = false
                            }
                        }, enabled = urlText.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth())
                        pendingForce?.let { prepared ->
                            dev.yingzhou.app.ui.YzDangerButton(
                                "强制重装 ${prepared.main.manifest.name} ${prepared.main.manifest.version}",
                                onClick = { installPrepared(prepared, force = true); pendingForce = null },
                                modifier = Modifier.fillMaxWidth())
                        }
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            }
            }
            if (centerTab == PluginCenterTab.INSTALLED) {
            item {
                SettingsSection("已安装插件",
                    description = if (plugins.isEmpty()) null
                        else "共 ${plugins.size} 个 · 已启用 $enabledCount · 已禁用 ${plugins.size - enabledCount}",
                    trailing = if (plugins.isEmpty()) "" else "${visible.size}/${plugins.size}") {
                    if (plugins.isEmpty()) {
                        InlineEmptyState(
                            "暂无插件", "到「导入」页签从文件、链接或粘贴 JSON 安装，安装后可启用、更新与试运行。",
                            icon = dev.yingzhou.app.ui.appGlyph("code"),
                            modifier = Modifier.padding(16.dp))
                    } else {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(query, { query = it.take(80) },
                                label = { Text("搜索插件名称、作者或 ID") }, singleLine = true,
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
                    SettingsSection("插件更新",
                        description = "可检查更新 ${candidates.size} 个 · 未声明更新地址 ${plugins.size - candidates.size} 个。" +
                            "只有官方验签且签名者一致才自动更新，其余发现新版先确认再装；覆盖前自动备份上一版，可回退。",
                        trailing = "${candidates.size}") {}
                }
                if (candidates.isEmpty()) item(key = "updates-empty") {
                    InlineEmptyState(
                        "暂无可更新的插件",
                        if (plugins.isEmpty()) "还没有已装插件，先到「导入」页签安装。"
                        else "已装插件都未声明更新地址，无法检查更新；新版可到「导入」页签重新导入覆盖。",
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
    SettingsSection("") {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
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
            // 路F：插件简介上限两行省略，长说明在安装确认里看全，不撑高列表。
            val pluginDesc = SettingsVisualRules.pluginRowDescription(m.description)
            if (pluginDesc.isNotBlank()) Text(pluginDesc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = SettingsVisualRules.PLUGIN_DESCRIPTION_LINES,
                overflow = TextOverflow.Ellipsis)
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
                TextButton(onClick = { confirmingRemove = true }) {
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
    }
    if (confirmingRemove) dev.yingzhou.app.ui.YzConfirmDialog(
        title = "卸载插件？",
        body = "将卸载「${m.name} ${m.version}」${if (plugin.enabled) "，它当前已启用，卸载后相关入口会消失" else ""}。插件的本地数据一并移除，重新安装需再次提供插件包。",
        confirmLabel = "确认卸载", destructive = true,
        onConfirm = {
            confirmingRemove = false; onUninstall(plugin)
        },
        onDismiss = { confirmingRemove = false })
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
