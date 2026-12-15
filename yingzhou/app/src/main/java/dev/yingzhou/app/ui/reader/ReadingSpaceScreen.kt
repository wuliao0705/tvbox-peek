package dev.yingzhou.app.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.reader.ReaderUiPreferences
import dev.yingzhou.app.reader.ReadingMode
import dev.yingzhou.app.reader.bookshelf.ReadingShelfStore
import dev.yingzhou.app.reader.legado.account.ReadingAccountStore
import dev.yingzhou.app.reader.legado.account.ReadingActions
import dev.yingzhou.app.ui.appearance.pageAppearanceColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 我的阅读空间 (Archive login page): current source account state, reading
 * mode （快读 / 段评互动 / 神评共读）, shelf sync and session exit. Credentials
 * stay in the encrypted per-source store and are never shown.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReadingSpaceScreen(
    vm: ReadingHubViewModel,
    shelf: ReadingShelfStore,
    onExit: () -> Unit,
    onSources: () -> Unit,
    onDiscover: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val prefs = remember(context) { ReaderUiPreferences(context) }
    val scope = rememberCoroutineScope()
    val state by vm.state.collectAsState()
    val shelfState by shelf.state.collectAsState()
    val source = state.selected
    var mode by remember { mutableStateOf(prefs.readingMode) }
    var login by remember { mutableStateOf(false) }
    var sync by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var hasSession by remember(source?.id) { mutableStateOf<Boolean?>(null) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    suspend fun refreshSession() {
        val current = source ?: run { hasSession = null; return }
        hasSession = if (current.snapshot.kind == "LEGADO") {
            runCatching { withContext(Dispatchers.IO) {
                ReadingAccountStore.hasSession(current.id) || ReadingAccountStore.hasLoginInfo(current.id)
            } }.getOrNull()
        } else null
    }
    LaunchedEffect(source?.id, login) { if (!login) refreshSession() }

    if (login && source?.snapshot?.kind == "LEGADO") {
        ReadingLoginDialog(source.id, source.name) { login = false }
    }
    if (sync) ReadingSyncDialog { sync = false }
    if (confirmClear && source != null) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("退出当前书源登录") },
        text = { Text("将清除「${source.name}」保存在本机的登录会话与凭据，书架不受影响。") },
        confirmButton = {
            TextButton(onClick = {
                confirmClear = false
                scope.launch {
                    busy = true
                    try {
                        withContext(Dispatchers.IO) {
                            ReadingAccountStore.clearSession(source.id)
                            ReadingAccountStore.invalidate(source.id)
                        }
                        ReadingActions.changed(source.id)
                        message = "已退出「${source.name}」登录"
                        refreshSession()
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { message = "退出未完成，会话保留，请重试" }
                    finally { busy = false }
                }
            }) { Text("退出登录", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton({ confirmClear = false }) { Text("取消") } },
    )

    Scaffold(containerColor = Color.Transparent, topBar = {
        TopAppBar(colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            title = { Text("我的阅读空间") },
            actions = {
                IconButton(onClick = onDiscover) {
                    Icon(dev.yingzhou.app.ui.appGlyph("search"), "去发现找书")
                }
            })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)
            .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // Account card
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(pageAppearanceColor(true, MaterialTheme.colorScheme.surface.copy(alpha = .82f)))
                .padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primaryContainer) {
                        Icon(dev.yingzhou.app.ui.appGlyph("user"), null,
                            Modifier.padding(10.dp).size(26.dp),
                            tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(source?.name ?: "未选择书源", style = MaterialTheme.typography.titleMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(when {
                            source == null -> "先到书源页选择一个书源"
                            source.snapshot.kind != "LEGADO" -> "该源类型不使用账号登录"
                            !state.hasLogin -> "该书源未声明登录入口"
                            hasSession == true -> "已登录 · 会话保存在本机加密仓"
                            hasSession == false -> "未登录 · 登录后可看会员章节与同步进度"
                            else -> "登录状态未确认"
                        }, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { login = true },
                        enabled = source?.snapshot?.kind == "LEGADO" && state.hasLogin && !busy,
                        modifier = Modifier.weight(1f)) {
                        Text(if (hasSession == true) "账号与设置" else "登录")
                    }
                    OutlinedButton(onClick = { confirmClear = true },
                        enabled = hasSession == true && !busy, modifier = Modifier.weight(1f)) {
                        Text("退出登录")
                    }
                }
            }

            // Reading mode
            Text("阅读模式", style = MaterialTheme.typography.titleMedium)
            ReadingMode.entries.forEach { entry ->
                val selected = entry == mode
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(pageAppearanceColor(true,
                        if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = .7f)
                        else MaterialTheme.colorScheme.surface.copy(alpha = .82f)))
                    .selectable(selected, role = Role.RadioButton) {
                        mode = entry; prefs.readingMode = entry
                    }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(entry.label, style = MaterialTheme.typography.bodyLarge)
                        Text(entry.hint, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    RadioButton(selected, onClick = null)
                }
            }

            // Shelf + sync
            Text("书架与同步", style = MaterialTheme.typography.titleMedium)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(pageAppearanceColor(true, MaterialTheme.colorScheme.surface.copy(alpha = .82f)))
                .padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("书架共 ${shelfState.books.size} 本 · 已启用书源 ${state.sources.size} 个",
                    style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { sync = true }, modifier = Modifier.weight(1f)) {
                        Icon(dev.yingzhou.app.ui.appGlyph("cloud-sync"), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp)); Text("同步书架")
                    }
                    OutlinedButton(onClick = onSources, modifier = Modifier.weight(1f)) {
                        Text("书源管理")
                    }
                }
            }

            OutlinedButton(onClick = onExit, modifier = Modifier.fillMaxWidth()) {
                Icon(dev.yingzhou.app.ui.appGlyph("arrow"), null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp)); Text("返回主页（退出阅读）")
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
