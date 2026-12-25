package dev.yingzhou.app.ui.reader

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.reader.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged

@Composable
internal fun ReaderImagePages(item: PlaybackItem, document: ResolvedDocument.Images,
    settings: ReaderProgressStore.Settings, store: ReaderProgressStore, repo: ReaderRepository,
    entryAtEnd: Boolean = false, controlsVisible: Boolean = false, onToggleControls: () -> Unit = {},
    onPreviousChapter: () -> Unit = {}, onNextChapter: () -> Unit = {},
    onProgress: (Int, Int) -> Unit = { _, _ -> }, jumpPage: Int = 0, onJumpHandled: () -> Unit = {}) {
    val pages = document.pages
    if (pages.isEmpty()) { dev.yingzhou.app.ui.EmptyBlock("本话没有图片", "换一话看看，或检查书源的图片地址。"); return }
    val initial = remember(item.identity) { if (entryAtEnd) ReaderProgressStore.Position(pages.lastIndex) else store.position(item) }
    var active by remember(item.identity) { mutableStateOf(initial.copy(index = initial.index.coerceIn(pages.indices))) }
    val currentPosition = rememberUpdatedState(active)
    DisposableEffect(item.identity) { onDispose { store.save(item, currentPosition.value) } }
    val toggle = rememberUpdatedState(onToggleControls)
    val previous = rememberUpdatedState(onPreviousChapter)
    val next = rememberUpdatedState(onNextChapter)
    key(settings.horizontal) {
        val list = rememberLazyListState(active.index, active.offset)
        val pager = rememberPagerState(initialPage = active.index, pageCount = { pages.size })
        val scope = rememberCoroutineScope()
        val zoomed = remember { mutableStateMapOf<Int, Boolean>() }
        val current = if (settings.horizontal) pager.currentPage else list.firstVisibleItemIndex.coerceIn(pages.indices)
        val move: (Int) -> Unit = { delta ->
            val target = current + delta
            when {
                target < 0 -> previous.value()
                target > pages.lastIndex -> next.value()
                else -> scope.launch { if (settings.horizontal) pager.animateScrollToPage(target) else list.animateScrollToItem(target) }
            }
        }
        val moveNow = rememberUpdatedState(move)
        LaunchedEffect(item.identity, settings.horizontal) {
            snapshotFlow { if (settings.horizontal) ReaderProgressStore.Position(pager.currentPage)
                else ReaderProgressStore.Position(list.firstVisibleItemIndex.coerceIn(pages.indices), list.firstVisibleItemScrollOffset) }
                .distinctUntilChanged().collect { active = it; store.save(item, it); onProgress(it.index + 1, pages.size) }
        }
        // 漫画懒加载（哥哥 2026-12-26：不要一次性加载完会卡）：只载当前页，
        // 邻页顺序预取 下1→上1→下2（不并发抢当前页带宽），滚动/翻页即取消
        // 旧预取；解码尺寸与缓存上限在 ReaderImageCache（宽≤2048、像素≤800万，
        // 内存28MB/字节12MB/磁盘96MB LRU）。LazyColumn/HorizontalPager 本身
        // 只组合可见页，整话图片从不一次全载。
        LaunchedEffect(item.sourceKey, item.identity, current, pages) {
            delay(180)
            listOf(current + 1, current - 1, current + 2)
                .filter { it in pages.indices }.forEach { index ->
                    try { repo.imageBitmap(item, pages[index], prefetch = true) }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { /* Visible page retains its normal error/retry UI. */ }
                }
        }
        LaunchedEffect(jumpPage) {
            if (jumpPage > 0) {
                val target = (jumpPage - 1).coerceIn(pages.indices)
                if (settings.horizontal) pager.scrollToPage(target) else list.scrollToItem(target)
                onJumpHandled()
            }
        }
        val tap: (Float, Float) -> Unit = { x, width ->
            if (!settings.horizontal || x in width * .3f..width * .7f) toggle.value()
            else moveNow.value(if (x < width / 2) -1 else 1)
        }
        Box(Modifier.fillMaxSize()) {
            if (settings.horizontal) HorizontalPager(state = pager, beyondViewportPageCount = 0,
                userScrollEnabled = zoomed[current] != true,
                modifier = Modifier.fillMaxSize().readerEdgeSwipe(pages,
                    atStart = { pager.currentPage == 0 && zoomed[pager.currentPage] != true }, atEnd = { pager.currentPage == pages.lastIndex && zoomed[pager.currentPage] != true },
                    previous = { previous.value() }, next = { next.value() })) { index ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    ReaderImage(item, pages[index], index, repo, true, tap) { zoomed[index] = it }
                }
            } else LazyColumn(state = list, userScrollEnabled = zoomed.values.none { it }, modifier = Modifier.fillMaxSize()) {
                itemsIndexed(pages, key = { index, _ -> index }) { index, url -> ReaderImage(item, url, index, repo, false, tap) { zoomed[index] = it } }
                item { Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    TextButton(onClick = onPreviousChapter, modifier = Modifier.heightIn(min = 48.dp)) { Text("上一话") }
                    TextButton(onClick = onNextChapter, modifier = Modifier.heightIn(min = 48.dp)) { Text("下一话") }
                } }
            }
            if (!controlsVisible) Surface(Modifier.align(Alignment.BottomEnd).padding(12.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = .85f), shape = MaterialTheme.shapes.small) {
                TextButton(onClick = { toggle.value() }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) {
                    Text("${current + 1} / ${pages.size}", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun ReaderImage(item: PlaybackItem, url: String, index: Int, repo: ReaderRepository,
    horizontal: Boolean, onTap: (Float, Float) -> Unit, onZoom: (Boolean) -> Unit) {
    var bitmap by remember(item.identity, url, index) { mutableStateOf<Bitmap?>(null) }
    var error by remember(item.identity, url, index) { mutableStateOf<String?>(null) }
    var retry by remember(item.identity, url, index) { mutableIntStateOf(0) }
    var zoom by remember(item.identity, url, index) { mutableFloatStateOf(1f) }
    var pan by remember(item.identity, url, index) { mutableStateOf(Offset.Zero) }
    val tap = rememberUpdatedState(onTap)
    val reportZoom = rememberUpdatedState(onZoom)
    LaunchedEffect(zoom) { reportZoom.value(zoom > 1.01f) }
    DisposableEffect(item.identity, url, index) { onDispose { reportZoom.value(false) } }
    LaunchedEffect(item.identity, url, index, retry) {
        error = null; bitmap = null; zoom = 1f; pan = Offset.Zero
        try {
            bitmap = repo.imageBitmap(item, url)
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = imageDiagnostic(e) }
    }
    val image = bitmap
    if (image == null) {
        // Failed items remain compact instead of filling the strip with repeated blank giant cards.
        Column(Modifier.fillMaxWidth().heightIn(min = 108.dp).padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            if (error != null) {
                Text("第 ${index + 1} 张加载失败", style = MaterialTheme.typography.titleSmall)
                Text(error.orEmpty(), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                TextButton(onClick = { repo.invalidateImage(item, url); retry++ },
                        modifier = Modifier.heightIn(min = 48.dp)) { Text("重试本张") }
            } else {
                dev.yingzhou.app.ui.YzLoadingSpinner(size = 24.dp)
                Text("正在加载第 ${index + 1} 张", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelMedium)
            }
            if (horizontal) TextButton(onClick = { tap.value(1f, 2f) },
                        modifier = Modifier.heightIn(min = 48.dp)) { Text("显示菜单") }
        }
    } else Box((if (horizontal) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(image.width.toFloat() / image.height))
        .graphicsLayer { clip = true }
        .pointerInput(item.identity, url) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                var multi = false
                var moved = false
                do {
                    val event = awaitPointerEvent()
                    val changes = event.changes
                    val fingers = changes.count { it.pressed }
                    val delta = event.calculatePan()
                    if (fingers >= 2) {
                        multi = true
                        zoom = (zoom * event.calculateZoom()).coerceIn(1f, 5f)
                    }
                    if (fingers >= 2 || zoom > 1.01f) {
                        val maxX = size.width * (zoom - 1f) / 2
                        val maxY = size.height * (zoom - 1f) / 2
                        pan = Offset((pan.x + delta.x).coerceIn(-maxX, maxX), (pan.y + delta.y).coerceIn(-maxY, maxY))
                        if (fingers > 0) changes.forEach { it.consume() }
                    }
                    changes.firstOrNull { it.id == down.id }?.let {
                        if ((it.position - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
                    }
                } while (changes.any { it.pressed })
                if (!multi && !moved) tap.value(down.position.x, size.width.toFloat())
            }
        }) {
        Image(image.asImageBitmap(), contentDescription = "第 ${index + 1} 张",
            contentScale = if (horizontal) ContentScale.Fit else ContentScale.FillWidth,
            modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y })
        if (zoom > 1.01f) Surface(Modifier.align(Alignment.TopEnd).padding(8.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = .9f), shape = MaterialTheme.shapes.small) {
            TextButton(onClick = { zoom = 1f; pan = Offset.Zero },
                        modifier = Modifier.heightIn(min = 48.dp)) { Text("${String.format(java.util.Locale.US, "%.1f", zoom)}× 复位") }
        }
    }
}

/** Repository messages contain no URLs; unexpected exception messages may contain signed credentials. */
internal fun imageDiagnostic(error: Exception): String = when (error) {
    is ReaderException -> {
        // 本地路径不露出：错误信息里的 /data/user/0/... 抹掉再显示。
        val message = error.message.orEmpty()
            .replace(Regex("/data/\\S+"), "本地文件").take(180)
        when {
            "HTTP 401" in message || "HTTP 403" in message -> "$message；可重试本话刷新源地址"
            "HTTP 404" in message -> "$message；该图片可能已移除，可跳过本张"
            "HTTP 429" in message -> "$message；请求过于频繁，请稍后重试"
            "不是可识别图片" in message -> "$message；源可能返回了网页或未解密内容，可刷新本话"
            else -> message.ifBlank { "图片内容不可用，可重试或跳过本张" }
        }
    }
    is java.net.SocketTimeoutException -> "图片请求超时，请重试本张或切换网络"
    is javax.net.ssl.SSLException -> "图片站点 TLS 连接失败，请检查网络或切换来源"
    is java.net.UnknownHostException -> "图片域名无法解析，请检查网络后重试"
    is java.io.IOException -> "图片连接中断，请重试本张"
    else -> "图片处理失败（${error.javaClass.simpleName.take(40)}），可重试或跳过本张"
}
