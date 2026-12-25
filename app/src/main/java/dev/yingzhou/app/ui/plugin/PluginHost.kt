package dev.yingzhou.app.ui.plugin

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import dev.yingzhou.app.plugin.PluginBusHost
import dev.yingzhou.app.plugin.PluginExtensionRules
import dev.yingzhou.app.plugin.PluginPage
import dev.yingzhou.app.plugin.PluginPageAction
import dev.yingzhou.app.plugin.PluginPageComponent
import dev.yingzhou.app.plugin.PluginPageItem
import dev.yingzhou.app.plugin.PluginPageRules
import dev.yingzhou.app.plugin.PluginRegistry
import dev.yingzhou.app.plugin.PluginRuntime
import dev.yingzhou.app.plugin.PluginSlotEntry
import dev.yingzhou.app.plugin.PluginSlots
import dev.yingzhou.app.plugin.PluginStore
import dev.yingzhou.app.plugin.YzPluginManifestRules
import dev.yingzhou.app.plugin.ZoneModuleState
import dev.yingzhou.app.plugin.ZoneModules
import dev.yingzhou.app.ui.YzPrimaryButton
import dev.yingzhou.app.ui.YzShape
import dev.yingzhou.app.ui.YzTonalButton
import dev.yingzhou.app.ui.appGlyph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// 作者：无聊
// 路5 插件宿主位真实渲染：底栏（AppNavigation+GlassBottomBar 附加项）/
// 首页卡/设置项/播放功能区四处共用本文件。入口来自 PluginSlots 注册表
// （启用出现、停用/卸载消失、套各插槽限额），点入口调插件 open() 拿
// 页面描述原生渲染（PluginPageContent），插件不直接画 UI。

/** 某插槽当前应渲染的入口；回前台时刷新（管理页启用/停用后立即生效）。 */
@Composable
fun rememberPluginSlotEntries(slot: String): List<PluginSlotEntry> {
    val context = LocalContext.current
    var entries by remember(slot) { mutableStateOf(emptyList<PluginSlotEntry>()) }
    var tick by remember(slot) { mutableIntStateOf(0) }
    // 扩展点即时增删：安装/启停/卸载 bump 注册表版本，宿主位立刻
    // 重算（不等回前台），停用当场消失、启用当场出现。
    val registryVersion by PluginRegistry.version.collectAsState()
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, slot) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) tick++
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(slot, tick, registryVersion) {
        entries = withContext(Dispatchers.IO) {
            runCatching { PluginSlots.visible(PluginStore(context).list(), slot) }
                .getOrDefault(emptyList())
        }
    }
    return entries
}

/** 优化37 统一区块注册表：内置（停用集=hiddenNav）+ 外来插件区块同表，
 *  回前台刷新；根底栏与管理页共用，保证启停后入口同增同减。 */
@Composable
fun rememberZoneModules(disabledBuiltin: Set<String>): List<ZoneModuleState> {
    val context = LocalContext.current
    var states by remember(disabledBuiltin) { mutableStateOf(emptyList<ZoneModuleState>()) }
    var tick by remember { mutableIntStateOf(0) }
    val registryVersion by PluginRegistry.version.collectAsState()
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) tick++
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(disabledBuiltin, tick, registryVersion) {
        states = withContext(Dispatchers.IO) {
            runCatching {
                ZoneModules.registry(dev.yingzhou.app.BuildConfig.VERSION_NAME,
                    disabledBuiltin, PluginStore(context).list())
            }.getOrDefault(emptyList())
        }
    }
    return states
}


/**
 * 统一插件调用：带插件间数据/事件会话，调用成功后投递事件给订阅者。
 * 所有宿主位（货架/详情/播放/搜索/页面）共用，启停与自动停用同口径。
 */
