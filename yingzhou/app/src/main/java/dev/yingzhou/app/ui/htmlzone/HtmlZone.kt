package dev.yingzhou.app.ui.htmlzone

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.yingzhou.app.cloudpan.CloudPanLoginMetaStore
import dev.yingzhou.app.cloudpan.CloudPanStore
import dev.yingzhou.app.ui.SvgIcon
import dev.yingzhou.app.ui.YzIconButton
import dev.yingzhou.app.ui.YzPageHeader
import dev.yingzhou.app.ui.YzSpace
import dev.yingzhou.app.ui.appearance.ZoneGlassCard
import dev.yingzhou.app.ui.appearance.ZoneHeaderPill
import java.io.File
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * HTML 专区（WebHome 式）：内置/导入的 HTML 页面在 WebView 里观看，
 * 通过 fm 原生桥调用映舟能力（跨域请求、原生播放、网盘、原生搜索、缓存）。
 * 借鉴 WebHTV 的 WebHome + Native SDK 思路，独立实现，未抄其代码。
 * 桥与地址还原见 HtmlBridge.kt。
 */
data class HtmlPage(
    val id: String, val title: String, val subtitle: String,
    val asset: String = "", val file: String = "", val url: String = "",
) {
    val builtin get() = asset.isNotBlank() || id.startsWith("builtin:")
}

object HtmlPages {
    val builtin = listOf(
        HtmlPage("builtin:bilibili", "哔哩哔哩", "内置 HTML · 番剧/直播/视频", asset = "htmlzone/bilibili.html"),
        HtmlPage("builtin:youtube", "YouTube", "内置 HTML · 视频/列表", asset = "htmlzone/youtube.html"),
        HtmlPage("builtin:panlian", "盘链", "内置 HTML · 网盘资源聚合", asset = "htmlzone/panlian.html"),
        HtmlPage("builtin:pomo", "Pomo", "内置 HTML · 4K 原盘资源", asset = "htmlzone/pomo.html"),
        // 个人发布页：17 个 HTML 入口（影视/直播/音乐/听书/漫画/网盘等）一页直达，
        // 点卡片在 WebView 内跳转，返回键回发布页；内容由站点实时更新不打包进 App。
        HtmlPage("builtin:tmd998", "ARCHIVE // 998", "个人发布页 · 全部 HTML 入口",
            url = "https://tmd.920410.xyz/"),
    )

    private fun dir(context: Context) = File(context.filesDir, "htmlzone").apply { mkdirs() }

    fun imported(context: Context): List<HtmlPage> {
        val meta = File(dir(context), "index.json")
        if (!meta.isFile) return emptyList()
        return runCatching {
            val arr = JSONArray(meta.readText())
            // 单条坏记录只跳过它自己，不让整份导入列表陪葬消失。
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("id").takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                HtmlPage(
                    id, o.optString("title", "HTML 页面").ifBlank { "HTML 页面" },
                    o.optString("subtitle", "导入的 HTML"),
                    file = o.optString("file"), url = o.optString("url"),
                )
            }.distinctBy { it.id }
        }.getOrDefault(emptyList())
    }

    private fun save(context: Context, pages: List<HtmlPage>) {
        val arr = JSONArray()
        pages.forEach { p ->
            arr.put(
                JSONObject().put("id", p.id).put("title", p.title)
                    .put("subtitle", p.subtitle).put("file", p.file).put("url", p.url),
            )
        }
        // 原子写：先写临时文件再改名，进程被杀不留半截 JSON 毁掉全部导入页。
        val target = File(dir(context), "index.json")
        val tmp = File(dir(context), "index.json.tmp")
        tmp.writeText(arr.toString())
        if (!tmp.renameTo(target)) { target.writeText(arr.toString()); tmp.delete() }
    }

    fun addFile(context: Context, name: String, html: String): HtmlPage {
        val id = "file:" + UUID.randomUUID()
        val f = File(dir(context), id.removePrefix("file:") + ".html")
        f.writeText(html)
        val title = Regex("(?is)<title>(.*?)</title>").find(html)?.groupValues?.get(1)
            ?.replace(Regex("<[^>]+>"), " ")
            ?.replace("&amp;", "&")?.replace("&lt;", "<")?.replace("&gt;", ">")
            ?.replace("&quot;", "\"")?.replace("&#39;", "'")?.replace("&nbsp;", " ")
            ?.replace(Regex("\\s+"), " ")?.trim()?.take(60)
            ?.takeIf { it.isNotBlank() }
            ?: name.removeSuffix(".html").removeSuffix(".htm").ifBlank { "HTML 页面" }
        val page = HtmlPage(id, title, "导入文件 · $name", file = f.absolutePath)
        save(context, imported(context) + page)
        return page
    }

    fun addUrl(context: Context, rawUrl: String): HtmlPage {
        val url = rawUrl.trim()
        // 同链接重复添加（含尾斜杠差异）复用已有页，不堆重复卡。
        imported(context).firstOrNull {
            it.url.trimEnd('/') == url.trimEnd('/')
        }?.let { return it }
        val page = HtmlPage(
            "url:" + UUID.randomUUID(),
            Uri.parse(url).host?.takeIf { it.isNotBlank() } ?: "HTML 页面",
            // 副标题只露域名：完整链接的 query 可能带 token，不摊在列表/持久化展示里。
            "链接 · " + (Uri.parse(url).host ?: "网页"), url = url,
        )
        save(context, imported(context) + page)
        return page
    }

    fun remove(context: Context, page: HtmlPage) {
        // 只删 htmlzone 目录内的文件：index 被篡改指向别处时不误删用户文件。
        if (page.file.isNotBlank()) runCatching {
            val target = File(page.file).canonicalFile
            val root = dir(context).canonicalFile
            if (target.path.startsWith(root.path + File.separator)) target.delete()
        }
        save(context, imported(context).filter { it.id != page.id })
    }

    fun html(context: Context, page: HtmlPage): String? = when {
        page.asset.isNotBlank() -> runCatching {
            context.assets.open(page.asset).bufferedReader().readText()
        }.getOrNull()
        page.file.isNotBlank() -> runCatching {
            // 与 remove 同口径：只读 htmlzone 目录内文件，index 被篡改不读目录外。
            val target = File(page.file).canonicalFile
            val root = dir(context).canonicalFile
            if (target.path.startsWith(root.path + File.separator)) target.readText() else null
        }.getOrNull()
        else -> null
    }
}

