package dev.yingzhou.app.ui.settings

import dev.yingzhou.app.ui.yzOutlinedTextFieldColors

import dev.yingzhou.app.ui.YzShape

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.yingzhou.app.AppGraph

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    vm: SettingsViewModel = viewModel(),
    isRoot: Boolean = false,
    onSelectSites: ((String) -> Unit)? = null,
    onLocalManage: (() -> Unit)? = null,
    customSourceCount: Int? = null,
    initialSubscriptionUrl: String? = null,
) {
    LaunchedEffect(initialSubscriptionUrl) {
        initialSubscriptionUrl?.takeIf { it.isNotBlank() }?.let { vm.subscriptionUrl.value = it }
    }
    if (isRoot || !initialSubscriptionUrl.isNullOrBlank()) {
        InterfaceManagementScreen(vm = vm, onSelectSites = onSelectSites,
            onLocalManage = onLocalManage, customSourceCount = customSourceCount,
            initialSubscriptionUrl = initialSubscriptionUrl, onBack = onBack)
        return
    }
    val context = LocalContext.current
    val cmsUrl by vm.cmsUrl.collectAsState()
    val extend by vm.extend.collectAsState()
    val sources by vm.sources.collectAsState()
    val activePath by vm.activePath.collectAsState()
    val message by vm.message.collectAsState()
    val pythonStatus by vm.pythonStatus.collectAsState()
    val busy by vm.busy.collectAsState()
    val interfaceState by vm.subscriptionState.collectAsState()
    var showSites by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var deletingSource by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf<Pair<String, String>?>(null) }
    val snackbar = remember { SnackbarHostState() }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            } catch (_: Exception) {
                // 不是所有 provider 都支持持久授权；失败不影响本次读取
            }
            vm.importFromUri(context, uri)
        }
    }

    LaunchedEffect(Unit) { vm.refreshSources() }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it.text)
            vm.clearMessage()
        }
    }

    Scaffold(
        // 顶部只垫一次：页头/TopAppBar 自带状态栏安全区，Scaffold 不再叠一层空区（哥哥 2026-12-26）。
        contentWindowInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom),
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        topBar = {
            SettingsSubPageHeader(
                title = if (isRoot) "源" else "本地源与接口",
                subtitle = "本地 Python / CMS · ${sources.size} 个源文件",
                onBack = if (isRoot) null else onBack)
        },
        snackbarHost = { dev.yingzhou.app.ui.YzSnackbarHost(snackbar) },
    ) { padding ->
        SettingsInnerPageFrame(Modifier.padding(padding)) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = dev.yingzhou.app.ui.YzSpace.page, end = dev.yingzhou.app.ui.YzSpace.page, top = 14.dp, bottom = 24.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
            verticalArrangement = Arrangement.spacedBy(SettingsVisualRules.SECTION_GAP_DP.dp),
        ) {
            item {
                SectionCard(title = "接口与站点") {
                    val selected = interfaceState.configs.firstOrNull { it.id == interfaceState.selectedConfigId }
                    Text(selected?.let { "${it.label} · ${it.sites.size} 个站点" } ?: "当前使用本地 Python / CMS")
                    TextButton(onClick = { showSites = "manage" }) { Text("管理接口") }
                    selected?.let { c ->
                        TextButton(onClick = { onSelectSites?.invoke(c.id) ?: run { showSites = c.id } }) { Text("选择站点") }
                    }
                }
            }
            item {
                SectionCard(title = "CMS 接口地址") {
                    Text(
                        "填写 MacCMS v10 风格的 provide/vod 接口，例如 https://站点/api.php/provide/vod",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = cmsUrl,
                        onValueChange = vm::onCmsUrlChange,
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("https://…/api.php/provide/vod") },
                        shape = YzShape.prowControl, colors = yzOutlinedTextFieldColors())
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = vm::saveCmsUrl) { Text("保存") }
                        OutlinedButton(onClick = {
                            vm.onCmsUrlChange("")
                            vm.saveCmsUrl()
                        }) { Text("清空") }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "说明：设置了 Python 源时优先使用 Python 源；两者都为空则首页提示去配置。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                SectionCard(title = "Python 源（.py）") {
                    Text(
                        "支持 TVBox/CatVod 契约的 Python 源：homeContent / homeVideoContent / " +
                            "categoryContent / detailContent / searchContent / playerContent。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                onLocalManage?.invoke() ?: picker.launch(arrayOf("text/x-python", "text/plain", "*/*"))
                            },
                            enabled = !busy,
                        ) { Text("导入 .py 文件") }
                        OutlinedButton(onClick = vm::checkPython, enabled = !busy) {
                            Text("检查 Python")
                        }
                        if (busy) {
                            CircularProgressIndicator(Modifier.height(20.dp).padding(start = 4.dp))
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Python 状态：$pythonStatus",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = extend,
                        onValueChange = vm::onExtendChange,
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("源参数 extend（可空）") },
                        shape = YzShape.prowControl, colors = yzOutlinedTextFieldColors())
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = vm::saveExtend) { Text("保存 extend") }
                        if (activePath.isNotBlank()) {
                            TextButton(onClick = vm::clearActiveSource) { Text("停用当前源") }
                        }
                    }
                }
            }

            item {
                Text("私有目录中的源", style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold)
                Text(
                    "保存在本机应用私有目录，不对外显示路径",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (sources.isEmpty()) {
                item {
                    Text(
                        "还没有导入任何 .py 源。点上面的「导入 .py 文件」选择示例源。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(sources, key = { it.path }) { src ->
                    SourceRow(
                        name = src.name,
                        path = src.path,
                        size = src.size,
                        active = src.path == activePath,
                        onUse = { onLocalManage?.invoke() ?: vm.useSource(src.path) },
                        onDelete = { onLocalManage?.invoke()
                            ?: run { deletingSource = src.path to src.name } },
                    )
                }
            }

            item {
                SectionCard(title = "首方离线自检") {
                    Text("内置映舟生成的8秒测试片，验证封面、分类分页、分区零值、原始选集 token、本机代理与字幕。", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { vm.installDemo(context) }, enabled = !busy) { Text("启用离线自检源") }
                }
            }

            item {
                SectionCard(title = "运行能力") {
                    Bullet("直链 HLS/MP4、分类筛选与分页、线路选集、收藏历史与续播。")
                    Bullet("动态本机媒体代理：localProxy/getProxyUrl、二进制封面、HLS 相对路径及 Range。")
                    Bullet("外部 SRT/VTT/ASS 字幕；字幕与媒体请求头跟随当前播放上下文。")
                    Bullet("本机服务端口：${AppGraph.pythonBridge.gatewayPort}。${AppGraph.pythonBridge.gatewayError.orEmpty()}")
                    Bullet("原生时间轴弹幕：B站 XML 与常见 JSON，支持暂停、seek 跟随及开关。")
                    Bullet("画中画、后台播放、失败自动换源与 m3u8 广告过滤在播放器设置中调整。")
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
        }
    }
    deletingSource?.let { (path, name) ->
        dev.yingzhou.app.ui.YzConfirmDialog(
            title = "删除这个源文件？",
            body = "将删除「${dev.yingzhou.app.data.FriendlySourceName.of(name)}」的本地文件" +
                (if (path == activePath) "，它正是当前使用的源，删除后需重新选择" else "") +
                "。删除后需重新导入。",
            confirmLabel = "确认删除", destructive = true,
            onConfirm = { deletingSource = null; vm.deleteSource(path) },
            onDismiss = { deletingSource = null })
    }
    when (val target = showSites) {
        "manage" -> androidx.compose.material3.AlertDialog(
            onDismissRequest = { showSites = null },
            title = { Text("接口管理") },
            text = { Text("请从底栏「接口」管理命名配置与本地 Python 文件。") },
            confirmButton = { TextButton(onClick = { showSites = null }) { Text("知道了") } },
        )
        null -> Unit
        else -> InterfaceSiteDialog(target, vm) { showSites = null }
    }

}

@Composable
private fun Bullet(text: String) {
    Row(Modifier.padding(vertical = 2.dp)) {
        Text("· ", style = MaterialTheme.typography.bodySmall)
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun SectionCard(title: String, content: @Composable () -> Unit) {
    dev.yingzhou.app.ui.appearance.ZoneGlassCard {
        Column(Modifier.padding(dev.yingzhou.app.ui.YzSpace.page)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
internal fun SourceRow(
    name: String,
    path: String,
    size: Long,
    active: Boolean,
    onUse: () -> Unit,
    onDelete: () -> Unit,
) {
    dev.yingzhou.app.ui.appearance.ZoneGlassCard {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    dev.yingzhou.app.data.FriendlySourceName.of(name),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (active) SettingsSelectedBadge()
                }
                Text(
                    "${size / 1024} KB",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!active) {
                TextButton(onClick = onUse) { Text("使用") }
            }
            IconButton(onClick = onDelete) {
                Icon(dev.yingzhou.app.ui.appGlyph("delete"), contentDescription = "删除")
            }
        }
        Spacer(Modifier.height(2.dp))
    }
}