suspend fun callPluginCapability(
    store: PluginStore,
    pluginId: String,
    capability: String,
    argsJson: String,
    onAutoDisable: () -> Unit = {},
): String = withContext(Dispatchers.IO) {
    val plugin = store.get(pluginId)
        ?: throw IllegalStateException("插件未安装或已被卸载")
    if (!plugin.enabled) throw IllegalStateException("插件已停用，在插件中心重新启用后可用")
    if (capability !in plugin.manifest.capabilities)
        throw IllegalStateException("插件未声明 $capability 能力")
    val bus = PluginBusHost(store)
    val session = bus.session(plugin)
    val kv = store.kv(pluginId)
    val json = PluginRuntime.callAny(
        plugin, store.scriptText(pluginId), capability, argsJson, kv,
        onKvChanged = { store.saveKv(pluginId, it) },
        onAutoDisable = { id -> store.setEnabled(id, false); onAutoDisable() },
        interop = session,
        // 宿主能力 API v2 真服务：播放/收藏历史池/下载/通知/主题等。
        host = AndroidPluginHostServices(store.appContext),
        appVersion = dev.yingzhou.app.BuildConfig.VERSION_NAME,
    )
    bus.dispatch(session)
    json
}

/** 插件页弹层（详情/播放/货架条目/搜索条目共用，不打断当前页）。 */
@Composable
fun PluginEntryDialog(entry: PluginSlotEntry, contextJson: String = "",
    onDismiss: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = YzShape.prowControl, color = c.surface,
            modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp)) {
            Column {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(entry.title, Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = onDismiss) { Text("关闭") }
                }
                PluginPageContent(entry.pluginId, entry.slot, entry.title,
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    contextJson = contextJson)
            }
        }
    }
}

