package dev.yingzhou.app.ui.settings

import dev.yingzhou.app.data.readTextBounded

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.follow.FollowItem
import dev.yingzhou.app.follow.FollowRules
import dev.yingzhou.app.follow.FollowStore
import dev.yingzhou.app.heal.HealRules
import dev.yingzhou.app.heal.ProbeResult
import dev.yingzhou.app.music.MusicStore
import dev.yingzhou.app.plugin.PluginRuntime
import dev.yingzhou.app.social.SocialLinkParser
import dev.yingzhou.app.social.SocialPlatform
import dev.yingzhou.app.social.SocialRef
import dev.yingzhou.app.social.SocialStore
import dev.yingzhou.app.social.SocialSubscription
import dev.yingzhou.app.wechat.WxLinkParser
import dev.yingzhou.app.wechat.WxParser
import dev.yingzhou.app.wechat.WxStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.yingzhou.app.ui.InlineEmptyState

// 作者：无聊
// 更多区块：音乐音源、公众号视频、B站抖音订阅、追剧日历、换源自愈探活。
// 每区块最小真可用：导入/收藏/订阅/探活都落存储，不做假开关。助眠区块暂不做。

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlocksHubScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("") }

    Scaffold(containerColor = Color.Transparent, topBar = {
        TopAppBar(title = { Text("更多区块") },
            navigationIcon = { IconButton(onClick = onBack) {
                dev.yingzhou.app.ui.SvgIcon("arrow", "返回", Modifier.size(22.dp)) } },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent))
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (message.isNotBlank()) item {
                Text(message, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary)
            }
            // 区块编辑模式：顺序/隐藏来自便捷中心，立即生效。
            val blockLayout = dev.yingzhou.app.convenience.SectionEditStore(context)
                .read(dev.yingzhou.app.convenience.SectionCatalogs.PAGE_BLOCKS)
            blockLayout.visibleKeys(dev.yingzhou.app.convenience.SectionCatalogs.BLOCKS)
                .forEach { key ->
                    item(key = "block:$key") {
                        when (key) {
                            "music" -> if (dev.yingzhou.app.convenience.ZoneVisibilityStore(context)
                                    .visible(dev.yingzhou.app.convenience.Zones.MUSIC))
                                MusicSection { message = it }
                            "wechat" -> WechatSection(scope) { message = it }
                            "social" -> SocialSection { message = it }
                            "follow" -> FollowSection { message = it }
                            "heal" -> HealSection(scope) { message = it }
                            "danmaku" -> DanmakuSection { message = it }
                        }
                    }
                }
        }
    }
}

