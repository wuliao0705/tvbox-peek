package dev.yingzhou.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.ui.LocalThemeDark
import dev.yingzhou.app.ui.YzAlpha
import dev.yingzhou.app.ui.YzElevation
import dev.yingzhou.app.ui.YzShape
import dev.yingzhou.app.ui.YzSpace
import dev.yingzhou.app.ui.YzWakeMark
import dev.yingzhou.app.ui.medialist.*
import dev.yingzhou.app.ui.yzCardBrush
import dev.yingzhou.app.ui.yzEdgeBrush
import dev.yingzhou.app.ui.yzQuietBrush
import dev.yingzhou.app.ui.yzSelectedEdgeBrush
import dev.yingzhou.app.ui.yzSheenBrush
import dev.yingzhou.app.ui.yzLiquidGlass
import dev.yingzhou.app.ui.yzLiquidGlassPanel
import dev.yingzhou.app.ui.yzLiquidGlassBackdrop
import dev.yingzhou.app.ui.yzLiquidEdgeBrush
import dev.yingzhou.app.ui.yzLiquidGoldBrush
import dev.yingzhou.app.ui.YzGlassIconTile
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.subscription.SubscriptionConfig
import dev.yingzhou.app.subscription.configsByRecentUse
import dev.yingzhou.app.subscription.SubscriptionUrls
import dev.yingzhou.app.ui.InlineEmptyState
import kotlinx.coroutines.launch
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.launch
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.yingzhou.app.data.LocalSourceKind
import dev.yingzhou.app.data.LocalSourceStore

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
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    var customImportKind by remember { mutableStateOf<LocalSourceKind?>(null) }
    val appContext = LocalContext.current.applicationContext
    val customVm: CustomSourcesViewModel = viewModel(key = "interface-custom-import", factory = remember(appContext) {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                CustomSourcesViewModel(LocalSourceStore.get(appContext)) as T
        }
    })
    val customBusy by customVm.busy.collectAsState()
    val customMessage by customVm.message.collectAsState()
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
    // 连通性与回退（预览核对）：测全部报毫秒，当前连不上且回退开时
    // 只切到实测可达的候选，候选也连不上就留在当前接口。
    var addSheet by remember { mutableStateOf(false) }
    var probes by remember { mutableStateOf<Map<String,
        dev.yingzhou.app.subscription.InterfaceHealthRules.Probe>>(emptyMap()) }
    var probing by remember { mutableStateOf(false) }
    val healthPrefs = remember(appContext) {
        appContext.getSharedPreferences("interface-health", android.content.Context.MODE_PRIVATE) }
    var fallbackEnabled by remember { mutableStateOf(
        healthPrefs.getBoolean("fallback", true)) }
    val probeScope = rememberCoroutineScope()
    fun probeAll() {
        if (probing) return
        probing = true
        probeScope.launch {
            val targets = state.configs.filter { !it.importedFromFile }
            val results = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                targets.associate { config ->
                    config.id to probeInterface(config.id, config.url)
                }
            }
            probes = results
            probing = false
            val target = dev.yingzhou.app.subscription.InterfaceHealthRules
                .fallbackTarget(state.selectedConfigId, fallbackEnabled, results,
                    state.configs.map { it.id })
            if (target != null) {
                vm.selectSubscriptionConfig(target)
                val label = state.configs.firstOrNull { it.id == target }?.label ?: target
                snackbar.showSnackbar("当前接口连不上，已回退到「$label」")
            } else if (results[state.selectedConfigId]?.reachable == false) {
                snackbar.showSnackbar(
                    if (fallbackEnabled) "当前接口连不上，其余接口也未测通，留在当前接口"
                    else "当前接口连不上（回退已关闭）")
            }
        }
    }
    LaunchedEffect(Unit) { vm.refreshSources() }
    LaunchedEffect(message) { message?.let { snackbar.showSnackbar(it.text); vm.clearMessage() } }
    LaunchedEffect(customMessage) {
        if (customMessage.isNotBlank()) {
            val landed = customVm.state.value
            snackbar.showSnackbar("已导入到「${landed.groupName.ifBlank { "我的自定义源" }}」· 共 ${landed.entries.size} 个站源，点「管理」可查看与使用")
            customVm.message.value = ""
        }
    }
    val canAdd = state.loaded && !busy && !customBusy
    // 功能设计升级（37H）：状态筛选与搜索叠加，当前/本地/网络/异常一眼分开。
    var statusFilter by remember { mutableIntStateOf(0) }
    // 接口卡详情默认折叠隐藏（哥哥 2026-12-26：页面过大，详情可选择扩展观看/隐藏）：
    // Guard/异常说明等长文不默认撑高卡片，点「详情」展开、点「隐藏」收起。
    var expandedConfigIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val errorCount = state.configs.count { state.errors[it.id] != null }
    // 与切换接口弹层同一口径：最近使用的排最前，搜索/筛选在此序上叠加。
    val filtered = orderInterfaces(state.configsByRecentUse(),
        isError = { state.errors[it.id] != null },
        isCurrent = { it.id == state.selectedConfigId }).filter { config ->
        (config.label.contains(query, true) || interfaceHost(config.url).contains(query, true)) &&
            when (statusFilter) {
                1 -> config.id == state.selectedConfigId
                2 -> config.importedFromFile
                3 -> !config.importedFromFile
                4 -> state.errors[config.id] != null
                else -> true
            }
    }
    // 22轮7：本地自定义卡同样受状态筛选/搜索约束，计数口径含本地
    // （旧版筛选网络接口时本地卡还挂着，计数又不算它，自相矛盾）。
    val showLocal = (when (statusFilter) {
        1 -> state.selectedConfigId == "local"
        2 -> true
        3, 4 -> false
        else -> true
    }) && (query.isBlank() ||
        localState.groupName.contains(query, true) ||
        "本地".contains(query, true) || "自定义".contains(query, true) ||
        "自定义站源".contains(query, true))
    // 整页液态玻璃氛围底：光晕静止、卡片滑过光面（哥哥 2026-12-26）。
    Box(Modifier.fillMaxSize()
        .yzLiquidGlassBackdrop(MaterialTheme.colorScheme)) {
    Scaffold(
        // 顶部只垫一次：页头/TopAppBar 自带状态栏安全区，Scaffold 不再叠一层空区（哥哥 2026-12-26）。
        contentWindowInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom),containerColor = Color.Transparent, topBar = {
        // 右上「+」直达添加（链接/文件两种，纯影视接口）。
        SettingsSubPageHeader("配置管理",
            if (!state.loaded) "正在读取接口…" else
                "${state.configs.size + 1} 个配置 · 当前" +
                (state.configs.firstOrNull { it.id == state.selectedConfigId }?.label
                    ?: if (state.selectedConfigId == "local") "本地自定义" else "未选择"),
            onBack) {
            dev.yingzhou.app.ui.YzIconButton("add", "添加影视接口",
                onClick = { addSheet = true }, enabled = canAdd)
        }
    }, snackbarHost = { dev.yingzhou.app.ui.YzSnackbarHost(snackbar) }) { padding ->
        SettingsInnerPageFrame(Modifier.padding(padding)) {
        LazyColumn(Modifier.fillMaxSize().consumeWindowInsets(padding).imePadding(),
            contentPadding = PaddingValues(top = 2.dp, bottom = 16.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
            verticalArrangement = Arrangement.spacedBy(5.dp)) {
            item {
                MediaQuery(query, { vm.subscriptionQuery.value = it }, "搜索接口名称或域名",
                    Modifier.padding(horizontal = YzSpace.page, vertical = 2.dp))
                if (state.loaded && state.configs.isNotEmpty()) {
                    val currentLabel = state.configs.firstOrNull { it.id == state.selectedConfigId }?.label
                        ?: if (state.selectedConfigId == "local") "本地自定义站源" else "未选择"
                    // B 紧凑列表定稿：当前使用只占一行，不摆大卡。
                    InterfaceGlassCard(selected = true, modifier = Modifier
                        .padding(horizontal = YzSpace.page, vertical = 4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.size(9.dp)
                                .shadow(4.dp, YzShape.prowBadge, clip = false,
                                    ambientColor = MaterialTheme.colorScheme.primary
                                        .copy(alpha = .55f),
                                    spotColor = MaterialTheme.colorScheme.primary
                                        .copy(alpha = .45f))
                                .clip(YzShape.prowBadge)
                                .background(yzLiquidGoldBrush(
                                    MaterialTheme.colorScheme)))
                            Text("当前使用", style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary, maxLines = 1)
                            Text(currentLabel, style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold, maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f))
                            val currentConfig = state.configs
                                .firstOrNull { it.id == state.selectedConfigId }
                            Text(buildString {
                                if (currentConfig != null)
                                    append("${currentConfig.sites.size} 站点")
                                probes[state.selectedConfigId]?.let { probe ->
                                    append(" · " + dev.yingzhou.app.subscription
                                        .InterfaceHealthRules.probeLabel(probe))
                                }
                                if (errorCount > 0) append(" · $errorCount 异常")
                            }, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1)
                            nextInterfaceId(state.configs.map { it.id },
                                state.selectedConfigId)?.let { nextId ->
                                InterfaceGhostAction("切换", enabled = canAdd,
                                    emphasized = true) {
                                    vm.selectSubscriptionConfig(nextId) }
                            }
                        }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState())
                        .padding(horizontal = YzSpace.page, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("全部" to state.configs.size + 1, "当前使用" to null,
                            "本地文件" to state.configs.count { it.importedFromFile } + 1,
                            "网络接口" to state.configs.count { !it.importedFromFile },
                            "有异常" to errorCount).forEachIndexed { index, (label, count) ->
                            InterfaceFilterChip(label, count, selected = statusFilter == index,
                                enabled = index != 4 || errorCount > 0) { statusFilter = index }
                        }
                    }
                }
                // 连通性 + 回退一行说清：测延迟；当前连不上且回退开时
                // 切到实测可达接口，候选也连不上才留在当前。开关默认开、落盘。
                InterfaceGlassCard(modifier = Modifier
                    .padding(horizontal = YzSpace.page, vertical = 4.dp)) {
                Row(Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    InterfaceGhostAction(
                        if (probing) "测中…" else "测连通性",
                        enabled = !probing && state.configs.any { !it.importedFromFile },
                        emphasized = true) { probeAll() }
                    Column(Modifier.weight(1f)) {
                        Text("失败自动回退", style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(dev.yingzhou.app.subscription.InterfaceHealthRules
                            .fallbackHint(fallbackEnabled),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2)
                    }
                    dev.yingzhou.app.ui.YzSwitch(fallbackEnabled, { value ->
                        fallbackEnabled = value
                        healthPrefs.edit().putBoolean("fallback", value).apply()
                    })
                }
                }
                if (!state.loaded || busy) LinearProgressIndicator(
                    Modifier.fillMaxWidth()
                        .padding(horizontal = YzSpace.page, vertical = 2.dp)
                        .height(4.dp).clip(YzShape.prowBadge),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        .copy(alpha = .55f))
                // 列表点更新（非弹窗路径）此前只有进度条、没有取消入口：
                // 镜像/TLS 阶梯转多久就等多久。给真取消键。
                if (busy) Row(
                    Modifier.fillMaxWidth()
                        .padding(horizontal = YzSpace.page, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("处理中…", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f))
                    InterfaceGhostAction("取消导入", enabled = true) {
                        vm.cancelInterfaceAction()
                    }
                }
                if (error.isNotBlank()) InterfaceNotice(error)
                if (state.indexWarning.isNotBlank()) InterfaceNotice(state.indexWarning)
            }
            if (showLocal) item(key = "builtin-custom-interface") {
                val localCurrent = state.selectedConfigId == "local"
                InterfaceGlassCard(selected = localCurrent, enabled = canAdd,
                    onClickLabel = "使用本地接口",
                    onClick = { vm.selectSubscriptionConfig("local") },
                    modifier = Modifier.padding(horizontal = YzSpace.page)) {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        InterfaceIconSeat("folder", localCurrent)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(localState.groupName.ifBlank { "自定义站源" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false))
                                if (localCurrent) CurrentUseBadge()
                            }
                            Text("本地 · ${if (localState.loaded) localState.entries.size else customSourceCount ?: sources.size} 个站源",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                        InterfaceGhostAction("管理", enabled = canAdd) {
                            onLocalManage?.invoke() ?: run { localFallback = true }
                        }
                    }
                }
            }
            item {
                InterfaceSectionTitle("导入的接口",
                    if (filtered.size == state.configs.size) filtered.size.toString()
                    else "${filtered.size}/${state.configs.size}")
                if (state.loaded && filtered.isEmpty() && !showLocal) Box(
                    Modifier.padding(horizontal = YzSpace.page, vertical = 4.dp)) {
                    InlineEmptyState(
                        if (state.configs.isEmpty()) "还没有接口" else "没有匹配的接口",
                        if (state.configs.isEmpty()) "点右上「+」用链接或文件添加影视接口。"
                        else "换个关键词，或清空搜索与状态筛选看看全部接口。",
                        icon = dev.yingzhou.app.ui.appGlyph("globe"),
                        // 添加接口只走右上角「+」，空态不摆大条按钮（哥哥 2026-12-26）。
                        actionLabel = if (state.configs.isEmpty()) "" else "查看全部",
                        onAction = if (state.configs.isEmpty()) null
                            else ({ vm.subscriptionQuery.value = ""; statusFilter = 0 }),
                    )
                }
            }
            items(filtered, key = { it.id }) { config ->
                val current = config.id == state.selectedConfigId
                val refreshOnTap = current && !config.importedFromFile
                val origin = if (config.importedFromFile) "本地文件" else interfaceHost(config.url)
                val currentSite = config.sites.firstOrNull { it.id == state.selectedSiteId }
                InterfaceGlassCard(selected = current, enabled = !busy,
                    onClickLabel = if (refreshOnTap) "更新接口" else "使用接口",
                    onClick = {
                        if (refreshOnTap) vm.updateSubscription(config.id)
                        else vm.selectSubscriptionConfig(config.id)
                    },
                    modifier = Modifier.padding(horizontal = YzSpace.page)) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            InterfaceIconSeat(
                                if (config.importedFromFile) "folder" else "link", current)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(config.label.ifBlank { "未命名接口" },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold, maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false))
                                    if (current) CurrentUseBadge()
                                }
                                if (origin.isNotBlank()) Text(origin,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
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
                                // 分享口令（优化27-C）：对方粘贴到快捷导入即可导入；
                                // 本地文件接口无网络链接，不摆假分享。
                                if (!config.importedFromFile) SourceMenuAction(
                                    "复制分享口令", dev.yingzhou.app.ui.appGlyph("share")) {
                                    dismiss()
                                    val shareText = dev.yingzhou.app.convenience.YzShareCode
                                        .interfaceShareText(config.url, config.label)
                                    if (shareText != null) {
                                        clipboard.setText(androidx.compose.ui.text.AnnotatedString(shareText))
                                        android.widget.Toast.makeText(appContext,
                                            "分享口令已复制（含接口链接本身，请勿公开转发）",
                                            android.widget.Toast.LENGTH_LONG).show()
                                    } else android.widget.Toast.makeText(appContext,
                                        "这个接口链接不合法，无法生成分享口令",
                                        android.widget.Toast.LENGTH_LONG).show()
                                }
                                SourceMenuAction("删除", dev.yingzhou.app.ui.appGlyph("delete"), destructive = true) { dismiss(); deleting = config }
                            }
                        }
                        val hasAnomaly = state.errors[config.id] != null ||
                            config.guardCount > 0 || config.catError.isNotBlank() ||
                            config.invalidCount > 0 || config.unsupportedCount > 0
                        val siteNote = if (current) currentSite?.usabilityNote
                            ?.takeIf { it.isNotBlank() }
                            ?: currentSite?.unsupportedReason?.takeIf { it.isNotBlank() }
                        else null
                        val hasDetail = hasAnomaly || siteNote != null
                        val detailExpanded = config.id in expandedConfigIds
                        // B 紧凑行：所有接口统一一行真实计数+延迟；详情说明默认
                        // 折叠隐藏不撑高页面，点「详情」扩展观看、点「隐藏」收起。
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(dev.yingzhou.app.subscription.InterfaceHealthRules
                                .rowMeta(config.runnableCount, config.sites.size,
                                    config.liveCount, probes[config.id]),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f))
                            if (hasDetail) InterfaceDetailToggle(detailExpanded) {
                                expandedConfigIds = if (detailExpanded)
                                    expandedConfigIds - config.id
                                else expandedConfigIds + config.id
                            }
                            InterfaceGhostAction("选择站点", enabled = !busy,
                                emphasized = current) {
                                onSelectSites?.invoke(config.id) ?: run { siteGroup = config.id }
                            }
                        }
                        if (hasAnomaly && detailExpanded) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (config.unsupportedCount > 0) InterfaceMetaPill("已识别未支持 ${config.unsupportedCount}")
                            if (config.guardCount > 0) InterfaceMetaPill(
                                "Guard ${config.guardCount}/${config.sites.size}", error = config.guardCount == config.sites.size)
                            if (config.invalidCount > 0) InterfaceMetaPill("无效已隔离 ${config.invalidCount}")
                            if (config.catError.isNotBlank()) InterfaceMetaPill("猫源展开失败", error = true)
                        }
                        val extraNotes = listOfNotNull(
                            config.guardNote.takeIf { it.isNotBlank() },
                            config.liveNote.takeIf { it.isNotBlank() },
                            config.catError.takeIf { it.isNotBlank() }?.let { "猫源展开失败：$it" },
                            config.invalidReasons.take(3).takeIf { it.isNotEmpty() }
                                ?.joinToString("；", prefix = "隔离原因："),
                            state.errors[config.id]?.takeIf { it.isNotBlank() },
                        )
                        extraNotes.forEach { note ->
                            Text(note, style = MaterialTheme.typography.bodySmall,
                                maxLines = SettingsVisualRules.DESCRIPTION_MAX_LINES,
                                overflow = TextOverflow.Ellipsis,
                                color = if (note == state.errors[config.id])
                                    MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        }
                        if (current) {
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(dev.yingzhou.app.ui.appGlyph("globe"), null,
                                    Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.primary)
                                Text("当前站点", style = MaterialTheme.typography.labelSmall
                                    .copy(letterSpacing = 1.2.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                Text(currentSite?.name ?: "请选择站点",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f))
                            }
                            if (siteNote != null && detailExpanded) Text(siteNote,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = SettingsVisualRules.DESCRIPTION_MAX_LINES,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            if (state.history.isNotEmpty()) {
                item {
                    InterfaceSectionTitle("历史配置", state.history.size.toString())
                    Text("每接口留最近 5 份旧版，回滚可反悔。",
                        Modifier.padding(horizontal = YzSpace.page, vertical = 2.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(state.history, key = { it.snapshotId }) { snap ->
                    InterfaceGlassCard(modifier = Modifier.padding(horizontal = YzSpace.page)) {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            InterfaceIconSeat("history", false)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(snap.label.ifBlank { "未命名接口" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    InterfaceMetaPill(java.text.SimpleDateFormat("MM-dd HH:mm",
                                        java.util.Locale.CHINA).format(java.util.Date(snap.savedAt)))
                                    InterfaceMetaPill("${snap.siteCount} 个站点")
                                    InterfaceMetaPill(interfaceHost(snap.url).ifBlank { "本地文件" })
                                }
                            }
                            InterfaceGhostAction("回滚", enabled = !busy) { rollingBack = snap }
                        }
                    }
                }
            }
        }
        }
    }
    }
    // 添加接口（哥哥 2026-12-26 参考图感觉）：标题 + 右上文件图标 +
    // 名字/链接输入 + 保存，不再是两张图标卡选方式。
    if (addSheet || adding) AddInterfaceDialog(vm, canAdd,
        onDismiss = { addSheet = false; adding = false },
        onFile = {
            addSheet = false; adding = false
            fileTarget = null; fileImport = true
        })
    if (lineSelection == null) {
        if (fileImport) FileConfigurationEditor(fileTarget, vm) { fileImport = false; fileTarget = null }
        if (editing != null) InterfaceEditor(editing, vm) { editing = null }
        customImportKind?.let { kind ->
            CustomSourceEditor(null, customVm, dismiss = { customImportKind = null }, initialKind = kind)
        }
    }
    lineSelection?.let { selection ->
        InterfaceGlassDialog("选择接口线路",
            onDismiss = { vm.dismissSubscriptionLines() },
            dismissible = true,
            content = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("检测到 ${selection.lines.size} 条线路，选择后才下载。导入后仍需选择接口内站点。", style = MaterialTheme.typography.bodySmall)
                if (selection.invalidCount > 0) Text("已隔离 ${selection.invalidCount} 条无效线路", style = MaterialTheme.typography.bodySmall)
                LazyColumn(Modifier.heightIn(max = 400.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 4.dp)) {
                    items(selection.lines.size, key = { index -> selection.lines[index].url }) { index ->
                        val line = selection.lines[index]
                        InterfaceGlassCard(enabled = !busy, onClickLabel = "选择线路 ${line.name}",
                            onClick = { vm.chooseSubscriptionLine(index) }) {
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                InterfaceIconSeat("link", false)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(line.name, style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold, maxLines = 2,
                                        overflow = TextOverflow.Ellipsis)
                                    Text(interfaceHost(line.url),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Icon(dev.yingzhou.app.ui.appGlyph("chevron"), null,
                                    Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            }, actions = {
            InterfaceDialogButton(if (busy) "取消导入" else "取消") {
                vm.dismissSubscriptionLines() }
        })
    }
    deleting?.let { config -> dev.yingzhou.app.ui.YzConfirmDialog(
        title = "删除接口？",
        body = "删除「${config.label}」及其 ${config.sites.size} 个站点？" +
            (if (config.id == state.selectedConfigId) "它正是当前使用的接口，删除后需要重新选择接口。" else "") +
            "正在播放的内容会继续，接口地址删除后需重新导入。",
        confirmLabel = "确认删除", destructive = true,
        onConfirm = { deleting = null; vm.removeSubscription(config.id) },
        onDismiss = { deleting = null }) }
    rollingBack?.let { snap -> dev.yingzhou.app.ui.YzConfirmDialog(
        title = "回滚到历史配置？",
        body = "把「${snap.label}」恢复成 ${java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA).format(java.util.Date(snap.savedAt))} 保存的版本（${snap.siteCount} 个站点）？当前版本会先自动存一份，回滚后还能再切回来。",
        confirmLabel = "确认回滚",
        onConfirm = { rollingBack = null; vm.rollbackSubscription(snap.snapshotId) },
        onDismiss = { rollingBack = null }) }
    siteGroup?.let { InterfaceSiteDialog(it, vm) { siteGroup = null } }
    if (localFallback) androidx.compose.ui.window.Dialog(onDismissRequest = { localFallback = false },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            SettingsScreen(onBack = { localFallback = false }, vm = vm, isRoot = false)
        }
    }
}

internal fun interfaceHost(url: String): String = runCatching { java.net.URI(url).host.orEmpty() }.getOrDefault("")


/** 接口页玻璃卡：船头形+发丝描边+斜向光泽；选中只升描边与微 tint，
 *  不整面平涂主色（优化10/11 同口径，克制主色）。 */
@Composable
private fun InterfaceGlassCard(
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClickLabel: String? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
    Box(
        modifier.fillMaxWidth()
            .alpha(if (enabled) 1f else .62f)
            .yzLiquidGlass(colors, shape, selected = false,
                elevation = if (selected) 7.dp else 2.dp)
            .then(if (selected) Modifier.border(
                1.5.dp, yzLiquidEdgeBrush(colors, selected = true), shape)
                else Modifier)
            .then(if (onClick != null) Modifier.clickable(
                enabled = enabled, role = Role.Button,
                onClickLabel = onClickLabel, onClick = onClick) else Modifier)
            .then(if (onClick != null) Modifier.semantics { this.selected = selected } else Modifier),
    ) {
        if (selected) Box(Modifier.align(Alignment.CenterStart)
            .padding(start = 5.dp, top = 9.dp, bottom = 9.dp)
            .width(3.dp).fillMaxHeight()
            .clip(YzShape.prowBadge)
            .background(yzLiquidGoldBrush(colors)))
        Box(Modifier.padding(start = if (selected) 15.dp else 10.dp,
            end = 10.dp, top = 6.dp, bottom = 6.dp)) { content() }
    }
}

@Composable
private fun InterfaceIconSeat(glyph: String, selected: Boolean) {
    // 接口图标座与站源同口径：36dp 彩色液态玻璃+类型角标+选中光晕对勾。
    dev.yingzhou.app.ui.YzSourceIconTile(
        kind = when (glyph) {
            "link" -> dev.yingzhou.app.ui.YzIconKind.LINK
            "folder" -> dev.yingzhou.app.ui.YzIconKind.FOLDER
            "history" -> dev.yingzhou.app.ui.YzIconKind.HISTORY
            else -> dev.yingzhou.app.ui.YzIconKind.INTERFACE
        },
        badge = when (glyph) {
            "link" -> "链接"
            "folder" -> "文件"
            else -> null
        },
        size = 36.dp, active = selected,
    )
}

/** 状态小舱：数字完整、自动换行；强调项带主色圆点，异常项走 error 色。 */
@Composable
private fun InterfaceMetaPill(text: String, emphasized: Boolean = false, error: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val ink = when {
        error -> colors.error
        emphasized -> colors.onPrimary
        else -> colors.onSurfaceVariant
    }
    Row(Modifier.yzLiquidGlass(colors, YzShape.prowBadge,
            selected = emphasized && !error, elevation = 1.dp)
        .then(if (error) Modifier
            .background(colors.errorContainer.copy(alpha = .38f))
            .border(1.dp, colors.error.copy(alpha = .5f), YzShape.prowBadge)
            else Modifier)
        .padding(horizontal = 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        if (emphasized || error) Box(Modifier.size(5.dp).clip(YzShape.prowBadge)
            .background(if (error) colors.error else colors.onPrimary))
        Text(text, style = MaterialTheme.typography.labelSmall,
            fontWeight = if (emphasized) FontWeight.SemiBold else FontWeight.Medium,
            color = ink, maxLines = 1)
    }
}

@Composable
private fun CurrentUseBadge() = SettingsSelectedBadge()

/** 筛选 chip：选中玻璃+主色描边+圆点（不再整面平涂粉），计数弱化等宽感。 */
@Composable
private fun InterfaceFilterChip(label: String, count: Int?, selected: Boolean,
    enabled: Boolean = true, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(999.dp)
    Row(Modifier.alpha(if (enabled) 1f else .5f)
        .yzLiquidGlass(colors, shape, selected = selected,
            elevation = if (selected) 5.dp else 1.dp)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { this.selected = selected }
        .heightIn(min = 38.dp)
        .padding(start = 10.dp, end = 10.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        if (selected) Box(Modifier.size(6.dp).clip(YzShape.prowBadge)
            .background(colors.primary))
        Text(label, style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) colors.onPrimary else colors.onSurfaceVariant,
            maxLines = 1)
        if (count != null) Text(count.toString(),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) colors.onPrimary.copy(alpha = .72f)
                else colors.onSurfaceVariant.copy(alpha = .75f),
            maxLines = 1)
    }
}

/** 详情展开/隐藏小键：默认折叠，点开扩展观看长说明，再点隐藏收起。 */
@Composable
private fun InterfaceDetailToggle(expanded: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.yzLiquidGlass(colors,
            androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
            selected = expanded, elevation = if (expanded) 4.dp else 1.dp)
        .clickable(role = Role.Button,
            onClickLabel = if (expanded) "隐藏详情" else "展开详情",
            onClick = onClick)
        .semantics { selected = expanded }
        .heightIn(min = 42.dp)
        .padding(start = 9.dp, end = 7.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(if (expanded) "隐藏" else "详情",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (expanded) colors.onPrimary else colors.primary,
            maxLines = 1)
        Icon(dev.yingzhou.app.ui.appGlyph("chevron"), null,
            Modifier.size(15.dp).graphicsLayer {
                rotationZ = if (expanded) 90f else -90f
            },
            tint = if (expanded) colors.onPrimary else colors.primary)
    }
}

/** 次级动作：玻璃描边小舱+chevron，取代粉字裸按钮。 */
@Composable
private fun InterfaceGhostAction(label: String, enabled: Boolean = true,
    emphasized: Boolean = false, modifier: Modifier = Modifier,
    onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.alpha(if (enabled) 1f else .55f)
        .yzLiquidGlass(colors,
            androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
            selected = emphasized, elevation = if (emphasized) 4.dp else 1.dp)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .heightIn(min = 42.dp)
        .padding(start = 10.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (emphasized) colors.onPrimary else colors.primary,
            maxLines = 1)
        Icon(dev.yingzhou.app.ui.appGlyph("chevron"), null, Modifier.size(15.dp),
            tint = if (emphasized) colors.onPrimary else colors.primary)
    }
}

@Composable
private fun InterfaceSectionTitle(title: String, countText: String) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth()
        .padding(start = YzSpace.page, end = YzSpace.page, top = 6.dp, bottom = 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        YzWakeMark(height = 15.dp)
        Text(title, style = MaterialTheme.typography.titleSmall.copy(letterSpacing = .6.sp),
            fontWeight = FontWeight.Bold, maxLines = 1)
        Text(countText, style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold, color = colors.primary, maxLines = 1)
        Box(Modifier.weight(1f).height(1.dp).background(
            Brush.horizontalGradient(listOf(
                colors.primary.copy(alpha = .28f),
                colors.outlineVariant.copy(alpha = YzAlpha.hairline),
                Color.Transparent))))
    }
}


/** 配置管理液态玻璃弹窗壳：与添加弹窗同语言（深蓝玻璃面+受光+底光+
 *  高光描边+水痕标题+暖金发丝线），不再裸用平色 AlertDialog。 */
@Composable
private fun InterfaceGlassDialog(
    title: String,
    onDismiss: () -> Unit,
    dismissible: Boolean = true,
    headerAction: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
    actions: @Composable RowScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp)
    androidx.compose.ui.window.Dialog(
        onDismissRequest = { if (dismissible) onDismiss() },
        properties = androidx.compose.ui.window.DialogProperties(
            dismissOnBackPress = dismissible,
            dismissOnClickOutside = dismissible,
            usePlatformDefaultWidth = false),
    ) {
        Column(Modifier.fillMaxWidth()
            .padding(horizontal = YzSpace.page)
            .widthIn(max = 440.dp)
            .yzLiquidGlassPanel(colors, shape)
            .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                YzWakeMark(height = 16.dp)
                Text(title, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
                headerAction?.invoke()
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(
                Brush.horizontalGradient(listOf(
                    colors.primary.copy(alpha = .38f),
                    colors.outlineVariant.copy(alpha = YzAlpha.hairline),
                    Color.Transparent))))
            content()
            Row(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
        }
    }
}

/** 弹窗行动键：确认玻璃金、取消静默玻璃，同高同圆角。 */
@Composable
private fun androidx.compose.foundation.layout.RowScope.InterfaceDialogButton(
    label: String,
    primary: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.weight(if (primary) 1.4f else 1f)
        .alpha(if (enabled) 1f else .55f)
        .yzLiquidGlass(colors,
            androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
            selected = primary, elevation = if (primary) 5.dp else 1.dp)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .heightIn(min = 44.dp)
        .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center) {
        Text(label, style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = if (primary) colors.onPrimary else colors.onSurface,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 弹窗输入框玻璃色：半透明容器面+主色聚焦描边，不再默认实色。 */
@Composable
private fun interfaceGlassFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        .copy(alpha = .55f),
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer
        .copy(alpha = .45f),
    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainer
        .copy(alpha = .30f),
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
        .copy(alpha = .55f),
    focusedLabelColor = MaterialTheme.colorScheme.primary,
)

/** 错误/警告玻璃提示卡：error 微染玻璃面+描边，不再裸红字。 */
@Composable
private fun InterfaceNotice(text: String) {
    val colors = MaterialTheme.colorScheme
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
    Row(Modifier.fillMaxWidth()
        .padding(horizontal = YzSpace.page, vertical = 4.dp)
        .yzLiquidGlass(colors, shape, elevation = 1.dp)
        .background(colors.errorContainer.copy(alpha = .32f))
        .border(1.dp, colors.error.copy(alpha = .45f), shape)
        .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(Modifier.size(6.dp).clip(YzShape.prowBadge)
            .background(colors.error))
        Text(text, style = MaterialTheme.typography.bodyMedium,
            color = colors.error, modifier = Modifier.weight(1f))
    }
}

/**
 * 添加影视接口（哥哥 2026-12-26 参考「添加订阅」感觉）：
 * 标题行右上一个文件图标（点它走文件导入），下方名字、链接两输入框，
 * 右下「保存」。液态玻璃壳与全页同语言，不再摆两张大图标卡选方式。
 */
@Composable
private fun AddInterfaceDialog(
    vm: SettingsViewModel,
    canAdd: Boolean,
    onDismiss: () -> Unit,
    onFile: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var name by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(vm.subscriptionName.value) }
    var url by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(vm.subscriptionUrl.value) }
    val busy by vm.busy.collectAsState()
    val busyEscape = dev.yingzhou.app.ui.rememberBusyEscape(busy)
    val error by vm.subscriptionError.collectAsState()
    LaunchedEffect(Unit) { vm.subscriptionError.value = "" }
    val canSave = canAdd && !busy && name.isNotBlank() && url.isNotBlank()
    InterfaceGlassDialog("添加影视接口",
        // 导入中返回键/点外真取消退出，不再锁死等 30 秒逃生。
        onDismiss = { if (busy) vm.cancelInterfaceAction(); onDismiss() },
        dismissible = true,
        headerAction = {
            // 文件导入就是右上一个文件图标（无文字）。
            Box(Modifier.size(40.dp)
                .alpha(if (canAdd && !busy) 1f else .55f)
                .yzLiquidGlass(colors,
                    androidx.compose.foundation.shape.CircleShape)
                .clickable(enabled = canAdd && !busy, role = Role.Button,
                    onClickLabel = "文件导入") { onFile() },
                contentAlignment = Alignment.Center) {
                Icon(dev.yingzhou.app.ui.appGlyph("folder"), "文件导入",
                    Modifier.size(20.dp), tint = colors.onSurface)
            }
        },
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { if (it.length <= 80) name = it },
                    placeholder = { Text("名字") }, singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    colors = interfaceGlassFieldColors(),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                OutlinedTextField(url, { url = cleanPastedUrl(url, it) },
                    placeholder = { Text("链接") }, singleLine = true,
                    enabled = !busy,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri,
                        imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                        autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    colors = interfaceGlassFieldColors(),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp)
                    .clip(YzShape.prowBadge),
                    color = colors.primary,
                    trackColor = colors.surfaceContainerHigh.copy(alpha = .55f))
                if (busy) Text("导入中…点「取消导入」或按返回键可退出",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
                if (error.isNotBlank()) Text(error, color = colors.error,
                    style = MaterialTheme.typography.bodySmall)
            }
        }, actions = {
            if (busy) InterfaceDialogButton("取消导入") {
                vm.cancelInterfaceAction(); onDismiss() }
            Spacer(Modifier.weight(1f))
            Box(Modifier.alpha(if (canSave) 1f else .45f)
                .yzLiquidGlass(colors,
                    androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                    selected = canSave, elevation = if (canSave) 5.dp else 1.dp)
                .clickable(enabled = canSave, role = Role.Button,
                    onClickLabel = "保存") {
                    url = SubscriptionUrls.cleanInput(url)
                    vm.subscriptionName.value = name
                    vm.subscriptionUrl.value = url
                    vm.importSubscription(onDismiss)
                }
                .heightIn(min = 44.dp)
                .padding(horizontal = 22.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center) {
                Text(if (busy) "处理中…" else "保存",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (canSave) colors.onPrimary else colors.onSurface,
                    maxLines = 1)
            }
        })
}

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
    InterfaceGlassDialog(if (config == null) "新增接口" else "编辑接口",
        onDismiss = { if (busy) vm.cancelInterfaceAction(); onDismiss() },
        dismissible = true,
        content = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { if (it.length <= 80) name = it }, label = { Text("接口名称") },
                    placeholder = { Text("例如：我的片库") }, singleLine = true, enabled = !busy,
                    modifier = Modifier.fillMaxWidth(), colors = interfaceGlassFieldColors(),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                OutlinedTextField(url, { url = cleanPastedUrl(url, it) }, label = { Text(if (config?.importedFromFile == true) "文件标识" else "接口地址") }, singleLine = true, enabled = !busy && config?.importedFromFile != true,
                    placeholder = { Text("https://…") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri,
                        imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                        autoCorrectEnabled = false),
                    visualTransformation = if (reveal) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(), colors = interfaceGlassFieldColors(),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    MediaAction(if (reveal) dev.yingzhou.app.ui.appGlyph("eye-off") else dev.yingzhou.app.ui.appGlyph("eye"),
                        if (reveal) "隐藏地址" else "显示地址") { reveal = !reveal }
                    MediaAction(dev.yingzhou.app.ui.appGlyph("copy"), "复制地址", enabled = url.isNotBlank()) {
                        clipboard.setText(androidx.compose.ui.text.AnnotatedString(url))
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp)
                    .clip(YzShape.prowBadge),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        .copy(alpha = .55f))
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                Text(if (config == null) "粘贴整段文字会自动提取地址。导入后可选择站点。"
                    else "改名无需下载。新地址加载成功后才会替换原接口。",
                    style = MaterialTheme.typography.bodySmall)
            }
        }, actions = {
            InterfaceDialogButton(if (busy) "取消导入" else "取消") {
                if (busy) vm.cancelInterfaceAction(); onDismiss() }
            InterfaceDialogButton(
                if (busy) "处理中…" else if (config == null) "导入" else "保存",
                primary = true,
                enabled = !busy && name.isNotBlank() && url.isNotBlank()) {
                url = SubscriptionUrls.cleanInput(url)
                if (config == null) {
                    vm.subscriptionName.value = name; vm.subscriptionUrl.value = url; vm.importSubscription(onDismiss)
                } else vm.editSubscription(config.id, name, url, onDismiss)
            }
        })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun InterfaceSiteDialog(groupId: String, vm: SettingsViewModel, onDismiss: () -> Unit) {
    val state by vm.subscriptionState.collectAsState()
    val config = state.configs.firstOrNull { it.id == groupId }
    var query by remember(groupId) { mutableStateOf("") }
    var onlyUsable by remember(groupId) { mutableStateOf(false) }
    InterfaceGlassDialog(config?.label ?: "选择站点",
        onDismiss = onDismiss, content = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val allSites = config?.sites.orEmpty()
            val usableCount = allSites.count { it.runtimeSupported }
            // 状态小舱与接口页同语言：可运行/未支持完整呈现，不截断。
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                InterfaceMetaPill("共 ${allSites.size} 个站点", emphasized = true)
                InterfaceMetaPill("可运行 $usableCount")
                InterfaceMetaPill("已识别未支持 ${allSites.size - usableCount}")
                if (config != null && config.guardCount > 0)
                    InterfaceMetaPill("Guard ${config.guardCount}/${allSites.size}",
                        error = config.guardCount == allSites.size)
            }
            MediaQuery(query, { query = it }, "搜索站点")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                InterfaceFilterChip("全部", allSites.size, selected = !onlyUsable) { onlyUsable = false }
                InterfaceFilterChip("可使用", usableCount, selected = onlyUsable,
                    enabled = usableCount > 0) { onlyUsable = true }
            }
            val sites = allSites.filter {
                (!onlyUsable || it.runtimeSupported) &&
                    (it.name.contains(query, true) || it.key.contains(query, true))
            }
            if (query.isNotBlank() || onlyUsable) Text("显示 ${sites.size}/${allSites.size} 个站点",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn(Modifier.heightIn(max = 440.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp)) {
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
                    val chosen = site.id == state.selectedSiteId
                    val note = site.usabilityNote.takeIf { it.isNotBlank() }
                        ?: site.unsupportedReason.takeIf { it.isNotBlank() }
                    InterfaceGlassCard(selected = chosen, enabled = site.runtimeSupported,
                        onClickLabel = "使用站点 ${site.name}",
                        onClick = { vm.selectSubscriptionSite(site.id); onDismiss() }) {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            InterfaceIconSeat("globe", chosen)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(site.name, style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold, maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false))
                                    if (chosen) CurrentUseBadge()
                                }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    InterfaceMetaPill(siteKindLabel(site.kind.name),
                                        emphasized = site.runtimeSupported)
                                    if (!site.runtimeSupported) InterfaceMetaPill("暂不支持", error = true)
                                    else if (site.missingSpider) InterfaceMetaPill("缺 spider/JAR", error = true)
                                    else if (site.needsPanConfig) InterfaceMetaPill("需网盘配置")
                                }
                                if (note != null) Text(note,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (site.runtimeSupported && !site.missingSpider)
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    else MaterialTheme.colorScheme.error)
                            }
                            if (chosen) Icon(dev.yingzhou.app.ui.appGlyph("check"), "当前站点",
                                Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }, actions = {
        InterfaceDialogButton("关闭", primary = true) { onDismiss() }
    })
}

