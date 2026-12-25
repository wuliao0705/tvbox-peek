package dev.yingzhou.app.ui.reader
import androidx.compose.foundation.shape.RoundedCornerShape

import dev.yingzhou.app.ui.yzOutlinedTextFieldColors

import dev.yingzhou.app.ui.YzShape

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.reader.legado.DiscoverItem
import dev.yingzhou.app.reader.legado.account.*
import dev.yingzhou.app.ui.LocalThemeDark
import kotlinx.coroutines.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject

@Composable
internal fun ReadingLoginDialog(sourceId: String, name: String, dismiss: () -> Unit) {
    // 登录态保存续跑：表单登录/清会话/爱丽丝同步只改了账号存储，详情与
    // 章节还停在游客态。会话在本弹窗内变过就记脏，关闭时发一次
    // contentRefresh，详情/阅读器据此重拉（网页登录已由宿主即时发，不重复）。
    var sessionDirty by remember(sourceId) { mutableStateOf(false) }
    val close = {
        if (sessionDirty) {
            sessionDirty = false
            ReadingActions.requestContentRefresh(sourceId)
        }
        dismiss()
    }
    key(sourceId) {
        // Same gate as the chapter path: SOURCE alone is not enough, the current
        // definition must still declare the Alice auth hooks. Otherwise the
        // generic form stays reachable instead of a dead exclusive window.
        var aliceAvailable by remember(sourceId) {
            mutableStateOf<Boolean?>(if (sourceId == AliceSite.SOURCE) null else false)
        }
        LaunchedEffect(sourceId) {
            if (sourceId == AliceSite.SOURCE) aliceAvailable = try {
                AliceSite.available(withContext(Dispatchers.IO) { ReadingActions.definition(sourceId) })
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { false }
        }
        when (aliceAvailable) {
            true -> AliceLoginDialog(name, close) { sessionDirty = true }
            false -> LoginContent(sourceId, name, close) { sessionDirty = true }
            null -> AlertDialog(onDismissRequest = close, title = { Text("账号与书源设置") },
                text = { LinearProgressIndicator(Modifier.fillMaxWidth()) },
                confirmButton = { TextButton(close) { Text("完成") } })
        }
    }
}

@Composable
private fun AliceLoginDialog(name: String, dismiss: () -> Unit, onSessionChanged: () -> Unit) {
    val request by AliceSite.pending.collectAsState()
    var busy by remember { mutableStateOf(false) }
    var state by remember { mutableStateOf("unknown") }
    var message by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    fun report(result: AliceSite.SiteResult, cleared: Boolean) {
        state = result.state
        ReadingAccountStore.invalidate(AliceSite.SOURCE)
        // 登录成功/清会话成功都改变了正文可见范围，关闭弹窗时续跑刷新；
        // 此前只有清会话发 changed，登录成功后章节/详情仍是游客态。
        if (result.state == "member" || (cleared && result.state == "guest")) onSessionChanged()
        if (cleared && result.state == "guest") ReadingActions.changed(AliceSite.SOURCE)
        message = when {
            cleared && result.state == "guest" -> "官网登录与本书源会话已清除"
            cleared -> "官网仍显示登录状态，会话未清除，请在官网窗口确认退出后重试"
            result.state == "member" -> "爱丽丝登录态已保存 · 章节直接在映舟阅读器内看"
            result.state == "guest" -> "官网显示游客状态 · 登录后再点完成即可同步"
            else -> "官网状态尚未识别 · 登录后可重新检查"
        }
    }
    LaunchedEffect(request?.id) {
        val current = request ?: return@LaunchedEffect
        if (!current.check) return@LaunchedEffect
        busy = true
        try { state = current.answer.await()?.state ?: "unknown" }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { state = "unknown" }
        finally { busy = false }
    }
    AlertDialog(onDismissRequest = dismiss, title = { Text("爱丽丝书屋账号") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ReaderSectionHeader(name, "账号只对当前书源生效")
            Text(when (state) {
                "member" -> "已登录，登录态已保存到本书源。章节直接在映舟阅读器内看，不用去网站。"
                "guest" -> "官网当前显示游客状态。请点下面按钮登录，完成后可直接回到章节。"
                else -> "站点会话状态未确认；以爱丽丝官网页面显示为准。"
            }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("登录令牌加密保存到本书源，正文请求自动带上；网站窗口只用于登录。", style = MaterialTheme.typography.bodySmall)
            if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            TextButton(onClick = { scope.launch {
                busy = true; message = ""
                // Clear inside the exclusive window process (cookies + WebStorage),
                // then its guest report clears the account store. Clearing only the
                // store would leave the site logged in and silently re-sync tokens.
                try { report(AliceSite.clearSiteSession(), cleared = true) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { state = "unknown"; message = "清除未完成：官网窗口已关闭或状态未通过校验，会话保留" }
                finally { busy = false }
            } }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text("清除官网登录与本书源会话", color = MaterialTheme.colorScheme.error)
            }
        }
    }, confirmButton = {
        TextButton(onClick = { scope.launch {
            busy = true; message = ""
            try { report(AliceSite.visitLogin(), cleared = false) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { state = "unknown"; message = "未同步：官网窗口已关闭或状态未通过校验" }
            finally { busy = false }
        } }, enabled = !busy) { Text("登录或检查官网状态") }
    }, dismissButton = { TextButton(dismiss) { Text("完成") } })
}

@Composable
private fun LoginContent(sourceId: String, name: String, dismiss: () -> Unit, onSessionChanged: () -> Unit) {
    val scope = rememberCoroutineScope()
    var home by remember { mutableStateOf<String?>(null) }
    var loadForm by remember { mutableIntStateOf(0) }
    var canLoad by remember { mutableStateOf(false) }
    val dark = LocalThemeDark.current
    var widgets by remember(sourceId) { mutableStateOf(emptyList<DiscoverItem>()) }
    var values by remember(sourceId) { mutableStateOf(emptyMap<String, String>()) }
    var edits by remember(sourceId) { mutableStateOf(emptyMap<String, String>()) }
    var loginUrl by remember(sourceId) { mutableStateOf("") }
    var loginScript by remember(sourceId) { mutableStateOf(false) }
    var busy by remember(sourceId) { mutableStateOf(true) }
    var message by remember(sourceId) { mutableStateOf("") }
    var hasSession by remember(sourceId) { mutableStateOf<Boolean?>(null) }
    var hasSavedForm by remember(sourceId) { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    // R8：关闭时自动保存失败已提示过一次；用户再点完成才不保存关闭。
    var saveFailureShown by remember(sourceId) { mutableStateOf(false) }
    var draftAction by remember(sourceId) { mutableStateOf<Pair<DiscoverItem, String>?>(null) }
    val revision by ReadingActions.revision.collectAsState()
    val activePage by ReadingActions.page.collectAsState()
    var actionId by remember { mutableLongStateOf(0L) }
    fun canAct(): Boolean = SourceLoginRules.canOpen(sourceId, ReadingActions.page.value)
    LaunchedEffect(revision, activePage?.id, busy, actionId) {
        if (busy || !canAct()) return@LaunchedEffect
        val version = SourceLoginRules.ReadVersion(actionId, revision, activePage?.id)
        val controls = widgets
        fun current() = version.current(actionId, ReadingActions.revision.value, ReadingActions.page.value?.id, busy)
        try {
            val account = withContext(Dispatchers.IO) {
                ReadingAccountStore.loginSnapshot(sourceId, controls.isNotEmpty()) to ReadingAccountStore.hasLoginInfo(sourceId)
            }
            if (!current()) return@LaunchedEffect
            val (session, saved) = account.first
            hasSavedForm = account.second
            hasSession = session
            values = controls.filter { it.type in setOf("text", "password", "select", "toggle") }
                .associate { it.title to (edits[it.title] ?: saved.optString(it.title, it.initial)) }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { if (current()) { hasSession = null; message = "本源账号状态暂不可读，请重新打开" } }
    }
    suspend fun persist(): Map<String, Any?> {
        val pending = edits
        val defaults = widgets.filter { it.type in setOf("text", "password", "select", "toggle") }.associate { it.title to it.initial }
        val saved = withContext(Dispatchers.IO) { JSONObject(ReadingAccountStore.updateLoginInfo(sourceId, pending, defaults)) }
        edits = emptyMap()
        return saved.keys().asSequence().associateWith { saved.opt(it).takeUnless { v -> v == JSONObject.NULL } }
    }
    fun run(block: suspend () -> Unit) {
        if (busy || !canAct()) return
        actionId++
        draftAction = null
        message = ""
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { ReadingAccountStore.put(sourceId, "__ui_dark", dark.toString()) }
                block()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { message = "账号操作未完成，请检查书源要求或重新验证" }
            finally { busy = false }
        }
    }
    fun openPage(url: String) {
        if (!canAct()) return
        actionId++
        draftAction = null
        message = ""
        ReadingActions.accept(sourceId, JSONObject().put("events", JSONArray().put(JSONObject()
            .put("type", "startBrowser").put("url", url).put("title", "书源登录"))))
    }
    suspend fun execute(script: String) {
        val result = persist()
        if (script.startsWith("https://", true) || script.startsWith("http://", true)) openPage(script)
        else {
            ReadingActions.execute(sourceId, script, mapOf("result" to result))
            // 登录/验证类脚本成功后会话可能已变（Cookie 由运行时落盘），
            // 关闭弹窗时让详情/章节按新登录态重拉，不停在游客目录。
            onSessionChanged()
        }
    }
    LaunchedEffect(loadForm) {
        busy = true
        message = ""
        try {
            val definition = ReadingActions.definition(sourceId)
            home = SourceLoginRules.fanqieHome(definition)
            val login = definition.opt("loginUrl") as? String ?: ""
            loginUrl = SourceLoginRules.url(login, definition.optString("bookSourceUrl")).orEmpty()
            loginScript = login.isNotBlank() && loginUrl.isEmpty()
            canLoad = !definition.isNull("loginUi") && definition.optString("loginUi").isNotBlank()
            // Explicit opt-in for a dynamic form when a direct web route is available.
            if (loadForm == 0 && (loginUrl.isNotEmpty() || home != null)) {
                val raw = definition.optString("loginUi").trimStart()
                if (canLoad && raw.startsWith("[")) widgets = DiscoverItem.parse(raw)
                return@LaunchedEffect
            }
            withContext(Dispatchers.IO) { ReadingAccountStore.put(sourceId, "__ui_dark", dark.toString()) }
            val items = ReadingActions.loginUi(sourceId)
            widgets = DiscoverItem.parse(requireNotNull(items.optJSONArray("items")).toString())
            if (canAct()) ReadingActions.accept(sourceId, items)
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { message = "书源界面加载失败，可重试或使用可用的网页入口" }
        finally { busy = false }
    }
    LaunchedEffect(draftAction, activePage?.id) {
        val entry = draftAction ?: return@LaunchedEffect
        if (activePage != null) { draftAction = null; return@LaunchedEffect }
        delay(if (entry.first.type in setOf("text", "password")) 600 else 0)
        if (!busy && entry == draftAction && entry.first.action.isNotBlank()) run { execute(entry.first.action) }
    }
    // 未点「保存表单」就关闭：先把已输入的表单落盘再关，不静默丢输入
    // （下次打开自动回填）。R8：保存失败先原地提示并留在弹窗（输入还在，
    // 可改后点「保存表单」重试），用户看过提示再点完成才不保存关闭，
    // 不再失败也静默关掉让人以为已保存。
    fun finish() {
        if (edits.isEmpty() || saveFailureShown) { dismiss(); return }
        if (busy) return
        busy = true
        scope.launch {
            try {
                persist()
                dismiss()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                saveFailureShown = true
                message = "表单保存失败，刚才输入的内容尚未保存。可点「保存表单」重试，" +
                    "或再点一次「完成」不保存关闭。"
            } finally { busy = false }
        }
    }
    AlertDialog(onDismissRequest = ::finish, title = { Text("账号与书源设置") }, text = {
        Column(Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ReaderSectionHeader(name, "账号只对当前书源生效")
            Text(when (hasSession) {
                true -> "本源会话已保存，尚未确认登录。返回后请用书源检查登录状态。"
                false -> "暂无本源会话。请核对网页域名后再登录。"
                null -> "本源会话状态尚未确认"
            },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("账号表单信息使用本机 Android Keystore 加密，并按书源分别存储；执行书源登录动作会将其发给该书源规则指定的服务器。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            home?.let { target ->
                Button({ openPage(target) }, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = !busy) { Text("打开番茄官网登录 · fanqienovel.com") }
                Text("段评设备初始化与网页登录分开处理。保存后请回到账号设置验证。", style = MaterialTheme.typography.bodySmall)
            }
            loginUrl.toHttpUrlOrNull()?.let { url ->
                OutlinedButton({ openPage(loginUrl) }, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = !busy) {
                    Text("打开书源登录页 · ${url.scheme}://${url.host}:${url.port}")
                }
            }
            if (canLoad && !busy) TextButton({ if (!busy && canAct()) { busy = true; actionId++; draftAction = null; loadForm++ } }) {
                Text(if (widgets.isEmpty()) "加载书源表单" else "刷新书源表单")
            }
            widgets.forEach { item ->
                fun update(value: String) { values = values + (item.title to value); edits = edits + (item.title to value); draftAction = item to value; saveFailureShown = false }
                when (item.type) {
                    "text", "password" -> OutlinedTextField(values[item.title].orEmpty(), { update(it.take(4000)) },
                        Modifier.fillMaxWidth(), label = { Text(item.label) }, enabled = !busy, singleLine = true,
                        visualTransformation = if (item.type == "password") PasswordVisualTransformation() else VisualTransformation.None, colors = yzOutlinedTextFieldColors(), shape = RoundedCornerShape(12.dp))
                    "select", "toggle" -> DiscoverControl(item, values[item.title], !busy) { value -> value?.let(::update) }
                    else -> if (item.action.isNotBlank()) OutlinedButton(onClick = { run { execute(item.action) } },
                        Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !busy) { Text(item.label) }
                    else if (item.label.isNotBlank()) Text(item.label, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (widgets.any { it.type in setOf("text", "password", "select", "toggle") }) {
                Button(onClick = { run { persist(); saveFailureShown = false; message = "表单已保存 · 请使用书源按钮验证" } }, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = !busy) { Text("保存表单") }
            }
            if (hasSavedForm && !busy) TextButton(onClick = { confirmClear = true }, modifier = Modifier.fillMaxWidth()) {
                Text("清除此书源的已保存表单", color = MaterialTheme.colorScheme.error)
            }
            if (loginScript) OutlinedButton(onClick = { run {
                val current = persist()
                ReadingActions.loginEntry(sourceId, mapOf("result" to current))
                onSessionChanged()
            } }, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = !busy) { Text("执行书源登录") }
            if (hasSession == true) TextButton(onClick = { run {
                if (sourceId == AliceSite.SOURCE) {
                    // Exclusive-window session must go too, or the next check re-syncs it.
                    val result = AliceSite.clearSiteSession()
                    if (result.state != "guest") {
                        message = "官网仍显示登录状态，会话未清除，请在官网窗口确认退出后重试"
                        return@run
                    }
                } else withContext(Dispatchers.IO) { ReadingAccountStore.clearSession(sourceId) }
                hasSession = false
                edits = emptyMap()
                values = widgets.filter { it.type in setOf("text", "password", "select", "toggle") }.associate { it.title to it.initial }
                message = "本书源会话已清除"; ReadingActions.changed(sourceId); onSessionChanged()
            } }, enabled = !busy) { Text("清除本书源会话", color = MaterialTheme.colorScheme.error) }
            if (home == null && !canLoad && widgets.isEmpty() && loginUrl.isEmpty() && !loginScript && !busy) ReaderEmptyState("未声明登录", "此书源未声明登录或账号设置，无需账号即可阅读。")
        }
    }, confirmButton = { TextButton(::finish) { Text("完成") } })
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("清除本源已保存表单？") },
        text = { Text("只删除此书源的登录表单信息，不会删除 Cookie、登录头或书源规则。此操作无法撤销。") },
        confirmButton = { TextButton(onClick = {
            confirmClear = false
            run {
                withContext(Dispatchers.IO) { ReadingAccountStore.clearLoginInfo(sourceId) }
                hasSavedForm = false
                edits = emptyMap()
                values = widgets.filter { it.type in setOf("text", "password", "select", "toggle") }.associate { it.title to it.initial }
                message = "本书源已保存的表单信息已清除"
            }
        }, enabled = !busy) { Text("清除", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("取消") } },
    )
}