@Composable
private fun MusicSection(onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val store = remember { MusicStore(context) }
    var plugins by remember { mutableStateOf(store.list()) }
    var scriptText by remember { mutableStateOf("") }
    var linkText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val filePicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val script = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.readTextBounded(4 * 1024 * 1024)
                }.getOrNull()
            }
            if (script.isNullOrBlank()) onMessage("音源文件读取失败")
            else store.import(script, uri.lastPathSegment ?: "imported.js")
                .onSuccess { onMessage("已导入音源 ${it.meta.name}"); plugins = store.list() }
                .onFailure { onMessage(it.message ?: "导入失败") }
        }
    }
    SettingsSection("音乐音源", description = "洛雪 / MusicFree：粘贴、文件、链接导入；上下排序定优先序") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (plugins.isEmpty()) InlineEmptyState(
                "暂无音源脚本", "在下方粘贴脚本导入，导入后按顺序优先取链。",
                icon = dev.yingzhou.app.ui.appGlyph("code"))
            plugins.forEachIndexed { index, plugin ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(plugin.meta.name.ifBlank { plugin.fileName }.ifBlank { plugin.fileName },
                            style = MaterialTheme.typography.bodyLarge)
                        Text("${plugin.meta.kind} · ${plugin.meta.author} ${plugin.meta.version}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { store.move(plugin.id, -1); plugins = store.list() },
                        enabled = index > 0) {
                        dev.yingzhou.app.ui.SvgIcon("up", "上移", Modifier.size(20.dp)) }
                    IconButton(onClick = { store.move(plugin.id, 1); plugins = store.list() },
                        enabled = index < plugins.lastIndex) {
                        dev.yingzhou.app.ui.SvgIcon("down", "下移", Modifier.size(20.dp)) }
                    FilterChip(selected = plugin.enabled, onClick = {
                        store.setEnabled(plugin.id, !plugin.enabled); plugins = store.list()
                    }, label = { Text(if (plugin.enabled) "启用" else "禁用") })
                    OutlinedButton(onClick = { store.remove(plugin.id); plugins = store.list() }) {
                        Text("删除")
                    }
                }
            }
            OutlinedTextField(scriptText, { scriptText = it }, label = { Text("粘贴音源脚本") },
                minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    filePicker.launch(arrayOf("text/javascript", "application/javascript",
                        "text/plain", "*/*"))
                }, modifier = Modifier.weight(1f)) { Text("从文件导入") }
                OutlinedButton(onClick = {
                    val url = linkText.trim()
                    if (!url.startsWith("http")) { onMessage("请填音源脚本链接"); return@OutlinedButton }
                    busy = true
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching { PluginRuntime.httpGet(url) }
                        }
                        result.onSuccess { script ->
                            store.import(script, url.substringAfterLast('/').ifBlank { "link.js" })
                                .onSuccess { onMessage("已导入音源 ${it.meta.name}")
                                    plugins = store.list(); linkText = "" }
                                .onFailure { onMessage(it.message ?: "导入失败") }
                        }.onFailure { onMessage("下载音源失败：${it.message ?: it.javaClass.simpleName}") }
                        busy = false
                    }
                }, enabled = linkText.isNotBlank() && !busy,
                    modifier = Modifier.weight(1f)) { Text(if (busy) "下载中…" else "从链接导入") }
            }
            OutlinedTextField(linkText, { linkText = it }, label = { Text("音源脚本链接 https://….js") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(onClick = {
                store.import(scriptText, "pasted.js")
                    .onSuccess { onMessage("已导入音源 ${it.meta.name}"); plugins = store.list(); scriptText = "" }
                    .onFailure { onMessage(it.message ?: "导入失败") }
            }, enabled = scriptText.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                Text("导入音源脚本")
            }
        }
    }
}

@Composable
private fun WechatSection(scope: kotlinx.coroutines.CoroutineScope, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val store = remember { WxStore(context) }
    var articles by remember { mutableStateOf(store.articles()) }
    var linkText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    SettingsSection("公众号视频", description = "粘贴 mp.weixin.qq.com 文章链接，解析视频并收藏") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (articles.isEmpty()) InlineEmptyState(
                "暂无收藏文章", "粘贴公众号文章链接解析视频，收藏会出现在这里。",
                icon = dev.yingzhou.app.ui.appGlyph("bookmark"))
            articles.forEach { article ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(article.title.ifBlank { "公众号文章" }, style = MaterialTheme.typography.bodyLarge)
                    Text("${article.accountName} · 视频 ${article.videos.size} 个",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        article.videos.firstOrNull { it.url.isNotBlank() }?.let { video ->
                            OutlinedButton(onClick = {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(video.url)))
                                }.onFailure { onMessage("无法打开视频链接，请复制到浏览器打开") }
                            }) { Text("打开视频") }
                        }
                        OutlinedButton(onClick = {
                            store.removeArticle(article.ref.canonicalUrl); articles = store.articles()
                        }) { Text("删除") }
                    }
                }
            }
            OutlinedTextField(linkText, { linkText = it }, label = { Text("公众号文章链接") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(onClick = {
                val ref = WxLinkParser.parse(linkText)
                if (ref == null) { onMessage("未识别公众号文章链接"); return@Button }
                busy = true
                scope.launch {
                    runCatching {
                        withContext(Dispatchers.IO) {
                            val html = PluginRuntime.httpGet(ref.canonicalUrl)
                            val diag = WxParser.diagnose(html)
                            require(diag.isBlank()) { diag }
                            WxParser.parseArticle(html, ref)
                        }
                    }.onSuccess { article ->
                        store.upsertArticle(article); articles = store.articles(); linkText = ""
                        onMessage("已收藏《${article.title}》，视频 ${article.videos.size} 个")
                    }.onFailure { onMessage(it.message ?: "解析失败") }
                    busy = false
                }
            }, enabled = linkText.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth()) {
                Text(if (busy) "解析中…" else "解析并收藏")
            }
        }
    }
}