/** 站点类型人话标签（与选站弹层 siteLabel 同口径的简版）。 */
private fun siteKindLabel(kind: String): String = when (kind) {
    "CMS_JSON" -> "CMS"
    "CMS_XML" -> "CMS XML"
    "REMOTE_PYTHON" -> "PY"
    "CATVOD" -> "JAR"
    "CAT_NODE" -> "猫源"
    "T4" -> "T4"
    "JAVASCRIPT" -> "JS"
    "LIVE_M3U", "LIVE_TXT" -> "直播"
    else -> "未识别"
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
    InterfaceGlassDialog(if (config == null) "导入配置文件" else "更新文件配置",
        onDismiss = { if (busy) vm.cancelInterfaceAction(); onDismiss() },
        dismissible = true,
        content = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("选择 TVBox 配置、站点数组或直播 M3U/TXT 文件（最大 8 MiB）。多线路将先显示选择页。部分站点仍需联网。", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(name, { if (it.length <= 80) name = it }, label = { Text("接口名称") }, enabled = !busy, singleLine = true,
                modifier = Modifier.fillMaxWidth(), colors = interfaceGlassFieldColors(),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
            OutlinedTextField(base, { base = cleanPastedUrl(base, it) }, label = { Text("原配置地址（可选）") }, enabled = !busy, singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri,
                    imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                    autoCorrectEnabled = false),
                visualTransformation = if (revealBase) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                supportingText = { Text("仅在文件含相对路径时填写，不会访问此地址。") },
                modifier = Modifier.fillMaxWidth(), colors = interfaceGlassFieldColors(),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                MediaAction(if (revealBase) dev.yingzhou.app.ui.appGlyph("eye-off") else dev.yingzhou.app.ui.appGlyph("eye"),
                    if (revealBase) "隐藏地址" else "显示地址") { revealBase = !revealBase }
            }
            Row(Modifier.fillMaxWidth()) {
                InterfaceDialogButton(
                    if (selected == null) "选择配置文件" else "已选择文件，点此重选",
                    primary = selected == null, enabled = !busy) {
                    picker.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp)
                    .clip(YzShape.prowBadge),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        .copy(alpha = .55f))
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        } }, actions = {
            InterfaceDialogButton(if (busy) "取消导入" else "取消") {
                if (busy) vm.cancelInterfaceAction(); onDismiss() }
            InterfaceDialogButton(if (busy) "导入中…" else "导入", primary = true,
                enabled = !busy && selected != null && name.isNotBlank()) {
                selected?.let { vm.importSubscriptionFile(context, it, name, config?.id.orEmpty(), base, onDismiss) }
            }
        })
}