/** 映舟·夜航船头形（HTML 区本地件）。 */
private val HtmlBow = RoundedCornerShape(topStart = 40.dp, topEnd = 12.dp,
    bottomEnd = 40.dp, bottomStart = 12.dp)
private val HtmlBowMirror = RoundedCornerShape(topStart = 12.dp, topEnd = 40.dp,
    bottomEnd = 12.dp, bottomStart = 40.dp)
private val HtmlBowSmall = RoundedCornerShape(topStart = 20.dp, topEnd = 6.dp,
    bottomEnd = 20.dp, bottomStart = 6.dp)

/** 水痕斜线沉卡底右下。 */
@Composable
private fun HtmlWaterLines(modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        for (i in 0..2) {
            val y = size.height * (0.35f + i * 0.28f)
            drawLine(color.copy(alpha = 0.20f - i * 0.05f),
                Offset(size.width * (0.18f + i * 0.16f), y),
                Offset(size.width, y - size.height * 0.30f), strokeWidth = 2.5f)
        }
    }
}

/**
 * HTML 入口大卡（夜航）：船头不对称圆角左右交替镜像、编号大字水印、
 * 水痕沉底、标题大字；删除键（低频）在标题行右上小钮，
 * 整卡点按打开——打开是高频动作，占满整卡下半拇指区。
 */