@Composable
private fun SocialSection(onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val store = remember { SocialStore(context) }
    var subs by remember { mutableStateOf(store.list()) }
    var linkText by remember { mutableStateOf("") }
    SettingsSection("B站 / 抖音订阅", description = "粘贴 UP主或作者主页链接订阅追更；只公开内容") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (subs.isEmpty()) InlineEmptyState(
                "暂无订阅", "粘贴 UP主或作者主页链接订阅追更。",
                icon = dev.yingzhou.app.ui.appGlyph("heart"))
            subs.forEach { sub ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(sub.name.ifBlank { sub.ownerId }, style = MaterialTheme.typography.bodyLarge)
                        Text(if (sub.platform == SocialPlatform.BILIBILI) "B站 UP主" else "抖音作者",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedButton(onClick = {
                        val url = if (sub.platform == SocialPlatform.BILIBILI)
                            "https://space.bilibili.com/${sub.ownerId}"
                        else "https://www.douyin.com/user/${sub.ownerId}"
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        }.onFailure { onMessage("无法打开主页链接，请复制到浏览器打开") }
                    }) { Text("打开") }
                    OutlinedButton(onClick = { store.remove(sub.key); subs = store.list() }) {
                        Text("退订")
                    }
                }
            }
            OutlinedTextField(linkText, { linkText = it }, label = { Text("UP主 / 作者主页链接") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(onClick = {
                when (val ref = SocialLinkParser.parse(linkText)) {
                    is SocialRef.BiliUp -> {
                        store.upsert(SocialSubscription(SocialPlatform.BILIBILI, ref.mid.toString(),
                            addedAt = System.currentTimeMillis()))
                        subs = store.list(); linkText = ""; onMessage("已订阅 B站 UP主 ${ref.mid}")
                    }
                    is SocialRef.DouyinUser -> {
                        store.upsert(SocialSubscription(SocialPlatform.DOUYIN, ref.secUid,
                            addedAt = System.currentTimeMillis()))
                        subs = store.list(); linkText = ""; onMessage("已订阅抖音作者")
                    }
                    null -> onMessage("未识别链接，请粘贴主页链接")
                    else -> onMessage("这是视频链接，请粘贴 UP主/作者主页链接订阅")
                }
            }, enabled = linkText.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("订阅") }
        }
    }
}

@Composable
private fun FollowSection(onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val store = remember { FollowStore(context) }
    var items by remember { mutableStateOf(store.list()) }
    var titleText by remember { mutableStateOf("") }
    SettingsSection("追剧日历", description = "手动添加追剧，记录看到第几集与更新星期") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (items.isEmpty()) InlineEmptyState(
                "暂无追剧", "在下方添加一部，记录看到第几集与更新星期。",
                icon = dev.yingzhou.app.ui.appGlyph("film"))
            FollowRules.sorted(items).forEach { item ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(item.title, style = MaterialTheme.typography.bodyLarge)
                        Text(FollowRules.notifyText(item).ifBlank {
                            "看到第 ${item.watchedEpisode} 集" +
                                if (item.updateWeekday in 1..7) " · 周${"一二三四五六日"[item.updateWeekday - 1]}更新" else ""
                        }, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedButton(onClick = {
                        store.upsert(item.copy(watchedEpisode = item.watchedEpisode + 1))
                        items = store.list()
                    }) { Text("看完一集") }
                    OutlinedButton(onClick = { store.remove(item.key); items = store.list() }) {
                        Text("删除")
                    }
                }
            }
            OutlinedTextField(titleText, { titleText = it }, label = { Text("剧名") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(onClick = {
                val title = titleText.trim()
                store.upsert(FollowItem(key = "manual:$title", title = title,
                    addedAt = System.currentTimeMillis()))
                items = store.list(); titleText = ""; onMessage("已添加追剧《$title》")
            }, enabled = titleText.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("添加追剧") }
        }
    }
}

