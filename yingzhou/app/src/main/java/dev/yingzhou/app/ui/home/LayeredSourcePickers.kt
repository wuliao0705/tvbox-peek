package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.LocalSourceStore
import dev.yingzhou.app.subscription.configsByRecentUse
import dev.yingzhou.app.ui.SvgIcon
import dev.yingzhou.app.ui.appearance.pageAppearanceColor
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.launch

/** 切换接口弹层三态（纯函数便于单测）：未加载不冒充「没有接口」。 */
internal enum class InterfacePickerState { LOADING, EMPTY, READY }

internal fun interfacePickerState(loaded: Boolean, configCount: Int): InterfacePickerState =
    when {
        !loaded -> InterfacePickerState.LOADING
        configCount == 0 -> InterfacePickerState.EMPTY
        else -> InterfacePickerState.READY
    }

@Composable
fun InterfacePicker(onDismiss: () -> Unit, onSelected: () -> Unit, onManage: () -> Unit) {
    val repo = AppGraph.content.subscriptions
    val state by repo.state.collectAsState()
    val local = LocalSourceStore.get(LocalContext.current)
    val localState by local.state.collectAsState()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { repo.awaitLoaded(); local.awaitLoaded() }
    // 与切换站源同一套弹层规范（04 补充）：compact 圆角/标题 + 高度随内容收缩。
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    val listMaxHeightDp = minOf(460, (screenHeightDp * 0.52f).toInt().coerceAtLeast(120))
    val busyEscape = dev.yingzhou.app.ui.rememberBusyEscape(busy)
    PickerDialog("切换接口", onDismiss = { if (!busy || busyEscape) onDismiss() },
        compact = true, adaptiveHeight = true) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("按最近使用排序 · 点击当前接口会更新接口数据", Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = onManage, enabled = !busy) { Text("接口管理") }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (busyEscape) dev.yingzhou.app.ui.BusyEscapeHint(Modifier.padding(vertical = 6.dp))
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(8.dp))
        // 接口/本地源未加载完只显示加载行（旧版直接摆「自定义站源 0 个」，
        // 看着像接口全丢了）；已加载且无导入接口明说去哪导入。
        val configs = state.configsByRecentUse()
        val pickerState = interfacePickerState(
            state.loaded && localState.loaded, configs.size)
        if (pickerState == InterfacePickerState.LOADING) {
            dev.yingzhou.app.ui.appearance.ZoneLoadingRow("正在加载接口…")
        } else LazyColumn(Modifier.heightIn(max = listMaxHeightDp.dp).selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 4.dp)) {
            item {
                InterfaceRow(localState.groupName.ifBlank { "自定义站源" }, "${localState.entries.size} 个本地脚本 / HTTP 源",
                    repo.selectedConfigId() == "local", enabled = !busy) {
                    repo.selectConfig("local")
                    localState.entries.firstOrNull { it.id == localState.selectedId }?.let { local.activate(it.id) }
                    onSelected()
                }
            }
            if (pickerState == InterfacePickerState.EMPTY) item {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("还没有导入接口",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold)
                    Text("点上方「接口管理」导入接口链接后，接口与站点会出现在这里；" +
                        "本地脚本可先用上方「自定义站源」。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(configs, key = { it.id }) { config ->
                InterfaceRow(config.label, "${config.sites.size} 个站点", repo.selectedConfigId() == config.id, enabled = !busy) {
                    scope.launch {
                        busy = true; error = ""
                        try {
                            if (repo.selectedConfigId() == config.id) repo.update(config.id)
                            repo.selectConfig(config.id)
                            onSelected()
                        } catch (_: Exception) { error = "接口刷新失败，旧配置和当前站点已保留" }
                        finally { busy = false }
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
fun SitePicker(onDismiss: () -> Unit, onSelected: () -> Unit, onManage: () -> Unit,
    onContentsChanged: () -> Unit = {}) = SitePickerContent(onDismiss, onSelected, onManage, onContentsChanged)

/** 接口行与站源卡同一套卡片语言（03/04）：每项有框、选中描边加粗+对勾徽标。 */
@Composable
private fun InterfaceRow(title: String, note: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth().heightIn(min = 72.dp)
        .alpha(if (enabled) 1f else .55f)
        .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
        shape = SiteCardShape,
        color = siteCardFill(selected),
        border = siteCardBorder(selected)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            SiteAvatar(title, 44.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                SiteMetaChips(listOf(note), selected)
            }
            if (selected) ChosenBadge()
        }
    }
}

@Composable
internal fun PickerDialog(title: String, onDismiss: () -> Unit,
    compact: Boolean = false, adaptiveHeight: Boolean = false,
    content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // adaptiveHeight：高度随内容收缩（设上限），内容少时不留大片空白（优化清单 03）；
        // 默认保持原固定高度，其他选择器不受影响。
        // 横屏/宽屏弹层放宽到内页最大宽（站源网格随之多列），
        // 高度上限随屏高收紧，横屏矮屏不溢出。
        val config = LocalConfiguration.current
        val dialogMaxWidth = if (config.screenWidthDp >= 600)
            dev.yingzhou.app.ui.medialist.InnerPageRules.SHEET_MAX_WIDTH_DP.dp else 640.dp
        val dialogMaxHeight = minOf(720, (config.screenHeightDp * 0.92f).toInt().coerceAtLeast(240)).dp
        val sizeModifier = if (adaptiveHeight)
            Modifier.widthIn(max = dialogMaxWidth).fillMaxWidth(.94f).heightIn(max = dialogMaxHeight)
        else Modifier.widthIn(max = dialogMaxWidth).fillMaxWidth(if (compact) .94f else .92f)
            .fillMaxHeight(if (compact) .84f else .78f)
        Surface(sizeModifier,
            color = pageAppearanceColor(true, MaterialTheme.colorScheme.surface),
            shape = dev.yingzhou.app.ui.YzShape.prowSheet, tonalElevation = 0.dp,
            border = androidx.compose.foundation.BorderStroke(1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f))) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    dev.yingzhou.app.ui.YzWakeMark(height = 20.dp)
                    Text(title, style = if (compact) MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp)
                        else MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                            .semantics { heading() },
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    dev.yingzhou.app.ui.YzIconButton("close", "关闭", onDismiss)
                }
                content()
            }
        }
    }
}
