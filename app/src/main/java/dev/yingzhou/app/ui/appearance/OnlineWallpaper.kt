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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * 网络壁纸库（哥哥 2026-12-26）：图源 Wallhaven 公开 API
 * https://wallhaven.cc/api/v1/search —— SFW 内容无需账号/API key，
 * categories 100通用/010动漫/001人物，purity 固定 100（只 SFW），
 * sorting toplist/date_added/random，q 关键词搜索，每页 24 张，
 * atleast=1920x1080 只收高画质原图（哥哥 2026-12-26：画质风格都要好）。
 * 点选下载原图 path，经 AppearanceStore.importWallpaperStream 同一导入链
 * （20MiB 上限、解码缩放、复制进 App 并启用），断网/限流明说不摆假图。
 */
internal data class OnlineWallpaperItem(
    val id: String, val thumb: String, val full: String, val resolution: String)

internal data class WallpaperCategory(
    val label: String, val categories: String, val sorting: String, val query: String = "")

internal val WALLPAPER_CATEGORIES = listOf(
    WallpaperCategory("热门", "111", "toplist"),
    WallpaperCategory("最新", "111", "date_added"),
    WallpaperCategory("随机", "111", "random"),
    WallpaperCategory("动漫", "010", "toplist"),
    WallpaperCategory("风景", "100", "toplist", "nature landscape"),
    WallpaperCategory("城市", "100", "toplist", "city"),
    WallpaperCategory("星空", "100", "toplist", "space stars"),
    WallpaperCategory("极简", "100", "toplist", "minimalism"),
    WallpaperCategory("人物", "001", "toplist"),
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

private val wallpaperHttp by lazy {
    OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS).build()
}

private suspend fun fetchOnlineWallpapers(
    category: WallpaperCategory, search: String, page: Int): List<OnlineWallpaperItem> =
    withContext(Dispatchers.IO) {
        val req = Request.Builder().url(wallhavenSearchUrl(category, search, page))
            .header("User-Agent", "Yingzhou/0.16 (Android wallpaper library)").build()
        wallpaperHttp.newCall(req).execute().use { resp ->
            if (resp.code == 429) throw IOException("图源限流，稍后再试")
            if (!resp.isSuccessful) throw IOException("图源请求失败（${resp.code}）")
            parseWallhaven(resp.body?.string() ?: throw IOException("图源无返回"))
        }
    }

@Composable
internal fun OnlineWallpaperSection(snack: SnackbarHostState) {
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

    fun load(cat: WallpaperCategory, q: String, p: Int, append: Boolean) {
        if (loading) return
        loading = true; error = null
        scope.launch {
            runCatching { fetchOnlineWallpapers(cat, q, p) }
                .onSuccess { got ->
                    items = if (append) items + got else got
                    if (got.isEmpty() && !append) error = "没有找到壁纸，换个关键词试试"
                }
                .onFailure { error = HumanError.describe(it, "壁纸库加载失败") }
            loading = false
        }
    }
    LaunchedEffect(Unit) { load(category, "", 1, false) }

    DisplayRow(2, "网络壁纸库", "Wallhaven 公开图源 · 点一张下载并应用",
        dev.yingzhou.app.ui.appGlyph("image")) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(search, { search = it }, Modifier.weight(1f),
                placeholder = { Text("搜索壁纸，如 海边 / anime") }, singleLine = true)
            dev.yingzhou.app.ui.YzPrimaryButton("搜索", onClick = {
                submitted = search; page = 1; load(category, search, 1, false)
            }, enabled = !loading)
        }
        // 分类横滑胶囊
        androidx.compose.foundation.lazy.LazyRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(WALLPAPER_CATEGORIES.size) { i ->
                val cat = WALLPAPER_CATEGORIES[i]
                YzChip(cat.label, selected = cat == category && submitted.isBlank(), onClick = {
                    category = cat; submitted = ""; search = ""; page = 1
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
                LazyVerticalGrid(GridCells.Fixed(3),
                    Modifier.fillMaxWidth().heightIn(max = 420.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(items, key = { it.id }) { item ->
                        Box(Modifier.aspectRatio(0.72f)
                            .clip(dev.yingzhou.app.ui.YzShape.prowControl)
                            .clickable(enabled = applying == null) {
                                applying = item.id
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        runCatching {
                                            val req = Request.Builder().url(item.full)
                                                .header("User-Agent",
                                                    "Yingzhou/0.16 (Android wallpaper library)")
                                                .build()
                                            val resp = wallpaperHttp.newCall(req).execute()
                                            if (!resp.isSuccessful) {
                                                resp.close()
                                                throw IOException("下载失败（${resp.code}）")
                                            }
                                            store.importWallpaperStream {
                                                resp.body?.byteStream()
                                            }.getOrThrow()
                                            resp.close()
                                        }
                                    }
                                    applying = null
                                    snack.currentSnackbarData?.dismiss()
                                    snack.showSnackbar(result.fold(
                                        onSuccess = { "壁纸已下载并启用" },
                                        onFailure = {
                                            HumanError.describe(it, "壁纸应用失败") }))
                                }
                            }) {
                            AsyncImage(item.thumb, "网络壁纸 ${item.resolution}",
                                Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            if (applying == item.id) LinearProgressIndicator(
                                Modifier.fillMaxWidth())
                        }
                    }
                }
                if (error != null) StudioNote(error!!)
                dev.yingzhou.app.ui.YzTonalButton(
                    if (loading) "加载中…" else "加载更多",
                    onClick = { page += 1; load(category, submitted, page, true) },
                    modifier = Modifier.fillMaxWidth(), enabled = !loading)
            }
        }
        StudioNote("图源 Wallhaven（wallhaven.cc）公开 API，只取 SFW 内容；" +
            "点选后原图下载进 App 并启用，之后断网也能显示。")
    }
}
