package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.LocalSourceStore
import dev.yingzhou.app.ui.SvgIcon
import dev.yingzhou.app.ui.appearance.pageAppearanceColor
import androidx.compose.foundation.selection.selectable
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
    PickerDialog("切换接口", onDismiss = { if (!busy) onDismiss() }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onManage, enabled = !busy) { Text("接口管理") }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(8.dp))
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            item {
                InterfaceRow(localState.groupName.ifBlank { "自定义站源" }, "${localState.entries.size} 个本地脚本 / HTTP 源",
                    repo.selectedConfigId() == "local", enabled = !busy) {
                    repo.selectConfig("local")
                    localState.entries.firstOrNull { it.id == localState.selectedId }?.let { local.activate(it.id) }
                    onSelected()
                }
            }
            items(state.configs, key = { it.id }) { config ->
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
        Text("点击当前接口会更新接口数据", style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 10.dp))
    }
}

@Composable
fun SitePicker(onDismiss: () -> Unit, onSelected: () -> Unit, onManage: () -> Unit,
    onContentsChanged: () -> Unit = {}) = SitePickerContent(onDismiss, onSelected, onManage, onContentsChanged)

@Composable
private fun InterfaceRow(title: String, note: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Surface(Modifier.fillMaxWidth().heightIn(min = 64.dp)
        .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = .10f)
            else pageAppearanceColor(true, MaterialTheme.colorScheme.surface)) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected, onClick = null, enabled = enabled)
            Column(Modifier.padding(start = 10.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun PickerDialog(title: String, onDismiss: () -> Unit,
    compact: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(if (compact) .94f else .92f).widthIn(max = 640.dp)
            .fillMaxHeight(if (compact) .84f else .78f),
            color = pageAppearanceColor(true, MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(12.dp), tonalElevation = 0.dp) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = if (compact) MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp)
                        else MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                        SvgIcon("close", "关闭", if (compact) Modifier.size(20.dp) else Modifier)
                    }
                }
                content()
            }
        }
    }
}
