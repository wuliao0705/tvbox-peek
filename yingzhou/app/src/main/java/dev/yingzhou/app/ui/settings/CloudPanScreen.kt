package dev.yingzhou.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.cloudpan.CloudPanConfigImport
import dev.yingzhou.app.cloudpan.CloudPanCredentialCheck
import dev.yingzhou.app.cloudpan.CloudPanLoginMetaStore
import dev.yingzhou.app.cloudpan.CloudPanLoginMethod
import dev.yingzhou.app.cloudpan.CloudPanLoginSpec
import dev.yingzhou.app.cloudpan.CloudPanLoginSpecs
import dev.yingzhou.app.cloudpan.CloudPanLoginState
import dev.yingzhou.app.cloudpan.CloudPanLoginStatus
import dev.yingzhou.app.cloudpan.CloudPanLoginTester
import dev.yingzhou.app.cloudpan.CloudPanProvider
import dev.yingzhou.app.cloudpan.CloudPanStore
import dev.yingzhou.app.cloudpan.CloudPanWebLoginSpecs
import dev.yingzhou.app.ui.SvgIcon
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 网盘一键登录区：十家网盘 + AList/WebDAV 登录卡片。
 * 每家显示登录状态，可 App 内 WebView 登录自动捕获凭据（不跳外部）、
 * 粘贴凭据兜底、测试、退出登录；
 * 凭据加密存本机不回显，登录后自动分发给需要该网盘的源。
 * 一键导入 JSON 保留为批量配置入口。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudPanScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { CloudPanStore(context) }
    val meta = remember { CloudPanLoginMetaStore(context) }
    var states by remember { mutableStateOf(meta.states(store)) }
    var importText by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }
    var loginTarget by remember { mutableStateOf<CloudPanLoginSpec?>(null) }
    var testing by remember { mutableStateOf<CloudPanProvider?>(null) }
    var testingAll by remember { mutableStateOf(false) }
    var confirmingLogout by remember { mutableStateOf<CloudPanProvider?>(null) }
    val scope = rememberCoroutineScope()
    fun refresh() { states = meta.states(store) }
    fun logout(provider: CloudPanProvider) {
        store.clearProvider(provider); meta.clear(provider)
        // 同步过期该网盘在 WebView 里的 Cookie，否则下次打开登录页
        // 自动捕获会把旧登录态「复活」回凭据库，退出等于没退。
        runCatching {
            val jar = android.webkit.CookieManager.getInstance()
            val urls = (CloudPanWebLoginSpecs.of(provider)?.cookieUrls.orEmpty() +
                listOfNotNull(CloudPanLoginSpecs.of(provider)?.webUrl?.takeIf { it.isNotBlank() }))
                .distinct()
            urls.forEach { url ->
                jar.getCookie(url).orEmpty().split(';').forEach { part ->
                    val name = part.substringBefore('=').trim()
                    if (name.isNotBlank()) {
                        jar.setCookie(url, "$name=; Max-Age=0; Path=/")
                    }
                }
            }
            jar.flush()
        }
        result = "已退出${provider.label}，本机凭据与网页登录态已清除"; refresh()
    }
    val loggedIn = states.count { it.status != CloudPanLoginStatus.NOT_LOGGED_IN }
    val dueCount = states.count { it.testDue(System.currentTimeMillis()) }

    fun testOne(provider: CloudPanProvider) {
        if (testing != null || testingAll) return
        testing = provider
        scope.launch {
            val r = CloudPanLoginTester.test(provider, store)
            meta.record(provider, r.ok, r.message)
            testing = null
            result = "${provider.label}：${r.message}"
            refresh()
        }
    }

    Scaffold(
        // 顶部只垫一次：页头/TopAppBar 自带状态栏安全区，Scaffold 不再叠一层空区（哥哥 2026-12-26）。
        contentWindowInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom),containerColor = Color.Transparent,
        topBar = {
            SettingsSubPageHeader("网盘一键登录",
                "已登录 $loggedIn / ${states.size} 家 · 凭据加密存本机、不回显", onBack)
        }) { padding ->
        SettingsInnerPageFrame(Modifier.padding(padding)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page).padding(top = 14.dp,
                bottom = 24.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
            verticalArrangement = Arrangement.spacedBy(SettingsVisualRules.SECTION_GAP_DP.dp)) {
            // 概览卡
            Surface(color = dev.yingzhou.app.ui.appearance.pageAppearanceColor(dense = true,
                    surface = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card)) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(SettingsVisualRules.INNER_GAP_DP.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            SvgIcon("cloud-sync", null, Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("已登录 $loggedIn / ${states.size} 家网盘",
                            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface)
                    }
                    Text("登录一次，凭据加密存本机、不回显，并自动分发给需要该网盘的源；" +
                        "推送播放「网盘」模式粘贴 AList/WebDAV 文件路径即可观看；分享链接需先转存到自己账号（粘贴后会给转存引导），不能免登录直连。" +
                        if (dueCount > 0) "有 $dueCount 家超过一天未测试，建议一键测试。" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 36.dp))
                    dev.yingzhou.app.ui.YzTonalButton(
                        if (testingAll) "测试中…" else "一键测试全部登录", onClick = {
                        if (testingAll) return@YzTonalButton
                        testingAll = true
                        scope.launch {
                            var ok = 0; var total = 0
                            states.filter { it.status != CloudPanLoginStatus.NOT_LOGGED_IN }.forEach { s ->
                                total++
                                val r = CloudPanLoginTester.test(s.provider, store)
                                meta.record(s.provider, r.ok, r.message)
                                if (r.ok) ok++
                            }
                            testingAll = false
                            result = if (total == 0) "还没有已登录的网盘" else "一键测试完成：$ok / $total 家正常"
                            refresh()
                        }
                    }, enabled = !testingAll && loggedIn > 0,
                        modifier = Modifier.fillMaxWidth())
                }
            }
            if (result.isNotBlank()) Text(result, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary)

            // 登录卡片区
            SettingsSection("网盘登录", description = "点「登录」按引导完成；已登录可测试或退出",
                trailing = "$loggedIn/${states.size}") {
                // 横屏双列、竖屏单列（行内回调不变，退出走确认层）。
                SettingsTwoColumnSections(states.map { state ->
                    val row: @Composable () -> Unit = {
                        CloudPanLoginRow(state, testing = testing == state.provider,
                            onLogin = { loginTarget = CloudPanLoginSpecs.of(state.provider) },
                            onTest = { testOne(state.provider) },
                            onLogout = { confirmingLogout = state.provider })
                    }
                    row
                }, Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
            }

            // 一键导入
            SettingsSection("一键导入配置", description = "粘贴配置 JSON 批量登录，如 {\"quark_cookie\":\"…\",\"alist_server\":\"http://…\",\"alist_token\":\"…\"}") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = importText, onValueChange = { importText = it },
                        label = { Text("配置 JSON") }, minLines = 3, maxLines = 6,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth())
                    dev.yingzhou.app.ui.YzPrimaryButton("保存配置", onClick = {
                        val parsed = CloudPanConfigImport.parse(importText)
                        result = if (parsed.values.isEmpty())
                            "未识别到网盘配置，请检查键名（如 quark_cookie、alist_server）"
                        else {
                            store.putAll(parsed.values); refresh(); importText = ""
                            "已保存：" + parsed.values.keys.mapNotNull {
                                CloudPanProvider.credentialKeyToProvider[it]?.label
                            }.distinct().joinToString("、")
                        }
                    }, enabled = importText.isNotBlank(),
                        modifier = Modifier.fillMaxWidth())
                }
            }
            Text("说明：登录在映舟内打开各网盘官方页面完成，不跳外部浏览器，映舟不收集账号密码；" +
                "AList/WebDAV 可真实连通测试，各家 Cookie/Token 无公开校验接口，测试为格式校验并如实标注。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        }
    }

    confirmingLogout?.let { provider ->
        dev.yingzhou.app.ui.YzConfirmDialog(
            title = "退出${provider.label}登录？",
            body = "将清除本机保存的${provider.label}凭据与网页登录态，相关源将无法使用该网盘；重新登录后恢复。",
            confirmLabel = "确认退出", destructive = true,
            onConfirm = { confirmingLogout = null; logout(provider) },
            onDismiss = { confirmingLogout = null })
    }
    loginTarget?.let { spec ->
        key(spec.provider) {
        CloudPanLoginDialog(spec, store,
            onDismiss = { loginTarget = null },
            onSaved = { message ->
                loginTarget = null; result = message; refresh()
            })
        }
    }
}