@Composable
private fun HealSection(scope: kotlinx.coroutines.CoroutineScope, onMessage: (String) -> Unit) {
    var urlText by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    SettingsSection("换源自愈探活", description = "检测接口地址是否存活，给中文诊断；只探公网地址") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(urlText, { urlText = it }, label = { Text("接口地址 https://…") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(onClick = {
                busy = true
                scope.launch {
                    val started = System.currentTimeMillis()
                    val probe = withContext(Dispatchers.IO) {
                        runCatching {
                            val body = PluginRuntime.httpGet(urlText.trim())
                            ProbeResult(urlText.trim(),
                                HealRules.classify(200, body.take(2000)),
                                200, System.currentTimeMillis() - started, System.currentTimeMillis())
                        }.getOrElse { e ->
                            val kind = when {
                                e.message?.contains("公网") == true -> ""
                                e is java.net.UnknownHostException -> "dns"
                                e is javax.net.ssl.SSLException -> "tls"
                                e is java.net.SocketTimeoutException -> "timeout"
                                else -> ""
                            }
                            ProbeResult(urlText.trim(), HealRules.classify(0, "", kind),
                                0, System.currentTimeMillis() - started, System.currentTimeMillis())
                        }
                    }
                    result = HealRules.report("探活", listOf(probe))
                    busy = false
                }
            }, enabled = urlText.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth()) {
                Text(if (busy) "探活中…" else "探活")
            }
            if (result.isNotBlank()) Text(result, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun DanmakuSection(onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val store = remember { dev.yingzhou.app.player.DanmakuPrefsStore(context) }
    var prefs by remember { mutableStateOf(store.read()) }
    var baseText by remember { mutableStateOf(store.serviceBase) }
    fun update(next: dev.yingzhou.app.player.DanmakuPrefs) {
        prefs = next.normalized(); store.write(prefs)
    }
    SettingsSection("弹幕聚合", description = "danmu_api 服务地址与弹幕密度速度；播放页自动匹配挂载") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsSwitchRow("启用弹幕聚合", "按片名集号匹配弹幕库",
                checked = prefs.enabled, onCheckedChange = { update(prefs.copy(enabled = it)) })
            OutlinedTextField(baseText, { baseText = it },
                label = { Text("danmu_api 服务地址") }, singleLine = true,
                modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = {
                store.serviceBase = baseText; baseText = store.serviceBase
                onMessage(if (baseText.isBlank()) "已清空弹幕服务地址" else "弹幕服务地址已保存")
            }, modifier = Modifier.fillMaxWidth()) { Text("保存服务地址") }
            Text("密度", style = MaterialTheme.typography.labelLarge)
            Slider(prefs.density, { update(prefs.copy(density = it)) }, valueRange = 0.1f..1f)
            Text("速度", style = MaterialTheme.typography.labelLarge)
            Slider(prefs.speed, { update(prefs.copy(speed = it)) }, valueRange = 0.5f..2f)
            Text("不透明度", style = MaterialTheme.typography.labelLarge)
            Slider(prefs.opacity, { update(prefs.copy(opacity = it)) }, valueRange = 0.1f..1f)
            Text("字号", style = MaterialTheme.typography.labelLarge)
            Slider(prefs.fontScale, { update(prefs.copy(fontScale = it)) }, valueRange = 0.7f..1.6f)
        }
    }
}
