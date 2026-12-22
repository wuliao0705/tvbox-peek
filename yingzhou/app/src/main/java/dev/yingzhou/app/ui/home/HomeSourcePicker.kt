package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.ui.SvgIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class SourceChoice(val id: String, val title: String, val group: String, val kind: String,
    val badge: String = "")

/** One picker for subscription sites, imported Python files and saved CMS API. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeSourcePicker(onDismiss: () -> Unit, onSelected: () -> Unit, onManage: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var group by remember { mutableStateOf("全部") }
    var grid by remember { mutableStateOf(true) }
    var choices by remember { mutableStateOf(emptyList<SourceChoice>()) }
    var loaded by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val settings = AppGraph.settings
    val subscriptions = AppGraph.content.subscriptions
    val active = settings.activeSubscriptionSiteId.ifBlank {
        if (settings.activeSourcePath.isNotBlank()) "py:${settings.activeSourcePath}" else "cms:${settings.cmsApiUrl}"
    }
    LaunchedEffect(Unit) {
        choices = withContext(Dispatchers.IO) {
            val sites = subscriptions.all().flatMap { c -> c.sites.map {
                SourceChoice(it.id, it.name, c.label, it.kind.name,
                    dev.yingzhou.app.player.PlaybackChainRules.siteBadge(it.kind.name, it.needsPanConfig))
            } }
            val py = AppGraph.sourcesDir.listFiles()?.filter { it.isFile && it.extension.equals("py", true) }
                ?.sortedBy { it.name }?.map { SourceChoice("py:${it.absolutePath}", it.nameWithoutExtension, "本地 Python", "Python") }.orEmpty()
            val cms = settings.cmsApiUrl.takeIf { it.isNotBlank() }?.let {
                listOf(SourceChoice("cms:$it", "已保存的 CMS 接口", "接口", "CMS"))
            }.orEmpty()
            sites + py + cms
        }
        loaded = true
    }
    val visible = remember(choices, group, query) {
        choices.filter { (group == "全部" || it.group == group) &&
            (query.isBlank() || it.title.contains(query, true) || it.group.contains(query, true)) }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, shape = dev.yingzhou.app.ui.YzShape.prowSheet,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.85f).padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("选择数据源", style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, modifier = Modifier.weight(1f))
                IconButton(onClick = { grid = !grid }) { SvgIcon(if (grid) "list" else "grid", "切换列表布局") }
                TextButton(onClick = onManage) { Text("导入 / 管理") }
            }
            Text("接口站点与 Python 文件统一切换", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 10.dp),
                singleLine = true, placeholder = { Text("搜索源名称或订阅") },
                leadingIcon = { SvgIcon("search", null) },
                trailingIcon = if (query.isNotEmpty()) ({ IconButton(onClick = { query = "" }) {
                    SvgIcon("close", "清空搜索") } }) else null,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                shape = RoundedCornerShape(12.dp))
            val groupNames = remember(choices) { listOf("全部") + choices.map { it.group }.distinct() }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(groupNames, key = { it }) { name ->
                    dev.yingzhou.app.ui.YzChip(name, selected = group == name, onClick = { group = name })
                }
            }
            Text("${visible.size} 个源", style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(vertical = 8.dp))
            if (!loaded) CircularProgressIndicator()
            if (loaded && visible.isEmpty()) {
                Text(if (choices.isEmpty()) "添加接口链接或导入 .py 文件，即可在这里切换。" else "没有匹配的数据源。",
                    modifier = Modifier.padding(vertical = 24.dp))
                if (choices.isEmpty()) Button(onClick = onManage) { Text("添加数据源") }
            }
            LazyVerticalGrid(columns = GridCells.Fixed(if (grid) 2 else 1),
                modifier = Modifier.weight(1f), contentPadding = PaddingValues(bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(visible, key = { it.id }) { source ->
                    val selected = active == source.id
                    Card(modifier = Modifier.fillMaxWidth().heightIn(min = 82.dp).clickable {
                        when {
                            source.id.startsWith("sub:") -> subscriptions.select(source.id)
                            source.id.startsWith("py:") -> {
                                settings.activeSubscriptionSiteId = ""
                                settings.activeSourcePath = source.id.removePrefix("py:")
                            }
                            source.id.startsWith("cms:") -> {
                                settings.activeSubscriptionSiteId = ""
                                settings.activeSourcePath = ""
                                settings.cmsApiUrl = source.id.removePrefix("cms:")
                            }
                        }
                        onSelected()
                    }, shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = if (selected)
                            MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .4f))) {
                        Column(Modifier.padding(14.dp)) {
                            Text(source.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold
                                    else androidx.compose.ui.text.font.FontWeight.Medium)
                            Spacer(Modifier.height(6.dp))
                            Text(listOf(if (selected) "当前使用" else source.kind, source.badge)
                                    .filter { it.isNotBlank() }.joinToString(" · "),
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
