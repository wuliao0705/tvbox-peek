package dev.yingzhou.app.ui.appearance

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.yingzhou.app.diagnostics.HumanError
import dev.yingzhou.app.ui.YzChip
import dev.yingzhou.app.ui.settings.StudioNote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * 网络壁纸库（哥哥 2026-12-26）：国内优先链 360壁纸 → 必应中国 →
 * Wallhaven 海外兜底（SFW、atleast=1920x1080），界面明示当前图源。
 * 点选下载原图，经 AppearanceStore.importWallpaperStream 同一导入链
 * （20MiB 上限、解码缩放、复制进 App 并启用），断网/限流明说不摆假图。
 */
internal data class OnlineWallpaperItem(
    val id: String, val thumb: String, val full: String, val resolution: String)

internal data class WallpaperCategory(
    val label: String, val categories: String, val sorting: String, val query: String = "",
    val cid360: Int = 36,
    // 360 无对应 cid 的分类（风景/城市/星空同 cid=9）走中文关键词搜索，
    // 否则国内源下三个分类列表一模一样、点哪个都一样。
    val query360: String = "")

internal val WALLPAPER_CATEGORIES = listOf(
    WallpaperCategory("热门", "111", "toplist"),
    WallpaperCategory("最新", "111", "date_added"),
    WallpaperCategory("随机", "111", "random"),
    WallpaperCategory("动漫", "010", "toplist", cid360 = 12),
    WallpaperCategory("风景", "100", "toplist", "nature landscape", cid360 = 9, query360 = "风景"),
    WallpaperCategory("城市", "100", "toplist", "city", cid360 = 9, query360 = "城市夜景"),
    WallpaperCategory("星空", "100", "toplist", "space stars", cid360 = 9, query360 = "星空"),
    WallpaperCategory("极简", "100", "toplist", "minimalism", cid360 = 35, query360 = "极简"),
    WallpaperCategory("人物", "001", "toplist", cid360 = 10),
)

/** 纯逻辑 URL 构造（可单测）：搜索词优先于分类预置词。 */
internal fun wallhavenSearchUrl(category: WallpaperCategory, search: String, page: Int): String {
    val q = search.trim().ifBlank { category.query }
    val sb = StringBuilder("https://wallhaven.cc/api/v1/search?categories=")
        .append(category.categories).append("&purity=100&sorting=").append(category.sorting)
        .append("&atleast=1920x1080&page=").append(page.coerceAtLeast(1))
    if (category.sorting == "toplist") sb.append("&topRange=1M")
    if (q.isNotBlank()) sb.append("&q=").append(URLEncoder.encode(q, "UTF-8"))
    return sb.toString()
}

/** 纯逻辑解析（可单测）：只收 https 直链与缩略图，坏条目跳过。 */
internal fun parseWallhaven(json: String): List<OnlineWallpaperItem> {
    val data = JSONObject(json).optJSONArray("data") ?: return emptyList()
    return buildList {
        for (i in 0 until data.length()) {
            val o = data.optJSONObject(i) ?: continue
            val full = o.optString("path")
            val thumb = o.optJSONObject("thumbs")?.optString("large").orEmpty()
                .ifBlank { o.optJSONObject("thumbs")?.optString("small").orEmpty() }
            if (!full.startsWith("https://") || !thumb.startsWith("https://")) continue
            add(OnlineWallpaperItem(o.optString("id"), thumb, full,
                o.optString("resolution")))
        }
    }
}


/** 国内图源一：360壁纸（wallpaper.apc.360.cn，国内直连）。用户搜索词优先，
 * 其次分类中文词（风景/城市/星空/极简），都没有才走 cid 分类列表。 */