/** 连通性探测：GET 接口地址计时（不读全量正文），5 秒超时。 */
private fun probeInterface(configId: String, url: String):
    dev.yingzhou.app.subscription.InterfaceHealthRules.Probe {
    val start = System.currentTimeMillis()
    return runCatching {
        val normalized = SubscriptionUrls.normalize(SubscriptionUrls.cleanInput(url)) ?: url
        val (clean, userInfo) = dev.yingzhou.app.subscription.CatNodeSource
            .splitUserInfo(normalized)
        val conn = (java.net.URL(clean).openConnection()
            as java.net.HttpURLConnection).apply {
            connectTimeout = 5_000; readTimeout = 5_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent",
                dev.yingzhou.app.subscription.SubscriptionTransport.BROWSER_UA)
            // 与传输层同一 Basic 构造（百分号解码），探活与真导入口径一致。
            if (userInfo.isNotBlank()) setRequestProperty("Authorization",
                dev.yingzhou.app.subscription.CatNodeSource.basicAuthHeader(userInfo))
        }
        try {
            val code = conn.responseCode
            dev.yingzhou.app.subscription.InterfaceHealthRules.Probe(
                configId, System.currentTimeMillis() - start, code)
        } finally { conn.disconnect() }
    }.getOrElse {
        // 探活与真导入口径对齐：URLConnection 的 TLS 指纹被站方掐断
        // 时，真导入走平台引擎（Cronet）能通，探活却报连不上还会
        // 触发回退切走当前接口。https 失败时用平台引擎小限额复探：
        // 拿到状态码或正文超限（说明 2xx 在回数据）都算探到。
        val normalized = SubscriptionUrls.normalize(SubscriptionUrls.cleanInput(url)) ?: url
        val (clean, userInfo) = dev.yingzhou.app.subscription.CatNodeSource
            .splitUserInfo(normalized)
        val platformProbe = if (!clean.startsWith("https://", true)) null else runCatching {
            val headers = mutableMapOf(
                "User-Agent" to dev.yingzhou.app.subscription.SubscriptionTransport.BROWSER_UA,
                "Accept" to "*/*")
            if (userInfo.isNotBlank()) headers["Authorization"] =
                dev.yingzhou.app.subscription.CatNodeSource.basicAuthHeader(userInfo)
            dev.yingzhou.app.subscription.PlatformHttpTransport.defaultDownloader()
                .download(clean, headers, 2048,
                    System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(8))
        }.getOrElse { e ->
            if ((e as? dev.yingzhou.app.subscription.SubscriptionFailure)?.code == "TOO_LARGE")
                dev.yingzhou.app.subscription.PlatformHttpTransport.Response(
                    200, null, ByteArray(0), null)
            else null
        }
        if (platformProbe != null)
            dev.yingzhou.app.subscription.InterfaceHealthRules.Probe(
                configId, System.currentTimeMillis() - start, platformProbe.status)
        else dev.yingzhou.app.subscription.InterfaceHealthRules.Probe(configId, -1, 0)
    }
}