@Composable
private fun HtmlEntryCard(
    page: HtmlPage, index: Int, onOpen: () -> Unit,
    onRemove: (() -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    val shape = if (index % 2 == 1) HtmlBowMirror else HtmlBow
    Box(Modifier.fillMaxWidth()
        .padding(start = if (index % 2 == 1) 22.dp else 0.dp,
            end = if (index % 2 == 1) 0.dp else 22.dp)
        .clip(shape)
        .background(Brush.linearGradient(listOf(
            c.primaryContainer.copy(alpha = .38f),
            c.surfaceContainerLow.copy(alpha = .94f))))
        .border(1.dp, c.outlineVariant.copy(alpha = .42f), shape)
        .clickable(onClick = onOpen)
        .heightIn(min = 104.dp)) {
        HtmlWaterLines(Modifier.fillMaxWidth().height(56.dp)
            .align(Alignment.BottomEnd))
        Text((index + 1).toString().padStart(2, '0'),
            style = MaterialTheme.typography.displaySmall.copy(
                fontSize = 44.sp, fontWeight = FontWeight.Black),
            color = c.primary.copy(alpha = .15f), maxLines = 1,
            modifier = Modifier.align(Alignment.TopEnd)
                .padding(end = 12.dp, top = 2.dp))
        Row(Modifier.padding(start = 18.dp, end = 10.dp, top = 16.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(50.dp).clip(HtmlBowSmall)
                .background(c.primary.copy(alpha = .16f))
                .border(1.dp, c.primary.copy(alpha = .25f), HtmlBowSmall),
                contentAlignment = Alignment.Center) {
                SvgIcon("globe", null, Modifier.size(25.dp), tint = c.primary)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(page.title,
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp),
                    fontWeight = FontWeight.Black, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(page.subtitle, style = MaterialTheme.typography.bodySmall,
                    color = c.onSurfaceVariant, maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            if (onRemove != null) IconButton(onClick = onRemove) {
                SvgIcon("trash", "删除", Modifier.size(20.dp),
                    tint = c.onSurfaceVariant)
            }
            Box(Modifier.size(38.dp).clip(RoundedCornerShape(999.dp))
                .background(c.surfaceContainerHigh.copy(alpha = .6f)),
                contentAlignment = Alignment.Center) {
                SvgIcon("chevron", "打开${page.title}", Modifier.size(19.dp),
                    tint = c.onSurfaceVariant)
            }
        }
    }
}

/** 区块头：与主页 YzSectionHeader 同层级（渐变锚点条+titleMedium 粗体），
 *  页边距已由列表 contentPadding 给，不重复垫。 */
@Composable
private fun HtmlSectionHead(title: String, index: String = "") {
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(dev.yingzhou.app.ui.YzSpace.itemGap)) {
        if (index.isNotBlank()) Text(index,
            style = MaterialTheme.typography.titleLarge.copy(fontSize = 24.sp),
            fontWeight = FontWeight.Black,
            color = colors.primary.copy(alpha = .45f), maxLines = 1)
        Text(title,
            style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp),
            fontWeight = FontWeight.Black)
    }
}

@Composable
fun HtmlZoneScreen(onSearch: (String) -> Unit) {
    val context = LocalContext.current
    var imported by remember { mutableStateOf(HtmlPages.imported(context)) }
    var open by remember { mutableStateOf<HtmlPage?>(null) }
    var showUrl by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf<HtmlPage?>(null) }
    // null=未打开；""=登录列表；"quark" 等=定位到具体网盘（fm.pan.login(type)）
    var panLoginType by remember { mutableStateOf<String?>(null) }
    var panLoginRequestId by remember { mutableStateOf(0L) }
    fun requestPanLogin(type: String) { panLoginType = type; panLoginRequestId += 1L }
    var panFiles by remember { mutableStateOf<PanFileRequest?>(null) }
    var panBusy by remember { mutableStateOf(false) }
    var panParents by remember { mutableStateOf<List<PanFileRequest>>(emptyList()) }
    var panError by remember { mutableStateOf("") }
    val zoneScope = rememberCoroutineScope()
    var error by remember { mutableStateOf("") }
    // 网盘登录状态摘要（只读状态，不碰凭据）：入口卡上如实显示已登录几家。
    var panSummary by remember { mutableStateOf("") }
    fun refreshPanSummary() {
        val store = CloudPanStore(context)
        val states = CloudPanLoginMetaStore(context).states(store)
        val logged = states.filter { store.isConfigured(it.provider) }
        panSummary = if (logged.isEmpty()) {
            "未登录任何网盘 · 盘链/Pomo 的网盘资源播放前需先登录"
        } else {
            "已登录 ${logged.size} 家：" +
                logged.joinToString("、") { it.provider.label.removeSuffix("网盘") } +
                " · 点开管理"
        }
    }
    LaunchedEffect(Unit) { refreshPanSummary() }
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) runCatching {
            val name = uri.lastPathSegment?.substringAfterLast('/') ?: "page.html"
            // 先限长读再解码：选错几百 MB 文件不会整份读进内存才发现超限。
            val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                val limit = 8 * 1024 * 1024
                val buf = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    buf.write(chunk, 0, n)
                    require(buf.size() <= limit) { "HTML 文件超过 8MB" }
                }
                buf.toByteArray()
            } ?: error("文件读不出来")
            val html = String(bytes, Charsets.UTF_8)
            require(html.isNotBlank()) { "文件是空的，没有可导入的 HTML" }
            require(html.contains("<", ignoreCase = true)) {
                "这不像 HTML 文件（没有标签），请选 .html 页面" }
            HtmlPages.addFile(context, name, html)
            imported = HtmlPages.imported(context)
        }.onFailure { error = it.message ?: "导入失败" }
    }
    Box(Modifier.fillMaxSize()) {
        val page = open
        if (page != null) {
            HtmlViewer(
                page, onBack = { open = null; refreshPanSummary() }, onSearch = onSearch,
                onPanLogin = { type -> requestPanLogin(type) },
                backEnabled = panLoginType == null && panFiles == null,
                onPanFiles = { panParents = emptyList(); panError = ""; panFiles = it },
            )
        } else {
            if (showUrl) {
                var draft by remember { mutableStateOf("") }
                var urlError by remember { mutableStateOf("") }
                AlertDialog(
                    onDismissRequest = { showUrl = false },
                    title = { Text("添加 HTML 链接") },
                    text = {
                        Column {
                            OutlinedTextField(
                                draft, { draft = it; urlError = "" },
                                label = { Text("https://…/page.html") }, singleLine = true,
                                isError = urlError.isNotBlank(),
                            )
                            if (urlError.isNotBlank()) Text(
                                urlError, color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall)
                            else if (draft.trim().startsWith("http://")) Text(
                                "这是 http 明文链接，页面内容可能被中间人篡改，只添加你信任的地址。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    confirmButton = {
                        TextButton(
                            enabled = draft.isNotBlank(),
                            onClick = {
                                val url = draft.trim()
                                val host = runCatching { Uri.parse(url).host }
                                    .getOrNull().orEmpty()
                                if ((url.startsWith("http://") ||
                                        url.startsWith("https://")) && host.isNotBlank()) {
                                    HtmlPages.addUrl(context, url)
                                    imported = HtmlPages.imported(context)
                                    showUrl = false
                                } else {
                                    urlError = "链接要以 http:// 或 https:// 开头且带域名"
                                }
                            }) { Text("添加") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showUrl = false }) { Text("取消") }
                    },
                )
            }
            Column(Modifier.fillMaxSize()) {
                YzPageHeader(
                    "HTML 专区", "WebHome 页面 · 原生播放与搜索",
                    Modifier.statusBarsPadding(),
                    eyebrow = "专区",
                ) {
                    // 导入/添加是低频管理动作：不在页头占位，收到底部拇指坞。
                }
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = YzSpace.page, end = YzSpace.page, top = 16.dp,
                        bottom = 24.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item(key = "pan-login") {
                        // 网盘登录入口：走已有网盘登录界面/凭据（与设置里同一套）。
                        Box(Modifier.fillMaxWidth().clip(HtmlBow)
                            .background(Brush.linearGradient(listOf(
                                MaterialTheme.colorScheme.primaryContainer
                                    .copy(alpha = .55f),
                                MaterialTheme.colorScheme.surfaceContainerLow
                                    .copy(alpha = .94f))))
                            .border(1.dp, MaterialTheme.colorScheme
                                .outlineVariant.copy(alpha = .42f), HtmlBow)
                            .clickable { requestPanLogin("") }
                            .heightIn(min = 96.dp)) {
                            HtmlWaterLines(Modifier.fillMaxWidth().height(52.dp)
                                .align(Alignment.BottomEnd))
                            Row(
                                Modifier.padding(start = 18.dp, end = 14.dp,
                                    top = 16.dp, bottom = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(50.dp).clip(HtmlBowSmall)
                                    .background(MaterialTheme.colorScheme
                                        .primary.copy(alpha = .18f)),
                                    contentAlignment = Alignment.Center) {
                                    SvgIcon("folder", null, Modifier.size(25.dp),
                                        tint = MaterialTheme.colorScheme.primary)
                                }
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        "网盘登录",
                                        style = MaterialTheme.typography.titleLarge
                                            .copy(fontSize = 21.sp),
                                        fontWeight = FontWeight.Black,
                                    )
                                    Text(
                                        panSummary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Box(Modifier.clip(RoundedCornerShape(999.dp))
                                    .background(MaterialTheme.colorScheme.primary)
                                    .padding(horizontal = 14.dp, vertical = 9.dp)) {
                                    Text(
                                        "去登录",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                    )
                                }
                            }
                        }
                    }
                    item(key = "builtin-head") {
                        HtmlSectionHead("内置页面 · ${HtmlPages.builtin.size}", index = "01")
                    }
                    itemsIndexed(HtmlPages.builtin, key = { _, it -> it.id }) { index, item ->
                        HtmlEntryCard(item, index, onOpen = { open = item })
                    }
                    item(key = "imported-head") {
                        HtmlSectionHead("我的导入 · ${imported.size}", index = "02")
                    }
                    if (imported.isEmpty()) {
                        item(key = "imported-empty") {
                            ZoneGlassCard {
                                Column(Modifier.padding(YzSpace.page),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("还没有导入的页面",
                                        style = MaterialTheme.typography.titleMedium)
                                    Text("导入 .html 文件或添加页面链接后，会出现在这里；只导入你信任的页面。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        OutlinedButton(onClick = { showUrl = true },
                                            modifier = Modifier.weight(1f)
                                                .heightIn(min = 52.dp)) {
                                            Text("添加链接")
                                        }
                                        Button(onClick = {
                                            picker.launch(arrayOf("text/html", "text/*", "*/*"))
                                        }, modifier = Modifier.weight(1.2f)
                                            .heightIn(min = 52.dp)) {
                                            Text("导入文件")
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        itemsIndexed(imported, key = { _, it -> it.id }) { index, item ->
                            HtmlEntryCard(item, HtmlPages.builtin.size + index,
                                onOpen = { open = item },
                                onRemove = { confirmRemove = item })
                        }
                    }
                    item {
                        Text(
                            "页面里的播放会走映舟原生播放器（解析页/分享页先还原直链再播），" +
                                "搜索走原生聚合搜索；跨域请求由 App 代发并自动重试。" +
                                "导入的 HTML 与内置页同等能力，只导入你信任的页面。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                // 底部拇指坞：添加链接靠左、导入文件（主行动）拉宽贴右下，
                // 不再挤在页头右上够不着的位置。回调与原页头完全一致。
                Row(Modifier.fillMaxWidth()
                    .padding(start = YzSpace.page, end = YzSpace.page, top = 8.dp,
                        bottom = 10.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = { showUrl = true },
                        modifier = Modifier.weight(1f).heightIn(min = 54.dp),
                        shape = HtmlBowMirror) { Text("添加链接") }
                    Button(onClick = {
                        picker.launch(arrayOf("text/html", "text/*", "*/*"))
                    }, modifier = Modifier.weight(1.3f).heightIn(min = 54.dp),
                        shape = HtmlBow) { Text("导入文件") }
                }
            }
        }
        confirmRemove?.let { target ->
            AlertDialog(
                onDismissRequest = { confirmRemove = null },
                title = { Text("删除「${target.title}」？") },
                text = { Text("导入的页面文件会一并删除，无法恢复；内置页不受影响。") },
                confirmButton = {
                    TextButton(onClick = {
                        HtmlPages.remove(context, target)
                        imported = HtmlPages.imported(context)
                        confirmRemove = null
                    }) { Text("删除") }
                },
                dismissButton = {
                    TextButton(onClick = { confirmRemove = null }) { Text("取消") }
                },
            )
        }
        if (error.isNotBlank()) AlertDialog(
            onDismissRequest = { error = "" },
            title = { Text("操作未完成") }, text = { Text(error) },
            confirmButton = { TextButton(onClick = { error = "" }) { Text("关闭") } },
        )
        panLoginType?.let { type ->
            // 覆盖层打开已有网盘登录界面：底下页面不销毁，登录完回来状态还在。
            // type 非空时定位到具体网盘并直达其登录对话框，不让用户在列表里找。
            BackHandler { panLoginType = null; refreshPanSummary() }
            Surface(
                Modifier.fillMaxSize()
                    .padding(bottom = dev.yingzhou.app.ui.LocalBottomBarClearance.current),
                color = MaterialTheme.colorScheme.background,
            ) {
                dev.yingzhou.app.ui.settings.CloudPanScreen(
                    onBack = {
                        panLoginType = null
                        refreshPanSummary()
                    },
                    focusProvider = HtmlPanCheckRules.providerOfType(type)
                        .takeIf { it != dev.yingzhou.app.cloudpan.CloudPanProvider.UNKNOWN },
                    focusRequestId = panLoginRequestId,
                )
            }
        }
        panFiles?.let { request ->
            // HTML 内选网盘文件：目录下钻、媒体点播、取消回页面（页面不销毁）。
            AlertDialog(
                onDismissRequest = { if (!panBusy) panFiles = null },
                title = { Text("选择网盘文件") },
                text = {
                    Column {
                        Text(
                            request.parentPath.ifBlank { request.title },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (panBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (panError.isNotBlank()) Text(
                            panError, color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (panParents.isNotEmpty()) TextButton(
                            onClick = {
                                panFiles = panParents.last()
                                panParents = panParents.dropLast(1)
                                panError = ""
                            },
                            enabled = !panBusy,
                        ) { Text("返回上级目录") }
                        if (request.files.isEmpty() && !panBusy) Text(
                            "这个目录是空的，没有文件可选。返回上级或取消后换个分享。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                            items(request.files.size, key = { i -> i.toString() + ":" + request.files[i].path }) { i ->
                                val file = request.files[i]
                                val playable = file.isDir || file.isMedia
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clickable(enabled = !panBusy && playable) {
                                            if (panBusy) return@clickable
                                            panBusy = true
                                            panError = ""
                                            zoneScope.launch {
                                                runCatching {
                                                    val store = CloudPanStore(context)
                                                    when (val result = withContext(Dispatchers.IO) {
                                                        kotlinx.coroutines.withTimeout(30_000) {
                                                            dev.yingzhou.app.cloudpan.CloudPanResolver
                                                                .resolve(request.input, store, file.path)
                                                        }
                                                    }) {
                                                        is dev.yingzhou.app.cloudpan.CloudPanResolver.Result.FileList -> {
                                                            panParents = panParents + request
                                                            panFiles = PanFileRequest(
                                                                request.input, request.title,
                                                                result.files, result.parentPath,
                                                            )
                                                        }
                                                        is dev.yingzhou.app.cloudpan.CloudPanResolver.Result.Playable -> {
                                                            dev.yingzhou.app.push.PushPlayback.play(
                                                                context, result.payload,
                                                                request.input,
                                                                dev.yingzhou.app.push.PushMode.CLOUD,
                                                            )
                                                            panFiles = null
                                                            panParents = emptyList()
                                                        }
                                                    }
                                                }.onFailure {
                                                    panError = if (it is kotlinx.coroutines.TimeoutCancellationException)
                                                        "网盘响应超时（30 秒），检查网络后重试"
                                                    else it.message?.takeIf { m -> m.isNotBlank() }
                                                        ?: "网盘文件打开失败"
                                                }
                                                panBusy = false
                                            }
                                        }
                                        .padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    SvgIcon(
                                        if (file.isDir) "folder" else "globe", null,
                                        Modifier.size(20.dp),
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(file.name, style = MaterialTheme.typography.bodyMedium)
                                        if (!playable) Text(
                                            "非音视频文件，映舟不能播放",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        ) else if (!file.isDir && file.size > 0) Text(
                                            when {
                                                file.size >= 1_073_741_824L ->
                                                    "%.2f GB".format(file.size / 1073741824.0)
                                                file.size >= 1_048_576L ->
                                                    "%.1f MB".format(file.size / 1048576.0)
                                                else -> "%.0f KB".format(file.size / 1024.0)
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (file.isDir) Text(
                                        "打开",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(
                        onClick = { panFiles = null },
                        enabled = !panBusy,
                    ) { Text("取消") }
                },
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun HtmlViewer(
    page: HtmlPage, onBack: () -> Unit, onSearch: (String) -> Unit,
    onPanLogin: (String) -> Unit,
    onPanFiles: (PanFileRequest) -> Unit,
    backEnabled: Boolean = true,
) {
    val context = LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var session by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var loadProgress by remember { mutableStateOf(0) }
    var failed by remember { mutableStateOf("") }
    // 用户主动关闭页面才销毁 WebView；跳播放页时组合退出但保活，
    // 切集还要回调页面 resolver 还原地址（见 HtmlResolverRegistry）。
    var userClosed by remember { mutableStateOf(false) }
    var slimChrome by remember { mutableStateOf(false) }
    var rendererEpoch by remember { mutableStateOf(0) }
    var reloadEpoch by remember { mutableStateOf(0) }
    var loadedKey by remember { mutableStateOf("") }
    fun close() {
        userClosed = true
        runCatching { CookieManager.getInstance().flush() }
        webView?.let { HtmlResolverRegistry.release(it) }
        onBack()
    }
    fun refresh() {
        failed = ""
        loading = true
        if (page.url.isNotBlank() && HtmlPages.html(context, page) == null) {
            // 链接页是预取注入的 data 内容，reload 只会重放旧 HTML，必须重新预取。
            loadedKey = ""
            reloadEpoch++
        } else {
            webView?.reload()
        }
    }
    BackHandler(enabled = backEnabled) {
        val wv = webView
        if (wv != null && wv.canGoBack()) wv.goBack() else close()
    }
    // 根底栏是悬浮 overlay：查看器不留 clearance 时 WebView 底部
    // （播放按钮/页面 toast/失败原因）被底栏挡住点不到也看不见。
    Column(
        Modifier.fillMaxSize()
            .padding(bottom = dev.yingzhou.app.ui.LocalBottomBarClearance.current),
    ) {
        if (slimChrome) {
            // fm.ui.setChrome(edge/immersive)：收起标题栏但保留出口，不把用户困在页面里。
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.weight(1f))
                ZoneHeaderPill("网盘登录", "folder") { onPanLogin("") }
                Spacer(Modifier.width(8.dp))
                YzIconButton("refresh", "刷新", onClick = { refresh() })
                Spacer(Modifier.width(8.dp))
                YzIconButton("close", "关闭", onClick = { close() })
            }
        } else {
            YzPageHeader(page.title, page.subtitle, Modifier.statusBarsPadding(),
                eyebrow = "HTML 专区") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    ZoneHeaderPill("网盘登录", "folder") { onPanLogin("") }
                    YzIconButton("refresh", "刷新", onClick = { refresh() })
                    YzIconButton("close", "关闭", onClick = { close() })
                }
            }
        }
        if (loading) {
            if (loadProgress in 1..99) LinearProgressIndicator(
                progress = { loadProgress / 100f }, Modifier.fillMaxWidth())
            else LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (failed.isNotBlank()) Row(
            Modifier.padding(horizontal = YzSpace.page, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                failed, Modifier.weight(1f),
                color = MaterialTheme.colorScheme.error,
            )
            TextButton(onClick = { refresh() }) { Text("重试") }
        }
        key(rendererEpoch) {
        AndroidView(factory = { ctx ->
            WebView(ctx).apply {
                webView = this
                session = HtmlResolverRegistry.attach(this)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.databaseEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                // 发布页/子站大量 window.open 与 target=_blank：不开多窗口则点击无反应，
                // 统一在当前 WebView 打开（返回键可回），外部 scheme 仍走拦截提示。
                settings.setSupportMultipleWindows(true)
                settings.javaScriptCanOpenWindowsAutomatically = true
                // 导入页与内置页同等桥能力，但不给本地文件/内容访问面。
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                @Suppress("DEPRECATION")
                settings.allowFileAccessFromFileURLs = false
                @Suppress("DEPRECATION")
                settings.allowUniversalAccessFromFileURLs = false
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                // 与 fm.req 默认 UA 一致，页面 fetch 与代发请求不被站点区别对待。
                settings.userAgentString = HtmlReqPolicy.DEFAULT_UA
                runCatching {
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                }
                addJavascriptInterface(
                    HtmlBridge(
                        ctx, { webView }, { session }, onSearch,
                        onPanLogin = { type -> onPanLogin(type) },
                        onPanFiles = onPanFiles,
                        onChrome = { mode -> slimChrome = mode == "edge" || mode == "immersive" },
                    ),
                    "YingzhouHtml",
                )
                webChromeClient = object : WebChromeClient() {
                    override fun onCreateWindow(
                        view: WebView, isDialog: Boolean, isUserGesture: Boolean,
                        resultMsg: android.os.Message,
                    ): Boolean {
                        val transport = resultMsg.obj as? WebView.WebViewTransport
                            ?: return false
                        // 临时 WebView 只接 URL 后转当前页加载并销毁，不留孤儿窗口。
                        val popup = WebView(view.context)
                        popup.webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                v: WebView, request: WebResourceRequest,
                            ): Boolean {
                                val target = request.url.toString()
                                if (target.startsWith("http://") ||
                                    target.startsWith("https://")) {
                                    view.loadUrl(target)
                                }
                                v.post { runCatching { v.destroy() } }
                                return true
                            }
                        }
                        transport.webView = popup
                        resultMsg.sendToTarget()
                        return true
                    }

                    override fun onProgressChanged(view: WebView, newProgress: Int) {
                        loadProgress = newProgress
                        if (newProgress >= 100) loading = false
                    }
                }
                webViewClient = object : WebViewClient() {
                    override fun onPageStarted(
                        view: WebView, url: String?,
                        favicon: android.graphics.Bitmap?,
                    ) {
                        loading = true
                        failed = ""
                        // 链接页/页内跳转：尽早补注入（预取页首屏已有桥，此处幂等）。
                        view.evaluateJavascript(HtmlBridgeScript.JS, null)
                    }

                    override fun onPageFinished(view: WebView, url: String?) {
                        loading = false
                        view.evaluateJavascript(HtmlBridgeScript.JS, null)
                        runCatching { CookieManager.getInstance().flush() }
                    }

                    override fun onRenderProcessGone(
                        view: WebView,
                        detail: android.webkit.RenderProcessGoneDetail,
                    ): Boolean {
                        // 不处理系统会杀整个进程；释放保活并重建 WebView 重新加载。
                        failed = "页面渲染进程已退出，正在重新打开…"
                        HtmlResolverRegistry.release(view)
                        if (webView == view) webView = null
                        loadedKey = ""
                        runCatching { view.destroy() }
                        rendererEpoch++
                        return true
                    }

                    override fun onReceivedSslError(
                        view: WebView,
                        handler: android.webkit.SslErrorHandler,
                        sslError: android.net.http.SslError,
                    ) {
                        // 证书有问题就明说并停下，不静默白屏、更不默认放行。
                        handler.cancel()
                        loading = false
                        failed = "证书校验失败，已停止加载（${sslError.url}）。" +
                            "可能是站点证书过期或网络被劫持，换个网络或地址再试。"
                    }

                    override fun onReceivedHttpError(
                        view: WebView, request: WebResourceRequest,
                        response: android.webkit.WebResourceResponse,
                    ) {
                        if (request.isForMainFrame && response.statusCode >= 400) {
                            loading = false
                            failed = "页面返回 HTTP ${response.statusCode}，" +
                                "地址可能已失效，点重试或换个页面。"
                        }
                    }

                    override fun onReceivedError(
                        view: WebView, request: WebResourceRequest,
                        error: WebResourceError,
                    ) {
                        if (request.isForMainFrame) {
                            loading = false
                            failed = "页面加载失败：${error.description}"
                        }
                    }

                    override fun shouldOverrideUrlLoading(
                        view: WebView,
                        request: WebResourceRequest,
                    ): Boolean {
                        val url = request.url.toString()
                        if (url.startsWith("http://") || url.startsWith("https://") ||
                            url.startsWith("about:") || url.startsWith("data:")
                        ) {
                            return false
                        }
                        val hint = when {
                            url.startsWith("magnet:", true) ->
                                "这是磁力链接，请复制后到「推送播放」里粘贴播放，页面内不能直接播"
                            url.startsWith("ed2k://", true) ->
                                "电驴（ed2k）链接暂不支持，请换磁力链接"
                            url.startsWith("thunder://", true) ->
                                "这是迅雷链接，请复制后到「推送播放」里粘贴，映舟会解出内层地址"
                            url.startsWith("intent:", true) ||
                                url.startsWith("market:", true) ->
                                "已拦截跳转外部 App，留在映舟内观看"
                            else -> "已拦截跳转外部 App（${url.substringBefore(':')}://），留在映舟内观看"
                        }
                        android.widget.Toast.makeText(
                            context, hint, android.widget.Toast.LENGTH_LONG,
                        ).show()
                        return true
                    }
                }
                val html = HtmlPages.html(ctx, page)
                if (html != null) {
                    loadDataWithBaseURL(
                        "https://htmlzone.yingzhou.local/",
                        HtmlBridgeScript.inject(html, page.id), "text/html", "utf-8", null,
                    )
                    loadedKey = page.id
                } else if (page.url.isBlank()) {
                    failed = "页面内容不存在，可能已被删除"
                    loading = false
                }
                // 链接页由下方 LaunchedEffect 预取注入后加载（首屏桥时序）。
            }
        }, modifier = Modifier.fillMaxSize())
        }
    }
    // 链接页预取：注入桥后再加载，首屏脚本就能用 window.fm；
    // 预取失败回退 loadUrl（onPageStarted 补注入），不白屏假装成功。
    LaunchedEffect(webView, page.id, reloadEpoch) {
        val view = webView ?: return@LaunchedEffect
        if (page.url.isBlank() || loadedKey == page.id + ":" + reloadEpoch) {
            return@LaunchedEffect
        }
        if (HtmlPages.html(context, page) != null) return@LaunchedEffect
        loadedKey = page.id + ":" + reloadEpoch
        loading = true
        val cookie = runCatching {
            CookieManager.getInstance().getCookie(page.url)
        }.getOrNull()
        val loaded = if (HtmlLinkLoader.shouldPrefetch(page.url)) {
            HtmlLinkLoader.fetch(page.url, cookie)
        } else {
            null
        }
        if (webView !== view) return@LaunchedEffect
        if (loaded != null) {
            runCatching {
                val cm = CookieManager.getInstance()
                loaded.setCookies.forEach { cm.setCookie(loaded.finalUrl, it) }
                cm.flush()
            }
            view.loadDataWithBaseURL(
                loaded.finalUrl,
                HtmlBridgeScript.inject(loaded.html, page.id),
                "text/html", "utf-8", null,
            )
        } else {
            view.loadUrl(page.url)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            val view = webView
            // 保活中（已起播/待切集解析）不销毁；用户主动关闭才销毁。
            runCatching { CookieManager.getInstance().flush() }
            if (view != null && (userClosed || !HtmlResolverRegistry.isRetained(view))) {
                view.stopLoading()
                view.destroy()
            }
        }
    }
}