internal fun wallpaper360Url(category: WallpaperCategory, search: String, page: Int): String {
    val start = (page.coerceAtLeast(1) - 1) * 24
    val q = search.trim().ifBlank { category.query360 }
    return if (q.isNotBlank())
        "https://wallpaper.apc.360.cn/index.php?c=WallPaper&a=search&kw=" +
            URLEncoder.encode(q, "UTF-8") + "&start=$start&count=24"
    else "https://wallpaper.apc.360.cn/index.php?c=WallPaper&a=getAppsByCategory&cid=" +
        category.cid360 + "&start=$start&count=24"
}
private fun httpsOnly(url: String): String =
    if (url.startsWith("http://")) "https://" + url.removePrefix("http://") else url
internal fun parseWallpaper360(json: String): List<OnlineWallpaperItem> {
    val data = JSONObject(json).optJSONArray("data") ?: return emptyList()
    return buildList {
        for (i in 0 until data.length()) {
            val o = data.optJSONObject(i) ?: continue
            val full = listOf("img_1920_1080","img_1600_900","img_1440_900","img_1366_768","url")
                .firstNotNullOfOrNull { o.optString(it).takeIf { u -> u.startsWith("http") } } ?: continue
            val thumb = listOf("img_1024_768","img_1280_800").firstNotNullOfOrNull {
                o.optString(it).takeIf { u -> u.startsWith("http") } } ?: full
            add(OnlineWallpaperItem("360-" + o.optString("id").ifBlank { full.hashCode().toString() },
                httpsOnly(thumb), httpsOnly(full),
                o.optString("resolution")))
        }
    }
}
/** 国内图源二：必应中国每日壁纸（cn.bing.com，国内直连）。 */
internal fun parseBingWallpaper(json: String): List<OnlineWallpaperItem> {
    val data = JSONObject(json).optJSONArray("images") ?: return emptyList()
    return buildList {
        for (i in 0 until data.length()) {
            val o = data.optJSONObject(i) ?: continue
            val base = o.optString("urlbase"); if (base.isBlank()) continue
            add(OnlineWallpaperItem("bing-" + o.optString("startdate"),
                "https://cn.bing.com$base" + "_640x360.jpg",
                "https://cn.bing.com$base" + "_1920x1080.jpg", "1920x1080"))
        }
    }
}
/** 下载镜像链：原链失败再走图片代理，国内打不开原站也能下。 */
internal fun wallpaperDownloadUrls(full: String): List<String> = listOf(full,
    "https://images.weserv.nl/?url=" + URLEncoder.encode(full.removePrefix("https://"), "UTF-8"))
/** 下载进度文案（纯逻辑）。 */
internal fun wallpaperProgressLabel(done: Long, total: Long): String {
    fun mb(v: Long) = String.format(java.util.Locale.US, "%.1f", v / 1048576.0)
    return if (total > 0) "下载中 ${(done * 100 / total).coerceIn(0,100)}% · ${mb(done)}/${mb(total)} MB"
        else "下载中 ${mb(done)} MB"
}

/** 必应中国每日壁纸 URL：idx 只在 0..7 有效，逐页 +1（旧写法 page2 直接
 * idx=7 再 n=8 越界，返回空或错位）；n=8 与上一页重叠靠合并去重。 */
internal fun bingWallpaperUrl(page: Int): String =
    "https://cn.bing.com/HPImageArchive.aspx?format=js&idx=" +
        (page.coerceAtLeast(1) - 1).coerceIn(0, 7) + "&n=8&mkt=zh-CN"

/** 一页结果 + 真实图源名（界面明示当前走的哪条链，不拿兜底冒充国内直连）。 */
internal data class OnlineWallpaperPage(
    val items: List<OnlineWallpaperItem>, val sourceLabel: String)

/** 合并分页（纯逻辑）：按 id 去重——随机/必应兜底/源站重叠时重复 id
 * 进 LazyGrid key 会直接崩；append=false 时整页替换同样先去重。 */
internal fun mergeWallpaperItems(
    existing: List<OnlineWallpaperItem>, got: List<OnlineWallpaperItem>,
    append: Boolean): List<OnlineWallpaperItem> =
    (if (append) existing + got else got).distinctBy { it.id }

private val wallpaperHttp by lazy {
    OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS).build()
}