/** 首页卡宿主位（home_card，上限 6）：横滑卡片，点开插件页。 */
@Composable
fun PluginHomeCards(entries: List<PluginSlotEntry>, onOpen: (PluginSlotEntry) -> Unit) {
    if (entries.isEmpty()) return
    val c = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("插件", style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold, color = c.onSurface)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(entries, key = { it.pluginId }) { entry ->
                Column(
                    Modifier.width(148.dp).clip(YzShape.prowControl)
                        .background(c.surfaceContainerLow.copy(alpha = .72f))
                        .border(1.dp, c.outlineVariant.copy(alpha = .35f), YzShape.prowControl)
                        .clickable(role = Role.Button) { onOpen(entry) }
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(36.dp).clip(YzShape.prowBadge)
                        .background(c.primaryContainer), contentAlignment = Alignment.Center) {
                        Icon(appGlyph(entry.icon), null, Modifier.size(20.dp),
                            tint = c.onPrimaryContainer)
                    }
                    Text(entry.title, style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    Text(entry.pluginName, style = MaterialTheme.typography.bodySmall,
                        color = c.onSurfaceVariant, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** 设置项宿主位（settings，上限 8）：与设置分组同壳，点开插件页。 */
@Composable
fun PluginSettingsEntries(entries: List<PluginSlotEntry>, onOpen: (PluginSlotEntry) -> Unit) {
    if (entries.isEmpty()) return
    dev.yingzhou.app.ui.settings.SettingsSection(
        "插件入口", description = "已启用插件挂到设置里的入口，停用插件后消失",
        trailing = "${entries.size}",
    ) {
        entries.forEachIndexed { index, entry ->
            if (index > 0) dev.yingzhou.app.ui.settings.SettingsDivider()
            dev.yingzhou.app.ui.settings.SettingsNavigationRow(
                entry.title, entry.pluginName,
                onClick = { onOpen(entry) }, icon = entry.icon)
        }
    }
}

/** 播放功能区宿主位（player_action，上限 4）：行入口，点开弹层渲染插件页，不打断播放。 */
@Composable
fun PluginPlayerActions(contextJson: String = "") {
    val entries = rememberPluginSlotEntries("player_action")
    if (entries.isEmpty()) return
    val c = MaterialTheme.colorScheme
    var opened by remember { mutableStateOf<PluginSlotEntry?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(Modifier.padding(start = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Spacer(Modifier.size(4.dp, 14.dp).clip(RoundedCornerShape(2.dp))
                .background(c.primary))
            Text("插件功能", style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold, color = c.onSurfaceVariant)
        }
        Column(Modifier.fillMaxWidth().clip(YzShape.prowControl)
            .background(c.surfaceContainerLow.copy(alpha = .72f))
            .border(1.dp, c.outlineVariant.copy(alpha = .35f), YzShape.prowControl)
            .padding(horizontal = 12.dp, vertical = 6.dp)) {
            entries.forEach { entry ->
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    .clickable(role = Role.Button) { opened = entry },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(34.dp).clip(YzShape.prowBadge)
                        .background(c.primaryContainer), contentAlignment = Alignment.Center) {
                        Icon(appGlyph(entry.icon), null, Modifier.size(19.dp),
                            tint = c.onPrimaryContainer)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(entry.title, style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(entry.pluginName, style = MaterialTheme.typography.bodySmall,
                            color = c.onSurfaceVariant, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                    Icon(appGlyph("chevron"), null, Modifier.size(18.dp), tint = c.outline)
                }
            }
        }
    }
    opened?.let { entry ->
        PluginEntryDialog(entry, contextJson) { opened = null }
    }
}


/** 详情动作宿主位（detail_action，上限 4）：详情页行动区下方一行
 *  插件动作，带当前条目上下文调 open()，弹层渲染不离开详情。 */
@Composable
fun PluginDetailActions(contextJson: String) {
    val entries = rememberPluginSlotEntries("detail_action")
    if (entries.isEmpty()) return
    val c = MaterialTheme.colorScheme
    var opened by remember { mutableStateOf<PluginSlotEntry?>(null) }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(entries, key = { it.pluginId }) { entry ->
            Row(Modifier.clip(YzShape.prowControl)
                .background(c.surfaceContainerLow.copy(alpha = .72f))
                .border(1.dp, c.outlineVariant.copy(alpha = .35f), YzShape.prowControl)
                .clickable(role = Role.Button) { opened = entry }
                .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Icon(appGlyph(entry.icon), null, Modifier.size(17.dp), tint = c.primary)
                Text(entry.title, style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
    opened?.let { entry ->
        PluginEntryDialog(entry, contextJson) { opened = null }
    }
}

/** 单个扩展条目加载状态（货架/搜索源共用）。 */
private sealed interface ExtensionLoad {
    data object Loading : ExtensionLoad
    data class Done(val items: List<PluginExtensionRules.ExtensionItem>) : ExtensionLoad
    data class Failed(val message: String) : ExtensionLoad
}

@Composable
private fun rememberExtensionItems(
    entry: PluginSlotEntry, capability: String, argsJson: String, max: Int,
): ExtensionLoad {
    val context = LocalContext.current
    val registryVersion by PluginRegistry.version.collectAsState()
    var load by remember(entry.pluginId, capability, argsJson, registryVersion) {
        mutableStateOf<ExtensionLoad>(ExtensionLoad.Loading)
    }
    LaunchedEffect(entry.pluginId, capability, argsJson, registryVersion) {
        load = ExtensionLoad.Loading
        load = try {
            val json = callPluginCapability(
                PluginStore(context), entry.pluginId, capability, argsJson)
            ExtensionLoad.Done(PluginExtensionRules.parseItems(json, max))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ExtensionLoad.Failed(dev.yingzhou.app.diagnostics.HumanError.sanitize(
                e.message, "插件加载失败"))
        }
    }
    return load
}

/**
 * 首页货架宿主位（home_shelf，上限 4 个插件）：每个插件调 shelf()
 * 供一排条目（封面/标题/副题/角标宿主原生排版），点条目带条目
 * 上下文打开插件页。玩功能插件挂这里长出来，不内置堆功能。
 * 加载失败明示原因、空货架明示为空，不摆假条目。
 */
@Composable
fun PluginHomeShelves() {
    val entries = rememberPluginSlotEntries("home_shelf")
    if (entries.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        entries.forEach { entry ->
            key(entry.pluginId) { PluginHomeShelf(entry) }
        }
    }
}

@Composable
private fun PluginHomeShelf(entry: PluginSlotEntry) {
    val c = MaterialTheme.colorScheme
    var opened by remember(entry.pluginId) {
        mutableStateOf<Pair<PluginSlotEntry, String>?>(null)
    }
    val load = rememberExtensionItems(entry, "shelf",
        PluginExtensionRules.shelfArgs(), PluginExtensionRules.MAX_SHELF_ITEMS)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Icon(appGlyph(entry.icon), null, Modifier.size(18.dp), tint = c.primary)
            Text(entry.title, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold, color = c.onSurface, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Text(entry.pluginName, style = MaterialTheme.typography.bodySmall,
                color = c.onSurfaceVariant, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        when (load) {
            ExtensionLoad.Loading -> Text("正在加载插件货架…",
                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            is ExtensionLoad.Failed -> Text(load.message,
                style = MaterialTheme.typography.bodySmall, color = c.error)
            is ExtensionLoad.Done -> if (load.items.isEmpty()) {
                Text("该插件货架暂时没有内容。",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.onSurfaceVariant)
            } else LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(load.items, key = { it.id }) { item ->
                    Column(Modifier.width(118.dp).clip(YzShape.prowControl)
                        .background(c.surfaceContainerLow.copy(alpha = .72f))
                        .border(1.dp, c.outlineVariant.copy(alpha = .35f),
                            YzShape.prowControl)
                        .clickable(role = Role.Button) {
                            opened = entry to itemContextJson(item)
                        }
                        .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.fillMaxWidth().height(72.dp)
                            .clip(YzShape.prowBadge).background(c.primaryContainer),
                            contentAlignment = Alignment.Center) {
                            if (item.cover.isNotBlank()) AsyncImage(
                                model = item.cover, contentDescription = item.title,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop)
                            else Icon(appGlyph(entry.icon), null,
                                Modifier.size(24.dp), tint = c.onPrimaryContainer)
                            if (item.badge.isNotBlank()) Box(
                                Modifier.align(Alignment.TopEnd).padding(5.dp)
                                    .clip(YzShape.prowBadge).background(c.primary)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)) {
                                Text(item.badge,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold, color = c.onPrimary)
                            }
                        }
                        Text(item.title, style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                        if (item.subtitle.isNotBlank()) Text(item.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.onSurfaceVariant, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
    opened?.let { (openedEntry, contextJson) ->
        PluginEntryDialog(openedEntry, contextJson) { opened = null }
    }
}

private fun itemContextJson(item: PluginExtensionRules.ExtensionItem): String =
    org.json.JSONObject().put("item", org.json.JSONObject()
        .put("id", item.id).put("title", item.title)
        .put("subtitle", item.subtitle).put("badge", item.badge)).toString()

/**
 * 搜索源宿主位（search_source，上限 8）：搜索结果页按关键词逐个
 * 调插件 search() 并按来源分组渲染结果，点条目带上下文打开插件
 * 页。单源失败只标该源、不拖垮整页；无关键词不调用。
 */
@Composable
fun PluginSearchSources(keyword: String) {
    val entries = rememberPluginSlotEntries("search_source")
    if (entries.isEmpty() || keyword.isBlank()) return
    Column(Modifier.fillMaxWidth().heightIn(max = 300.dp)
        .verticalScroll(rememberScrollState())
        .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        entries.forEach { entry ->
            key(entry.pluginId) { PluginSearchSource(entry, keyword) }
        }
    }
}

@Composable
private fun PluginSearchSource(entry: PluginSlotEntry, keyword: String) {
    val c = MaterialTheme.colorScheme
    var opened by remember(entry.pluginId) {
        mutableStateOf<Pair<PluginSlotEntry, String>?>(null)
    }
    val load = rememberExtensionItems(entry, "search",
        PluginExtensionRules.searchArgs(keyword),
        PluginExtensionRules.MAX_SEARCH_ITEMS)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Icon(appGlyph(entry.icon), null, Modifier.size(17.dp), tint = c.primary)
            Text("${entry.title} · ${entry.pluginName}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        when (load) {
            ExtensionLoad.Loading -> Text("正在搜索…",
                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            is ExtensionLoad.Failed -> Text(load.message,
                style = MaterialTheme.typography.bodySmall, color = c.error)
            is ExtensionLoad.Done -> if (load.items.isEmpty()) {
                Text("该来源没有找到结果。",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.onSurfaceVariant)
            } else load.items.forEach { item ->
                Row(Modifier.fillMaxWidth().clip(YzShape.prowControl)
                    .background(c.surfaceContainerLow.copy(alpha = .72f))
                    .border(1.dp, c.outlineVariant.copy(alpha = .35f),
                        YzShape.prowControl)
                    .clickable(role = Role.Button) {
                        opened = entry to itemContextJson(item)
                    }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (item.cover.isNotBlank()) AsyncImage(
                        model = item.cover, contentDescription = item.title,
                        modifier = Modifier.size(40.dp, 54.dp)
                            .clip(YzShape.prowBadge),
                        contentScale = ContentScale.Crop)
                    Column(Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(item.title, style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        if (item.subtitle.isNotBlank()) Text(item.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.onSurfaceVariant, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                    if (item.badge.isNotBlank()) Text(item.badge,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold, color = c.primary)
                }
            }
        }
    }
    opened?.let { (openedEntry, contextJson) ->
        PluginEntryDialog(openedEntry, contextJson) { opened = null }
    }
}

/** 插件页整页（底栏/首页/设置入口落点）。 */
@Composable
fun PluginPageScreen(pluginId: String, slot: String, fallbackTitle: String,
    onBack: () -> Unit, onExitHome: () -> Unit = onBack) {
    // 优化36/37：插件区块（bottom_bar 入口）与内置区块同规格底栏，
    // 宿主统一渲染、插件不自画——区块首页（重开 open()）+ 页面真实
    // 动作页签（封顶 3，点按调 action() 整页替换，与正文按钮同一
    // 链路）+ 末位统一「返回主页」，总键 2–5；插件动作 ≥2 个时落
    // 4–5 统一区间，动作不足不摆假页签凑数。样式跟随主界面底栏。
    val isZone = slot == "bottom_bar"
    var actions by remember(pluginId, slot) {
        mutableStateOf<List<PluginPageAction>>(emptyList()) }
    var selectedTab by remember(pluginId, slot) { mutableIntStateOf(0) }
    var homeSignal by remember(pluginId, slot) { mutableIntStateOf(0) }
    var actionSignal by remember(pluginId, slot) {
        mutableStateOf<Pair<String, Int>?>(null) }
    // 页签动作先按宿主口径过滤（冒名返回主页/首页、同名去重、封顶 3），
    // 与 GlassBottomBar 内清洗同结果，索引映射不漂移。
    val tabActions = actions
        .filter { it.label.isNotBlank() &&
            it.label != dev.yingzhou.app.ui.ZoneDockRules.RETURN_HOME_LABEL &&
            it.label != "首页" }
        .distinctBy { it.label }
        .take(dev.yingzhou.app.ui.ZoneDockRules.MAX_ZONE_TABS - 1)
    val homeTitle = fallbackTitle.trim()
        .takeIf { it.isNotBlank() &&
            it != dev.yingzhou.app.ui.ZoneDockRules.RETURN_HOME_LABEL &&
            it != "首页" } ?: "区块"
    Scaffold(
        // 顶部只垫一次：页头/TopAppBar 自带状态栏安全区，Scaffold 不再叠一层空区（哥哥 2026-12-26）。
        contentWindowInsets = WindowInsets(0, 0, 0, 0) // 底栏自带 navigationBarsPadding，Scaffold 顶/底都不再叠,containerColor = Color.Transparent, topBar = {
        dev.yingzhou.app.ui.settings.SettingsSubPageHeader(
            title = fallbackTitle.ifBlank { "插件" },
            subtitle = "插件页面 · 宿主原生渲染",
            onBack = onBack, eyebrow = YzPluginManifestRules.slotLabel(slot))
    }, bottomBar = {
        if (isZone) dev.yingzhou.app.ui.GlassBottomBar(
            selectedIndex = selectedTab.coerceIn(0, tabActions.size),
            onSelect = { index ->
                when {
                    index == tabActions.size + 1 -> onExitHome()
                    index == 0 -> { selectedTab = 0; homeSignal++ }
                    else -> tabActions.getOrNull(index - 1)?.let { action ->
                        selectedTab = index
                        actionSignal = action.id to
                            ((actionSignal?.second ?: 0) + 1)
                    }
                }
            },
            modifier = Modifier.navigationBarsPadding(),
            style = dev.yingzhou.app.ui.LocalThemeNavigation.current,
            zoneTabs = listOf(homeTitle to "plug") +
                tabActions.map { it.label to "plug" })
    }) { padding ->
        dev.yingzhou.app.ui.settings.SettingsInnerPageFrame(Modifier.padding(padding)) {
        PluginPageContent(pluginId, slot, fallbackTitle,
            Modifier.fillMaxSize()
                .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 12.dp),
            onActionsChanged = { actions = it },
            homeSignal = homeSignal,
            actionSignal = actionSignal)
        }
    }
}

/**
 * 页面描述渲染器最小版：调 open() → 标题/正文/条目/动作原生排版；
 * 点动作调 action() 整页替换。加载/失败/重试/自动停用都有明示，
 * 不摆点了没反应的假按钮（未声明 action 能力时点按给出说明）。
 */
@Composable
fun PluginPageContent(
    pluginId: String,
    slot: String,
    fallbackTitle: String,
    modifier: Modifier = Modifier,
    // 优化36 宿主底栏接线：动作清单上报宿主渲染页签；homeSignal 递增
    // 重开 open()；actionSignal（动作 id to 计数）触发同一动作链路。
    onActionsChanged: (List<PluginPageAction>) -> Unit = {},
    homeSignal: Int = 0,
    actionSignal: Pair<String, Int>? = null,
    // 扩展点上下文（详情条目/播放状态/货架与搜索条目），open/action 同带。
    contextJson: String = "",
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember(context) { PluginStore(context) }
    var page by remember(pluginId, slot) { mutableStateOf<PluginPage?>(null) }
    var error by remember(pluginId, slot) { mutableStateOf("") }
    var note by remember(pluginId, slot) { mutableStateOf("") }
    var busy by remember(pluginId, slot) { mutableStateOf(true) }
    var reloadTick by remember(pluginId, slot) { mutableIntStateOf(0) }
    var autoDisabled by remember(pluginId, slot) { mutableStateOf(false) }

    suspend fun call(capability: String, argsJson: String): PluginPage =
        PluginPageRules.parse(
            callPluginCapability(store, pluginId, capability, argsJson,
                onAutoDisable = { autoDisabled = true }),
            fallbackTitle)

    // 即时增删：插件在别处被停用/卸载时，已打开的插件页当场失效明示。
    val registryVersion by PluginRegistry.version.collectAsState()
    LaunchedEffect(registryVersion) {
        if (registryVersion == 0L) return@LaunchedEffect
        val current = withContext(Dispatchers.IO) { store.get(pluginId) }
        if (current == null || !current.enabled) {
            page = null; busy = false
            error = if (current == null) "插件已被卸载。" else "插件已停用，在插件中心重新启用后可用。"
        }
    }
    // 宿主底栏页签与当前页动作同步（动作变化后页签随之增减）。
    LaunchedEffect(page?.actions) { onActionsChanged(page?.actions.orEmpty()) }
    LaunchedEffect(homeSignal) { if (homeSignal > 0) reloadTick++ }

    fun runAction(action: PluginPageAction) {
        val plugin = store.get(pluginId)
        if (plugin == null || "action" !in plugin.manifest.capabilities) {
            note = "该插件未声明 action 能力，这个动作没有可执行的处理。"
        } else if (!busy) {
            busy = true; note = ""; error = ""
            scope.launch {
                try {
                    page = call("action",
                        PluginPageRules.actionArgs(slot, action.id, contextJson))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = dev.yingzhou.app.diagnostics.HumanError.sanitize(
                        e.message, "插件动作执行失败")
                } finally {
                    busy = false
                }
            }
        }
    }
    LaunchedEffect(actionSignal) {
        val signal = actionSignal ?: return@LaunchedEffect
        page?.actions?.firstOrNull { it.id == signal.first }
            ?.let { runAction(it) }
            ?: run { note = "这个动作已不在当前页面，底栏页签已同步刷新。" }
    }

    // 条目点按（组件 list/grid/chips 与顶层 items）：回传 action+item，
    // 插件据此跳详情/播放（宿主 API），未声明 action 能力明示不假点。
    fun runItemAction(item: PluginPageItem) {
        if (item.actionId.isBlank()) return
        val plugin = store.get(pluginId)
        if (plugin == null || "action" !in plugin.manifest.capabilities) {
            note = "该插件未声明 action 能力，这个条目没有可执行的处理。"
        } else if (!busy) {
            busy = true; note = ""; error = ""
            scope.launch {
                try {
                    page = call("action", PluginPageRules.itemActionArgs(
                        slot, item.actionId, item.id.ifBlank { item.title },
                        contextJson))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = dev.yingzhou.app.diagnostics.HumanError.sanitize(
                        e.message, "插件动作执行失败")
                } finally {
                    busy = false
                }
            }
        }
    }

    LaunchedEffect(pluginId, slot, reloadTick) {
        busy = true; error = ""
        try {
            page = call("open", PluginPageRules.openArgs(slot, contextJson))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = dev.yingzhou.app.diagnostics.HumanError.sanitize(
                e.message, "插件页面打开失败")
        } finally {
            busy = false
        }
    }

    val c = MaterialTheme.colorScheme
    Column(modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (busy && page == null) Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CircularProgressIndicator(Modifier.size(22.dp))
            Text("正在打开插件页面…", style = MaterialTheme.typography.bodyMedium,
                color = c.onSurfaceVariant)
        }
        if (error.isNotBlank()) {
            Text(error, style = MaterialTheme.typography.bodyMedium, color = c.error)
            if (autoDisabled) Text("该插件连续失败已自动停用，可在设置「插件」里重新启用。",
                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            YzTonalButton("重试", onClick = { reloadTick++ }, enabled = !busy)
        }
        page?.let { current ->
            if (current.title != fallbackTitle) Text(current.title,
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (current.body.isNotBlank()) Text(current.body,
                style = MaterialTheme.typography.bodyMedium, color = c.onSurface)
            if (current.isEmpty) Text("插件没有返回可显示的内容。",
                style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            // 组件优先：声明 components 的新插件按组件渲染（顶层 items
            // 作旧宿主降级数据不重复画）；无组件走原 items 口径不变。
            if (current.components.isNotEmpty()) {
                current.components.forEach { component ->
                    PluginComponentView(component, enabled = !busy,
                        onAction = ::runAction, onItem = ::runItemAction)
                }
            } else {
                current.items.forEach { item ->
                    PluginPageItemRow(item, enabled = !busy,
                        onItem = ::runItemAction)
                }
            }
            if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.bodySmall,
                color = c.primary)
            current.actions.forEach { action ->
                val onClick: () -> Unit = { runAction(action) }
                if (action.primary) YzPrimaryButton(action.label, onClick,
                    Modifier.fillMaxWidth(), enabled = !busy)
                else YzTonalButton(action.label, onClick,
                    Modifier.fillMaxWidth(), enabled = !busy)
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(12.dp))
    }
}

// ---- 页面描述组件渲染（宿主 API v2 page.components）----
// 插件声明结构、宿主原生排版，与主界面同一玻璃描边语言；条目带
// actionId 才可点（回传 item），无动作不摆假点按。

@Composable
private fun PluginPageItemRow(item: PluginPageItem, enabled: Boolean,
                              onItem: (PluginPageItem) -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(YzShape.prowControl)
        .background(c.surfaceContainerLow.copy(alpha = .72f))
        .border(1.dp, c.outlineVariant.copy(alpha = .35f), YzShape.prowControl)
        .then(if (item.actionId.isNotBlank())
            Modifier.clickable(role = Role.Button, enabled = enabled) { onItem(item) }
        else Modifier)
        .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (item.image.isNotBlank()) AsyncImage(
            model = item.image, contentDescription = null,
            modifier = Modifier.width(44.dp).aspectRatio(3f / 4f)
                .clip(YzShape.prowBadge),
            contentScale = ContentScale.Crop)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.title, style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            if (item.subtitle.isNotBlank()) Text(item.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = c.onSurfaceVariant, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
        }
        if (item.badge.isNotBlank()) Box(
            Modifier.clip(YzShape.prowBadge).background(c.primaryContainer)
                .padding(horizontal = 8.dp, vertical = 3.dp)) {
            Text(item.badge, style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold, color = c.onPrimaryContainer)
        }
        if (item.actionId.isNotBlank()) Icon(appGlyph("chevron"), null,
            Modifier.size(18.dp), tint = c.outline)
    }
}

@Composable
private fun PluginComponentView(component: PluginPageComponent, enabled: Boolean,
                                onAction: (PluginPageAction) -> Unit,
                                onItem: (PluginPageItem) -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (component.type) {
            "hero" -> Box(Modifier.fillMaxWidth().clip(YzShape.prowControl)
                .background(c.surfaceContainerLow.copy(alpha = .72f))
                .border(1.dp, c.outlineVariant.copy(alpha = .35f),
                    YzShape.prowControl)) {
                if (component.image.isNotBlank()) AsyncImage(
                    model = component.image, contentDescription = null,
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                    contentScale = ContentScale.Crop)
                Column(Modifier.align(Alignment.BottomStart)
                    .background(c.surface.copy(alpha = .82f))
                    .fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (component.title.isNotBlank()) Text(component.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold)
                    if (component.body.isNotBlank()) Text(component.body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.onSurfaceVariant)
                }
            }
            "section" -> {
                if (component.title.isNotBlank()) Text(component.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold)
                if (component.body.isNotBlank()) Text(component.body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.onSurface)
            }
            "notice" -> {
                val toneColor = when (component.tone) {
                    "success" -> c.tertiary; "warn" -> c.secondary
                    "error" -> c.error; else -> c.primary
                }
                Row(Modifier.fillMaxWidth().clip(YzShape.prowControl)
                    .background(toneColor.copy(alpha = .10f))
                    .border(1.dp, toneColor.copy(alpha = .45f),
                        YzShape.prowControl)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Spacer(Modifier.width(3.dp).heightIn(min = 20.dp)
                        .clip(RoundedCornerShape(2.dp)).background(toneColor))
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (component.title.isNotBlank()) Text(component.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold)
                        if (component.body.isNotBlank()) Text(component.body,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.onSurfaceVariant)
                    }
                }
            }
            "stats" -> component.items.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { item ->
                        Column(Modifier.weight(1f).clip(YzShape.prowControl)
                            .background(c.surfaceContainerLow.copy(alpha = .72f))
                            .border(1.dp, c.outlineVariant.copy(alpha = .35f),
                                YzShape.prowControl)
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(item.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            if (item.subtitle.isNotBlank()) Text(item.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = c.onSurfaceVariant, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            "chips" -> {
                if (component.title.isNotBlank()) Text(component.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold)
                component.items.chunked(4).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { item ->
                            Box(Modifier.clip(YzShape.prowBadge)
                                .background(c.surfaceContainerLow.copy(alpha = .72f))
                                .border(1.dp,
                                    c.outlineVariant.copy(alpha = .35f),
                                    YzShape.prowBadge)
                                .then(if (item.actionId.isNotBlank())
                                    Modifier.clickable(role = Role.Button,
                                        enabled = enabled) { onItem(item) }
                                else Modifier)
                                .padding(horizontal = 12.dp, vertical = 7.dp)) {
                                Text(item.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            "grid" -> {
                if (component.title.isNotBlank()) Text(component.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold)
                component.items.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { item ->
                            Column(Modifier.weight(1f)
                                .then(if (item.actionId.isNotBlank())
                                    Modifier.clickable(role = Role.Button,
                                        enabled = enabled) { onItem(item) }
                                else Modifier),
                                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (item.image.isNotBlank()) AsyncImage(
                                    model = item.image, contentDescription = null,
                                    modifier = Modifier.fillMaxWidth()
                                        .aspectRatio(3f / 4f)
                                        .clip(YzShape.prowControl),
                                    contentScale = ContentScale.Crop)
                                else Box(Modifier.fillMaxWidth()
                                    .aspectRatio(3f / 4f).clip(YzShape.prowControl)
                                    .background(c.primaryContainer),
                                    contentAlignment = Alignment.Center) {
                                    Text(item.title.take(2),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = c.onPrimaryContainer)
                                }
                                Text(item.title,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold, maxLines = 2,
                                    overflow = TextOverflow.Ellipsis)
                                if (item.subtitle.isNotBlank()) Text(item.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = c.onSurfaceVariant, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis)
                            }
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            "divider" -> Spacer(Modifier.fillMaxWidth().height(1.dp)
                .background(c.outlineVariant.copy(alpha = .35f)))
            else -> { // list
                if (component.title.isNotBlank()) Text(component.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold)
                if (component.body.isNotBlank()) Text(component.body,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.onSurfaceVariant)
                component.items.forEach { item ->
                    PluginPageItemRow(item, enabled, onItem)
                }
            }
        }
        component.actions.forEach { action ->
            if (action.primary) YzPrimaryButton(action.label,
                { onAction(action) }, Modifier.fillMaxWidth(), enabled = enabled)
            else YzTonalButton(action.label, { onAction(action) },
                Modifier.fillMaxWidth(), enabled = enabled)
        }
    }
}