@Composable
private fun CloudPanLoginRow(state: CloudPanLoginState, testing: Boolean,
    onLogin: () -> Unit, onTest: () -> Unit, onLogout: () -> Unit) {
    val spec = CloudPanLoginSpecs.of(state.provider)
    val loggedIn = state.status != CloudPanLoginStatus.NOT_LOGGED_IN
    Column(Modifier.fillMaxWidth().padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                SvgIcon(if (loggedIn) "cloud-sync" else "cloud-off", null, Modifier.size(20.dp),
                    tint = if (loggedIn) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .6f))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(state.provider.label, style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium)
                    StatusChip(state.status)
                }
                Text(spec?.benefit.orEmpty(), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (state.lastTestAt > 0) {
                    val time = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
                        .format(Date(state.lastTestAt))
                    Text("最近测试 $time · ${state.lastTestMessage}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.status == CloudPanLoginStatus.EXPIRED)
                            MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Row(Modifier.padding(start = 36.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            dev.yingzhou.app.ui.YzPrimaryButton(
                if (loggedIn) "重新登录" else "一键登录", onLogin,
                Modifier.weight(1f))
            if (loggedIn) {
                dev.yingzhou.app.ui.YzTonalButton(
                    if (testing) "测试中…" else "测试", onTest,
                    Modifier.weight(1f), enabled = !testing)
                dev.yingzhou.app.ui.YzTonalButton(
                    "退出登录", onLogout, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun StatusChip(status: CloudPanLoginStatus) {
    val fg = when (status) {
        CloudPanLoginStatus.LOGGED_IN -> MaterialTheme.colorScheme.primary
        CloudPanLoginStatus.EXPIRED -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    // 状态小舱：圆点 + 发丝描边胶囊，与页头计数舱同语言，不再裸彩字。
    Row(
        Modifier.clip(dev.yingzhou.app.ui.YzShape.prowBadge)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .55f))
            .border(1.dp, fg.copy(alpha = .45f), dev.yingzhou.app.ui.YzShape.prowBadge)
            .padding(horizontal = 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.size(6.dp).clip(androidx.compose.foundation.shape.CircleShape)
            .background(fg))
        Text(status.label, style = MaterialTheme.typography.labelSmall, color = fg,
            fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CloudPanLoginDialog(spec: CloudPanLoginSpec, store: CloudPanStore,
    onDismiss: () -> Unit, onSaved: (String) -> Unit) {
    // 换网盘（focus 直达可中途切换 spec）必须重置，否则方法/字段串到上一家。
    var method by remember(spec.provider) { mutableStateOf(spec.methods.first()) }
    var fields by remember(spec.provider) { mutableStateOf(spec.provider.credentialKeys.associateWith { "" }) }
    var error by remember(spec.provider) { mutableStateOf("") }
    var webLogin by remember(spec.provider) { mutableStateOf(false) }
    val webSpec = CloudPanWebLoginSpecs.of(spec.provider)

    if (webLogin) {
        // AList 登录页是用户自己的服务地址；其余十家用官方入口规格
        val loginSpec = webSpec ?: alistWebLoginSpec(fields["alist_server"].orEmpty())
        if (loginSpec != null) {
            CloudPanWebLoginDialog(loginSpec,
                extraValues = if (spec.provider == CloudPanProvider.ALIST)
                    mapOf("alist_server" to fields["alist_server"].orEmpty().trim()) else emptyMap(),
                onDismiss = { webLogin = false },
                onSave = { values ->
                    store.putAll(values)
                    onSaved("已登录${spec.provider.label}，凭据已自动捕获并加密保存，将分发给相关源")
                })
            return
        }
    }

    dev.yingzhou.app.ui.YzDialog(onDismissRequest = onDismiss,
        title = "${spec.provider.label}一键登录",
        content = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (spec.methods.size > 1) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        spec.methods.forEach { m ->
                            dev.yingzhou.app.ui.YzChip(m.label, selected = method == m, onClick = { method = m })
                        }
                    }
                }
                Text(method.detail, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (method == CloudPanLoginMethod.WEB || method == CloudPanLoginMethod.SCAN) {
                    dev.yingzhou.app.ui.YzPrimaryButton(
                        "在映舟内打开${spec.provider.label}登录页",
                        onClick = { webLogin = true },
                        modifier = Modifier.fillMaxWidth())
                    Text("登录全程在映舟内完成，不跳外部浏览器/App；" +
                        "登录成功后自动保存${spec.credentialLabel}，无需手动复制。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    spec.provider.credentialKeys.forEach { key ->
                        OutlinedTextField(
                            value = fields[key].orEmpty(),
                            onValueChange = { fields = fields + (key to it); error = "" },
                            label = { Text(CloudPanCredentialCheck.fieldLabel(key)
                                .takeIf { spec.provider.credentialKeys.size > 1 } ?: spec.credentialLabel) },
                            visualTransformation = if (key.endsWith("_server") || key.endsWith("_username"))
                                androidx.compose.ui.text.input.VisualTransformation.None
                            else PasswordVisualTransformation(),
                            singleLine = key.endsWith("_server") || key.endsWith("_username"),
                            minLines = if (key.endsWith("_server")) 1 else 2,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth())
                    }
                    if (spec.provider == CloudPanProvider.ALIST) {
                        dev.yingzhou.app.ui.YzTonalButton(
                            "打开服务登录页自动获取令牌", onClick = {
                            if (alistWebLoginSpec(fields["alist_server"].orEmpty()) == null)
                                error = "请先填写以 http:// 或 https:// 开头的服务地址，再打开登录页"
                            else webLogin = true
                        }, modifier = Modifier.fillMaxWidth())
                        Text("填好服务地址后点上面按钮，在映舟内登录你的 AList，令牌自动保存；" +
                            "也可以直接粘贴令牌保存。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (spec.provider == CloudPanProvider.WEBDAV) {
                        Text("WebDAV 没有网页登录页，在这里填服务地址与账号即完成登录，保存后可一键测试连通。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (error.isNotBlank()) Text(error, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
                Text("凭据加密存本机，不回显、不上传；保存后自动分发给需要该网盘的源。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        actions = {
            Spacer(Modifier.height(dev.yingzhou.app.ui.YzSpace.heroGap))
            Row(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(
                    dev.yingzhou.app.ui.YzSpace.actionGap)) {
                dev.yingzhou.app.ui.YzTonalButton("取消", onDismiss, Modifier.weight(1f))
                if (method == CloudPanLoginMethod.PASTE ||
                    method == CloudPanLoginMethod.SERVICE) {
                    dev.yingzhou.app.ui.YzPrimaryButton("保存并登录", onClick = {
                        val values = fields.mapValues { it.value.trim() }
                        val problem = CloudPanCredentialCheck.check(spec.provider, values)
                        if (problem != null) error = problem
                        else {
                            store.putAll(values)
                            onSaved("已登录${spec.provider.label}，凭据已加密保存并将分发给相关源")
                        }
                    }, modifier = Modifier.weight(1.4f))
                }
            }
        })
}