private fun httpGetText(url: String): String {
    val req = Request.Builder().url(url)
        .header("User-Agent", "Mozilla/5.0 (Linux; Android) Yingzhou/0.16").build()
    wallpaperHttp.newCall(req).execute().use { resp ->
        if (resp.code == 429) throw IOException("图源限流，稍后再试")
        if (!resp.isSuccessful) throw IOException("图源请求失败（${resp.code}）")
        return resp.body?.string() ?: throw IOException("图源无返回")
    }
}
/** 国内优先链：360壁纸 → 必应中国 → Wallhaven，任一成功即用并带回图源名。
 * 「随机」在国内源没有随机接口，拿到列表后本地打乱，不与热门同序冒充。 */
private suspend fun fetchOnlineWallpapers(
    category: WallpaperCategory, search: String, page: Int): OnlineWallpaperPage =
    withContext(Dispatchers.IO) {
        fun finish(items: List<OnlineWallpaperItem>, label: String) = OnlineWallpaperPage(
            if (category.sorting == "random" && search.isBlank()) items.shuffled() else items,
            label)
        var last: Exception? = null
        // 「最新」在 360 没有按日期排序的接口，与热门同 cid 列表冒充最新
        // 不行：无搜索词时先走必应中国每日图（真按日更新），再 360 兜底。
        val bingFirst = search.isBlank() && category.sorting == "date_added"
        if (bingFirst) runCatching {
            parseBingWallpaper(httpGetText(bingWallpaperUrl(page)))
        }.onSuccess { if (it.isNotEmpty()) return@withContext finish(it, "必应中国 · 国内直连") }
            .onFailure { last = it as? Exception }
        runCatching { parseWallpaper360(httpGetText(wallpaper360Url(category, search, page))) }
            .onSuccess { if (it.isNotEmpty()) return@withContext finish(it, "360壁纸 · 国内直连") }
            .onFailure { last = it as? Exception }
        if (search.isBlank() && !bingFirst) runCatching {
            parseBingWallpaper(httpGetText(bingWallpaperUrl(page)))
        }.onSuccess { if (it.isNotEmpty()) return@withContext finish(it, "必应中国 · 国内直连") }
            .onFailure { last = it as? Exception }
        runCatching { parseWallhaven(httpGetText(wallhavenSearchUrl(category, search, page))) }
            .onSuccess { if (it.isNotEmpty()) return@withContext finish(it, "Wallhaven · 海外兜底") }
            .onFailure { last = it as? Exception }
        throw last ?: IOException("壁纸库暂时没拿到，稍后再试")
    }

