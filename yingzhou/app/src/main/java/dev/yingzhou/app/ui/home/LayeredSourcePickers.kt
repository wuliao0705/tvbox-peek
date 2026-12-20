package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.launch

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
        LazyColumn(Modifier.heightIn(max = listMaxHeightDp.dp).selectableGroup(),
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
            items(state.configsByRecentUse(), key = { it.id }) { config ->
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
                    color = if (selected) colors.primary else colors.onSurface,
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
        val sizeModifier = if (adaptiveHeight)
            Modifier.widthIn(max = 640.dp).fillMaxWidth(.94f).heightIn(max = 720.dp)
        else Modifier.widthIn(max = 640.dp).fillMaxWidth(if (compact) .94f else .92f)
            .fillMaxHeight(if (compact) .84f else .78f)
        Surface(sizeModifier,
            color = pageAppearanceColor(true, MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(if (compact) 18.dp else 12.dp), tonalElevation = 0.dp) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = if (compact) MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp)
                        else MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                        SvgIcon("close", "关闭", Modifier.size(20.dp))
                    }
                }
                content()
            }
        }
    }
}
