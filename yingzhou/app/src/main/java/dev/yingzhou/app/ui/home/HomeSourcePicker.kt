package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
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
        // 与站源/接口选择同一弹层语言（优化53路B）：页头层级、卡面、
        // 选中描边+实心对勾徽标、横屏多列+最大宽，不再自绘灰卡。
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = dev.yingzhou.app.ui.medialist.InnerPageRules.SHEET_MAX_WIDTH_DP.dp)
                .fillMaxWidth().fillMaxHeight(.85f)
                .navigationBarsPadding().imePadding()
                .padding(horizontal = 16.dp),
        ) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically) {
                dev.yingzhou.app.ui.YzWakeMark(height = 20.dp)
                Spacer(Modifier.width(10.dp))
                Text("选择数据源", Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
                    fontWeight = FontWeight.Bold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                IconButton(onClick = { grid = !grid }, modifier = Modifier.size(48.dp)) {
                    SvgIcon(if (grid) "list" else "grid",
                        if (grid) "切换为列表" else "切换为网格")
                }
                TextButton(onClick = onManage,
                    modifier = Modifier.heightIn(min = 48.dp)) { Text("导入 / 管理") }
                dev.yingzhou.app.ui.YzIconButton("close", "关闭", onDismiss)
            }
            Text("接口站点与 Python 文件统一切换 · 共 ${visible.size} 个源",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 10.dp),
                singleLine = true, placeholder = { Text("搜索源名称或订阅") },
                leadingIcon = { SvgIcon("search", null) },
                trailingIcon = if (query.isNotEmpty()) ({ IconButton(
                    onClick = { query = "" }, modifier = Modifier.size(48.dp)) {
                    SvgIcon("close", "清空搜索") } }) else null,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                shape = dev.yingzhou.app.ui.YzShape.prowControl)
            val groupNames = remember(choices) { listOf("全部") + choices.map { it.group }.distinct() }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(groupNames, key = { it }) { name ->
                    dev.yingzhou.app.ui.YzChip(
                        dev.yingzhou.app.ui.medialist.InnerPageRules
                            .selectedLabel(name, group == name),
                        selected = group == name, onClick = { group = name })
                }
            }
            Spacer(Modifier.height(10.dp))
            if (!loaded) Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text("正在读取数据源…", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (loaded && visible.isEmpty()) {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(if (choices.isEmpty()) "还没有数据源" else "没有匹配的数据源",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold)
                    Text(
                        if (choices.isEmpty()) "添加接口链接或导入 .py 文件，即可在这里切换。"
                        else "换个关键词，或清空搜索与分组查看全部数据源。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (choices.isEmpty()) Button(
                        onClick = onManage,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text("添加数据源") }
                    else TextButton(
                        onClick = { query = ""; group = "全部" },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text("清空搜索与分组") }
                }
            }
            val gridColumns = if (grid) dev.yingzhou.app.ui.medialist.InnerPageRules
                .sheetColumns(LocalConfiguration.current.screenWidthDp) else 1
            LazyVerticalGrid(columns = GridCells.Fixed(gridColumns),
                modifier = Modifier.weight(1f), contentPadding = PaddingValues(bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(visible, key = { it.id }) { source ->
                    val selected = active == source.id
                    Surface(
                        Modifier.fillMaxWidth().heightIn(min = if (grid) 104.dp else 78.dp)
                            .semantics { contentDescription = source.title }
                            .selectable(selected = selected, role = Role.RadioButton) {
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
                            },
                        shape = SiteCardShape,
                        color = siteCardFill(selected),
                        border = siteCardBorder(selected),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(11.dp),
                        ) {
                            SiteAvatar(source.title, 44.dp)
                            Column(Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(source.title, maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold)
                                SiteMetaChips(
                                    listOf(
                                        if (selected) "✓ 当前使用" else "",
                                        source.group, source.kind, source.badge,
                                    ).filter { it.isNotBlank() }.distinct(),
                                    selected,
                                )
                            }
                            if (selected) ChosenBadge()
                        }
                    }
                }
            }
        }
        }
    }
}