@Composable
internal fun OnlineWallpaperSection(snack: SnackbarHostState, fullPage: Boolean = false) {
    val context = LocalContext.current
    val store = remember(context) { AppearanceStore.get(context) }
    val scope = rememberCoroutineScope()
    var category by remember { mutableStateOf(WALLPAPER_CATEGORIES[0]) }
    var search by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf("") }
    var page by remember { mutableIntStateOf(1) }
    var items by remember { mutableStateOf<List<OnlineWallpaperItem>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var applying by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var downloadJob by remember { mutableStateOf<Job?>(null) }
    var downloadCall by remember { mutableStateOf<okhttp3.Call?>(null) }
    var sourceLabel by remember { mutableStateOf<String?>(null) }
    var exhausted by remember { mutableStateOf(false) }
    // 加载代次：切分类/搜索可抢占正在飞的请求，旧结果回来不覆盖新分类
    // （旧写法 loading 时直接 return，分类已切、列表还是旧分类的图）。
    var loadSeq by remember { mutableIntStateOf(0) }

    fun load(cat: WallpaperCategory, q: String, p: Int, append: Boolean) {
        if (append && loading) return
        val seq = ++loadSeq
        loading = true; error = null
        if (!append) exhausted = false
        scope.launch {
            runCatching { fetchOnlineWallpapers(cat, q, p) }
                .onSuccess { got ->
                    if (seq != loadSeq) return@onSuccess
                    val merged = mergeWallpaperItems(items, got.items, append)
                    // 页码只在真拿到新图时推进：失败/空页/全重复不跳页，
                    // 重试与「加载更多」不会悄悄漏掉一页（旧写法先 page++）。
                    if (merged.size > items.size || !append) page = p
                    if (append && merged.size == items.size) exhausted = true
                    items = merged
                    sourceLabel = got.sourceLabel
                    if (got.items.isEmpty() && !append) error = "没有找到壁纸，换个关键词试试"
                }
                .onFailure {
                    if (seq == loadSeq) error = HumanError.describe(it, "壁纸库加载失败")
                }
            if (seq == loadSeq) loading = false
        }
    }
    LaunchedEffect(Unit) { load(category, "", 1, false) }

    DisplayRow(2, "网络壁纸库", "国内直连图源 · 点一张下载并应用",
        dev.yingzhou.app.ui.appGlyph("image")) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(search, { search = it }, Modifier.weight(1f),
                placeholder = { Text("搜索壁纸，如 海边 / anime") }, singleLine = true)
            dev.yingzhou.app.ui.YzPrimaryButton("搜索", onClick = {
                submitted = search; load(category, search, 1, false)
            })
        }
        // 分类横滑胶囊
        androidx.compose.foundation.lazy.LazyRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(WALLPAPER_CATEGORIES.size) { i ->
                val cat = WALLPAPER_CATEGORIES[i]
                YzChip(cat.label, selected = cat == category && submitted.isBlank(), onClick = {
                    category = cat; submitted = ""; search = ""
                    load(cat, "", 1, false)
                })
            }
        }
        when {
            loading && items.isEmpty() -> StudioNote("正在加载壁纸…")
            error != null && items.isEmpty() -> {
                StudioNote(error!!)
                dev.yingzhou.app.ui.YzTonalButton("重试",
                    onClick = { load(category, submitted, page, false) })
            }
            else -> {
                if (applying != null) {
                    val pr = progress
                    Row(Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(pr?.let { wallpaperProgressLabel(it.first, it.second) }
                            ?: "下载中…", Modifier.weight(1f))
                        dev.yingzhou.app.ui.YzTonalButton("取消下载",
                            onClick = {
                                // 阻塞读流不响应协程取消，必须同时掐 OkHttp Call，
                                // 否则点了取消还下完并启用、只弹一句「已取消」。
                                downloadCall?.cancel(); downloadJob?.cancel()
                            })
                    }
                    if (pr != null && pr.second > 0) LinearProgressIndicator(
                        progress = { (pr.first.toFloat() / pr.second).coerceIn(0f, 1f) },
                        Modifier.fillMaxWidth())
                    else LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                LazyVerticalGrid(GridCells.Fixed(3),
                    Modifier.fillMaxWidth().heightIn(max = if (fullPage) 1600.dp else 420.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(items, key = { it.id }) { item ->
                        Box(Modifier.aspectRatio(0.72f)
                            .clip(dev.yingzhou.app.ui.YzShape.prowControl)
                            .clickable(enabled = applying == null) {
                                applying = item.id; progress = 0L to -1L
                                downloadJob = scope.launch {
                                    // 取消时 withContext 直接抛 CancellationException，
                                    // 不接住则 applying 永不复位、界面卡死在下载中。
                                    val result = try {
                                        withContext(Dispatchers.IO) {
                                        runCatching {
                                            var lastErr: Exception? = null
                                            var done = false
                                            for (url in wallpaperDownloadUrls(item.full)) {
                                                currentCoroutineContext().ensureActive()
                                                try {
                                                    val req = Request.Builder().url(url)
                                                        .header("User-Agent",
                                                            "Mozilla/5.0 (Linux; Android) Yingzhou/0.16")
                                                        .build()
                                                    val call = wallpaperHttp.newCall(req)
                                                    withContext(Dispatchers.Main) {
                                                        downloadCall = call }
                                                    call.execute().use { resp ->
                                                        if (!resp.isSuccessful)
                                                            throw IOException("下载失败（${resp.code}）")
                                                        val body = resp.body
                                                            ?: throw IOException("下载无返回")
                                                        val total = body.contentLength()
                                                        // 导入上限 20MiB：超限在下载阶段就停，
                                                        // 不下完整张才报失败白耗流量。
                                                        if (total > 20L * 1024 * 1024)
                                                            throw IOException("图片超过 20 MiB，换一张试试")
                                                        val tmp = File.createTempFile(
                                                            "wp-", ".img", context.cacheDir)
                                                        try {
                                                            var read = 0L
                                                            var reported = -1L
                                                            body.byteStream().use { input ->
                                                                tmp.outputStream().use { out ->
                                                                    val buf = ByteArray(64 * 1024)
                                                                    while (true) {
                                                                        val n = input.read(buf)
                                                                        if (n < 0) break
                                                                        out.write(buf, 0, n); read += n
                                                                        if (read > 20L * 1024 * 1024)
                                                                            throw IOException(
                                                                                "图片超过 20 MiB，换一张试试")
                                                                        // 进度按 256KiB 步进上报，
                                                                        // 不每 64KiB 切主线程重组。
                                                                        if (read - reported >= 256 * 1024) {
                                                                            reported = read
                                                                            val snapshot = read to total
                                                                            withContext(Dispatchers.Main) {
                                                                                progress = snapshot }
                                                                        }
                                                                    }
                                                                }
                                                            }
                                                            withContext(Dispatchers.Main) {
                                                                progress = read to total }
                                                            // 取消若发生在导入前，绝不启用；
                                                            // 导入已开始则以导入结果为准如实报。
                                                            currentCoroutineContext().ensureActive()
                                                            store.importWallpaperStream {
                                                                tmp.inputStream() }.getOrThrow()
                                                        } finally { tmp.delete() }
                                                    }
                                                    done = true; break
                                                } catch (e: Exception) {
                                                    if (e is kotlinx.coroutines.CancellationException) throw e
                                                    // Call 被取消时读流抛 IOException 而非
                                                    // CancellationException，按协程状态判取消，
                                                    // 不再去试镜像链把图又下回来。
                                                    if (!currentCoroutineContext().isActive)
                                                        throw kotlinx.coroutines.CancellationException(
                                                            "已取消下载")
                                                    lastErr = e
                                                }
                                            }
                                            if (!done) throw lastErr ?: IOException("下载失败")
                                        }
                                        }
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        Result.failure(e)
                                    }
                                    withContext(NonCancellable) {
                                        applying = null; progress = null
                                        downloadJob = null; downloadCall = null
                                        snack.currentSnackbarData?.dismiss()
                                        snack.showSnackbar(result.fold(
                                            onSuccess = { "壁纸已下载并启用" },
                                            onFailure = {
                                                if (it is kotlinx.coroutines.CancellationException)
                                                    "已取消下载"
                                                else HumanError.describe(it, "壁纸应用失败") }))
                                    }
                                }
                            }) {
                            AsyncImage(item.thumb, "网络壁纸 ${item.resolution}",
                                Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            if (applying == item.id) {
                                val pr = progress
                                if (pr != null && pr.second > 0)
                                    LinearProgressIndicator(
                                        progress = { (pr.first.toFloat() / pr.second)
                                            .coerceIn(0f, 1f) },
                                        Modifier.fillMaxWidth())
                                else LinearProgressIndicator(Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
                if (error != null) StudioNote(error!!)
                dev.yingzhou.app.ui.YzTonalButton(
                    when {
                        loading -> "加载中…"
                        exhausted -> "没有更多了"
                        else -> "加载更多"
                    },
                    onClick = { load(category, submitted, page + 1, true) },
                    modifier = Modifier.fillMaxWidth(), enabled = !loading && !exhausted)
            }
        }
        StudioNote("图源国内优先：360壁纸 → 必应中国 → Wallhaven 兜底" +
            (sourceLabel?.let { "；当前走的是 $it" } ?: "") +
            "。下载进度可见可取消，下载进 App 后断网也能显示。")
    }
}
