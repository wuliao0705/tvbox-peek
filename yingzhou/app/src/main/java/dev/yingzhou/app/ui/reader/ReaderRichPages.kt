package dev.yingzhou.app.ui.reader

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.view.MotionEvent
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.reader.*
import dev.yingzhou.app.reader.legado.account.ReadingActions
import kotlinx.coroutines.*
import org.json.JSONObject
import android.util.Base64
import kotlinx.coroutines.flow.collectLatest
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * Local, source-owned rich chapter only. The sole JS interface accepts a document nonce and a
 * registered action ID, never a script/URL. Progress is sanitized DOM-text UTF-16, not text offset.
 * Pass the exact effectiveItem (including refreshed data) and the parent's ReaderUiPreferences.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun ReaderRichPages(
    item: PlaybackItem,
    settings: ReaderProgressStore.Settings,
    paged: Boolean,
    auto: Boolean = false,
    speed: Int = 32,
    zones: List<InkAction> = InkReaderRules.defaultZones,
    onAction: (InkAction) -> Unit = {},
    onPreviousChapter: () -> Unit = {},
    onNextChapter: () -> Unit = {},
    onProgress: (Int, Int, Float) -> Unit = { _, _, _ -> },
    seekFraction: Float? = null,
    onSeekHandled: () -> Unit = {},
    onStop: () -> Unit = {},
    ui: ReaderUiPreferences? = null,
    repo: ReaderRepository? = null,
    html: String = item.data.html,
    actions: String = item.data.actions,
    entryAtEnd: Boolean = false,
    incomplete: Boolean = false,
    pageJump: Int = 0,
    onPageJumpHandled: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val preferences = ui ?: remember(context) { ReaderUiPreferences(context) }
    val repository = repo ?: remember { ReaderRepository() }
    val density = LocalDensity.current
    val owner = LocalLifecycleOwner.current
    // A content/settings recompose does not recreate the WebView or its native interface.
    // Key by chapter identity + content, not the whole PlaybackItem: a refreshed item
    // object for the same chapter must not recreate the session and re-read the
    // debounced offset before the old session's dispose-flush has saved it.
    val document = remember(item.identity, html, actions) { ReaderRichMarkup.prepare(html, actions, ReaderRichMarkup.chapterBaseUrl(item)) }
    val session = remember(item.identity, document, preferences) {
        RichReaderSession(item, document, preferences, if (entryAtEnd) document.textLength else preferences.richOffset(item) ?: 0)
    }
    SideEffect { session.item = item }
    var rendererEpoch by remember(session) { mutableIntStateOf(0) }
    var page by remember(session) { mutableIntStateOf(1) }
    var pages by remember(session) { mutableIntStateOf(1) }
    var fraction by remember(session) { mutableFloatStateOf(0f) }
    val callback = rememberUpdatedState(RichCallbacks(onAction, onPreviousChapter, onNextChapter, onProgress,
        onSeekHandled, onStop, zones, auto))
    val ink = MaterialTheme.colorScheme.onBackground.toArgb()
    val accent = MaterialTheme.colorScheme.primary.toArgb()
    val style = remember(settings, paged, density.fontScale, ink, accent) {
        // 与排版面板/纯文本页同口径（字号 14~40、行距 1.0~2.8），
        // 不再在富文本页悄悄截断用户设定，同一本书两种正文两种字号。
        JSONObject().put("size", settings.size.coerceIn(14f, 40f) * density.fontScale)
            .put("spacing", settings.spacing.coerceIn(1.0f, 2.8f)).put("serif", settings.serif)
            .put("paged", paged).put("ink", rgb(ink)).put("accent", rgb(accent))
            .put("para", settings.paragraphSpacing).put("letter", settings.letterSpacing)
            .put("weight", settings.fontWeight).put("indent", settings.indent)
            .put("margin", settings.marginDp).toString()
    }
    DisposableEffect(session, owner) {
        session.alive.set(true)
        session.events = { p, total, f ->
            page = p; pages = total; fraction = f
            callback.value.progress(p, total, f)
        }
        session.callbacks = { callback.value }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> { session.started = true; session.web?.onResume() }
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    session.started = false
                    session.web?.evaluateJavascript("window.YZReader&&YZReader.pause()", null)
                    session.web?.onPause(); session.flush(); callback.value.stop()
                }
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        session.started = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            session.alive.set(false); session.started = false; session.flush()
            session.web?.let { web ->
                web.removeJavascriptInterface(RICH_BRIDGE)
                web.stopLoading(); web.onPause(); web.webViewClient = WebViewClient()
                web.removeAllViews(); web.destroy()
            }
            session.web = null
        }
    }
    LaunchedEffect(session) {
        snapshotFlow { session.anchor }.collectLatest { delay(300); session.flush() }
    }
    // 音量键翻页（富文本）：目标页换算比例 seek，与纯文本同口径。
    LaunchedEffect(pageJump) {
        if (pageJump > 0) {
            val target = pageJump.coerceIn(1, pages.coerceAtLeast(1))
            session.seek(if (pages > 1) (target - 1f) / (pages - 1) else 0f)
            onPageJumpHandled()
        }
    }
    LaunchedEffect(session, document.images) {
        // Bounded concurrent image work uses the original reader channel, source lease and headers.
        supervisorScope {
            val semaphore = kotlinx.coroutines.sync.Semaphore(3)
            document.images.forEach { (id, url) -> launch {
                semaphore.acquire()
                try {
                    val bytes = repository.image(item, url)
                    ensureActive()
                    if (session.alive.get()) session.images[id] = "data:${imageMime(bytes)};base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { if (session.alive.get()) session.images[id] = "" }
                finally { semaphore.release() }
            } }
        }
    }
    Column(modifier.fillMaxSize()) {
        // The WebView's own laid-out size is the pagination viewport. If insets settle,
        // the folio row toggles or the device rotates after the first configure, the
        // columns must reflow at the new height instead of staying frozen at the
        // initial (possibly half-height) one with the lower half blank.
        key(session, rendererEpoch) { AndroidView(modifier = Modifier.weight(1f).fillMaxWidth()
            .onSizeChanged { session.viewportResized(it.width, it.height) },
            factory = { viewContext ->
            WebView(viewContext).apply {
                session.web = this
                setBackgroundColor(AndroidColor.TRANSPARENT)
                isVerticalScrollBarEnabled = false; isHorizontalScrollBarEnabled = false
                this.settings.javaScriptEnabled = true
                this.settings.domStorageEnabled = false; this.settings.databaseEnabled = false
                this.settings.allowFileAccess = false; this.settings.allowContentAccess = false
                @Suppress("DEPRECATION")
                this.settings.allowFileAccessFromFileURLs = false
                @Suppress("DEPRECATION")
                this.settings.allowUniversalAccessFromFileURLs = false
                this.settings.blockNetworkLoads = true
                this.settings.javaScriptCanOpenWindowsAutomatically = false
                this.settings.setSupportMultipleWindows(false)
                this.settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                this.settings.cacheMode = WebSettings.LOAD_NO_CACHE
                this.settings.builtInZoomControls = false; this.settings.displayZoomControls = false
                this.settings.mediaPlaybackRequiresUserGesture = true
                @Suppress("DEPRECATION")
                this.settings.saveFormData = false
                this.settings.textZoom = 100
                android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                addJavascriptInterface(RichBridge(session), RICH_BRIDGE)
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                    @Deprecated("Legacy navigation is also blocked")
                    override fun shouldOverrideUrlLoading(view: WebView, url: String?) = true
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) =
                        WebResourceResponse("text/plain", "UTF-8", "".byteInputStream())
                    override fun onRenderProcessGone(
                        view: WebView, detail: android.webkit.RenderProcessGoneDetail,
                    ): Boolean {
                        // 不处理系统会杀整个进程；保留锚点重建 WebView 重新渲染本章。
                        session.resetForRenderer()
                        if (session.web === view) session.web = null
                        runCatching {
                            view.removeJavascriptInterface(RICH_BRIDGE)
                            view.destroy()
                        }
                        rendererEpoch++
                        return true
                    }
                    override fun onPageFinished(view: WebView, url: String?) {
                        if (!session.alive.get() || session.web !== view || url != RICH_ORIGIN) return
                        session.ready = true
                        session.renderStyle = "" // force one initial configure, not another load
                        session.configure(style)
                        session.applyPendingSeek()
                        session.deliverImages()
                    }
                }
                var downX = 0f; var downY = 0f
                var moved = false; var multi = false
                val touchSlop = android.view.ViewConfiguration.get(viewContext).scaledTouchSlop
                setOnTouchListener { _, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            downX = event.x; downY = event.y; moved = false; multi = false
                            // A DOM call must follow a real touch in this WebView, on this chapter.
                            session.touchUntil = android.os.SystemClock.uptimeMillis() + 1500
                        }
                        MotionEvent.ACTION_POINTER_DOWN -> multi = true
                        MotionEvent.ACTION_MOVE -> if (abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop) moved = true
                        MotionEvent.ACTION_UP -> {
                            val dx = event.x - downX; val dy = event.y - downY
                            if (!multi && moved && abs(dx) > touchSlop * 3 && abs(dx) > abs(dy) * 1.25f) {
                                session.move(if (dx > 0) -1 else 1); performClick()
                            }
                            session.touchUntil = android.os.SystemClock.uptimeMillis() + if (!moved && !multi) 1500 else 0
                        }
                        MotionEvent.ACTION_CANCEL -> session.touchUntil = 0
                    }
                    false // WebView retains text selection and native vertical scrolling.
                }
                loadDataWithBaseURL(RICH_ORIGIN, richPage(document, session.nonce), "text/html", "UTF-8", null)
            }
        }, update = {
            session.configure(style)
            if (seekFraction != null && seekFraction.isFinite()) session.seek(seekFraction.coerceIn(0f, 1f))
            session.setAuto(auto && !paged && session.started, speed.coerceIn(12, 72))
            // Delivery uses only IDs from prepare(); image URL/headers never enter the DOM.
            session.images.size // observable map: update when an image completes
            session.deliverImages()
        }) }
        val count = item.groups.getOrNull(item.groupIndex)?.episodes?.size ?: 0
        if (settings.infoVisible) InkFolio(page, pages, InkReaderRules.bookProgress(item.episodeIndex, count, fraction), incomplete, auto)
    }
}

private const val RICH_BRIDGE = "YingzhouRich"
private const val RICH_ORIGIN = "https://yingzhou-rich.invalid/"
private fun rgb(value: Int) = "#%06x".format(value and 0xffffff)
private fun imageMime(bytes: ByteArray): String = when {
    bytes.size > 3 && bytes[0] == 0xff.toByte() -> "image/jpeg"
    bytes.size > 3 && bytes[0] == 0x89.toByte() -> "image/png"
    bytes.size > 3 && bytes[0] == 'G'.code.toByte() -> "image/gif"
    bytes.size > 12 && String(bytes, 8, 4, Charsets.US_ASCII) in setOf("avif", "avis") -> "image/avif"
    else -> "image/webp"
}
private data class RichCallbacks(val action: (InkAction) -> Unit, val previous: () -> Unit, val next: () -> Unit,
    val progress: (Int, Int, Float) -> Unit, val seekHandled: () -> Unit, val stop: () -> Unit,
    val zones: List<InkAction>, val auto: Boolean)

private class RichReaderSession(var item: PlaybackItem, val document: ReaderRichDocument,
    private val preferences: ReaderUiPreferences, initial: Int) {
    val nonce = UUID.randomUUID().toString().replace("-", "")
    val alive = AtomicBoolean(true)
    var started = true
    var web: WebView? = null
    var ready = false
    var anchor by mutableIntStateOf(initial.coerceIn(0, document.textLength))
    var touchUntil = 0L
    var renderStyle = ""
    private var autoConfig = ""
    var pendingSeek: Float? = null
    private var lastSeek: Float? = null
    val images = mutableStateMapOf<String, String>()
    private val delivered = mutableSetOf<String>()
    private var lastAction = 0L
    val context = ReaderRichMarkup.actionContext(item)
    var events: (Int, Int, Float) -> Unit = { _, _, _ -> }
    var callbacks: () -> RichCallbacks = { error("Disposed reader") }
    fun flush() { preferences.saveRichOffset(item, anchor) }
    /** 渲染进程退出后重建 WebView 前重置一次性状态，锚点/已下载图片保留。 */
    fun resetForRenderer() {
        ready = false
        renderStyle = ""
        autoConfig = ""
        lastSeek = null
        delivered.clear()
    }
    fun js(code: String) { if (alive.get() && ready) web?.evaluateJavascript(code, null) }
    fun configure(style: String) {
        if (!ready || renderStyle == style) return
        renderStyle = style; autoConfig = ""
        js("YZReader.configure($style,$anchor)")
    }
    fun move(delta: Int) { js("YZReader.move(${delta.coerceIn(-1, 1)})") }
    private var lastViewportWidth = 0
    private var lastViewportHeight = 0
    fun viewportResized(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        val first = lastViewportWidth == 0
        if (width == lastViewportWidth && height == lastViewportHeight) return
        lastViewportWidth = width; lastViewportHeight = height
        // First layout is picked up by the initial configure; later changes reflow
        // (debounced in JS, anchor preserved) at the settled viewport height.
        if (ready && !first) js("YZReader.reflow()")
    }
    fun seek(fraction: Float) {
        if (lastSeek == fraction) return
        lastSeek = fraction; pendingSeek = fraction; applyPendingSeek()
    }
    fun applyPendingSeek() {
        val f = pendingSeek ?: return
        if (!ready) return
        pendingSeek = null
        js("YZReader.seek($f)")
        callbacks().seekHandled()
        // Parent clears its request; allow a later identical explicit seek.
        web?.post { lastSeek = null }
    }
    fun setAuto(enabled: Boolean, speed: Int) {
        val config = "$enabled,$speed"
        if (!ready || autoConfig == config) return
        autoConfig = config; js("YZReader.auto($enabled,$speed)")
    }
    fun deliverImages() {
        if (!ready || !alive.get()) return
        images.forEach { (id, data) -> if (delivered.add(id)) js("YZReader.image(${JSONObject.quote(id)},${JSONObject.quote(data)})") }
    }
    fun action(id: String) {
        if (!alive.get() || !started || item.sourceKind != "LEGADO") return
        val now = android.os.SystemClock.uptimeMillis()
        if (now > touchUntil || now - lastAction < 400) return
        val script = document.scripts[id] ?: return
        lastAction = now
        ReadingActions.launch(item.sourceId, script, context)
    }
    fun edge(delta: Int) {
        if (!started) return
        val count = item.groups.getOrNull(item.groupIndex)?.episodes?.size ?: 0
        if (delta < 0 && item.episodeIndex > 0) callbacks().previous()
        else if (delta > 0 && item.episodeIndex + 1 < count) callbacks().next()
    }
}

/** No return values, script strings, browser access, cookie APIs, files or network APIs. */
private class RichBridge(private val session: RichReaderSession) {
    private fun post(nonce: String, block: () -> Unit) {
        if (nonce != session.nonce || !session.alive.get()) return
        session.web?.post { if (session.alive.get()) block() }
    }
    @JavascriptInterface fun action(nonce: String, id: String) {
        if (id.length <= 12) post(nonce) { session.action(id) }
    }
    @JavascriptInterface fun position(nonce: String, offset: Int, page: Int, pages: Int, fraction: Double) {
        if (!fraction.isFinite() || pages !in 1..100000 || page !in 1..pages) return
        post(nonce) {
            session.anchor = offset.coerceIn(0, session.document.textLength)
            session.events(page, pages, fraction.toFloat().coerceIn(0f, 1f))
        }
    }
    @JavascriptInterface fun tap(nonce: String, zone: Int) = post(nonce) {
        if (!session.started || android.os.SystemClock.uptimeMillis() > session.touchUntil) return@post
        val cb = session.callbacks()
        if (cb.auto) cb.stop() else when (val action = cb.zones.getOrNull(zone) ?: InkAction.MENU) {
            InkAction.PREV -> session.move(-1)
            InkAction.NEXT -> session.move(1)
            else -> cb.action(action)
        }
    }
    @JavascriptInterface fun edge(nonce: String, delta: Int) = post(nonce) {
        if (delta in setOf(-1, 1) && android.os.SystemClock.uptimeMillis() <= session.touchUntil) session.edge(delta)
    }
    @JavascriptInterface fun stop(nonce: String) = post(nonce) { session.callbacks().stop() }
}

/** Fixed app bootstrap only; source bytes occur exclusively inside the sanitized #book element. */
internal fun richPage(document: ReaderRichDocument, nonce: String): String = """
<!doctype html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'nonce-$nonce'; style-src 'unsafe-inline'; img-src data:; font-src 'none'; connect-src 'none'; frame-src 'none'; child-src 'none'; object-src 'none'; base-uri 'none'; form-action 'none'; media-src 'none'">
<style>
html,body{margin:0;padding:0;width:100%;height:100%;overflow:hidden;background:transparent;color:var(--ink);font-size:var(--size);font-family:var(--family);line-height:var(--spacing);letter-spacing:var(--letter,0);font-weight:var(--weight,400);-webkit-text-size-adjust:none}
#viewport{position:absolute;inset:0;overflow-x:hidden;overflow-y:auto;overscroll-behavior:none;scroll-behavior:auto}
#book{box-sizing:border-box;padding:0;overflow-wrap:anywhere;word-break:normal}
#viewport.paged{overflow:hidden;touch-action:pan-y}#track{position:absolute;left:0;top:0;height:1px;pointer-events:none}
p{margin:0 0 var(--para,.5em);text-indent:var(--indent,2em)}img{max-width:100%;height:auto;object-fit:contain;vertical-align:middle}
.yz-inline{display:inline-block;max-height:1.45em;width:auto;vertical-align:-.2em}.yz-full{display:block;max-height:72vh;width:auto;margin:.8em auto;break-inside:avoid}.yz-image{max-height:62vh}#book>*:first-child{margin-top:0}#book p{overflow-wrap:anywhere}
img[data-yz-image]:not([src]){display:inline-block;min-width:1.5em;min-height:1.5em}img.yz-full[data-yz-image]:not([src]){display:block;min-height:4em}
[data-yz-action]{cursor:pointer}a,button{font:inherit;color:var(--accent);background:transparent;border:0;padding:0;text-align:inherit}button{display:inline}button:focus-visible,[data-yz-action]:focus-visible{outline:2px solid var(--accent);outline-offset:3px}
pre{white-space:pre-wrap}table{max-width:100%;table-layout:fixed}figure{margin:.8em 0}#chapter-nav{display:flex;justify-content:space-between;gap:1em;margin:1.5em 0;break-inside:avoid}#chapter-nav button{padding:.5em}
</style></head><body><div id="viewport"><div id="track"></div><main id="book">${document.body}</main></div>
<script nonce="$nonce">
(function(){'use strict';
var nonce='$nonce',bridge=window.YingzhouRich,viewport=document.getElementById('viewport'),book=document.getElementById('book'),track=document.getElementById('track');
var paged=true,page=0,pages=1,nodes=[],length=0,anchor=0,reflowing=false,reflowPending=false,pendingMove=0,frame=0,autoframe=0,lastTime=0,velocity=0,down=null,ready=false,restoring=false,restoreTimer=0;
function releaseRestore(){restoring=false;if(restoreTimer)clearTimeout(restoreTimer);restoreTimer=0;}
function call(name,args){try{bridge[name].apply(bridge,[nonce].concat(args||[]));}catch(ignore){}}
function index(){nodes=[];length=0;var walker=document.createTreeWalker(book,NodeFilter.SHOW_TEXT),node;while((node=walker.nextNode())){if(node.length){nodes.push({node:node,start:length,end:length+node.length});length+=node.length;}}}
function locate(offset){if(!nodes.length)return null;offset=Math.max(0,Math.min(length,offset));var lo=0,hi=nodes.length-1;while(lo<hi){var mid=(lo+hi)>>1;if(nodes[mid].end<=offset)lo=mid+1;else hi=mid;}var hit=nodes[lo];return {node:hit.node,start:hit.start,local:Math.max(0,Math.min(hit.node.length-1,offset-hit.start))};}
function rect(offset){var hit=locate(offset);if(!hit)return null;var r=document.createRange();r.setStart(hit.node,hit.local);r.setEnd(hit.node,hit.local+1);return r.getBoundingClientRect();}
function abspos(offset){var r=rect(offset);return r?(paged?r.left+viewport.scrollLeft:r.top+viewport.scrollTop):0;}
function firstVisible(){if(!length)return 0;var lo=0,hi=length-1,target=paged?viewport.scrollLeft:viewport.scrollTop;while(lo<hi){var mid=(lo+hi)>>1,r=rect(mid);if(!r)return anchor;var end=paged?r.right+viewport.scrollLeft:r.bottom+viewport.scrollTop;if(end<=target+.5)lo=mid+1;else hi=mid;}return lo;}
function updateExtent(){track.style.width='1px';if(paged){pages=Math.max(1,Math.ceil((book.scrollWidth+parseFloat(book.style.marginLeft||0)-1)/Math.max(1,viewport.clientWidth)));track.style.width=(pages*viewport.clientWidth)+'px';}else pages=Math.max(1,Math.ceil(viewport.scrollHeight/Math.max(1,viewport.clientHeight)));}
function report(preserve){if(!ready||reflowing)return;updateExtent();if(paged)page=Math.max(0,Math.min(pages-1,Math.round(viewport.scrollLeft/Math.max(1,viewport.clientWidth))));else page=Math.min(pages-1,Math.floor(viewport.scrollTop/Math.max(1,viewport.clientHeight)));if(!preserve)anchor=firstVisible();var end=paged?page>=pages-1:viewport.scrollTop+viewport.clientHeight>=viewport.scrollHeight-2;var f=end?1:(length?anchor/length:0);call('position',[Math.max(0,Math.min(length,anchor)),page+1,pages,f]);}
function schedule(){if(restoring||reflowing)return;if(!frame)frame=requestAnimationFrame(function(){frame=0;if(!restoring&&!reflowing)report(false);});}
function jump(offset){releaseRestore();restoring=true;anchor=Math.max(0,Math.min(length,Math.round(offset)));if(reflowing)return;updateExtent();var at=abspos(anchor);if(paged){page=anchor>=length?pages-1:Math.max(0,Math.min(pages-1,Math.floor(at/Math.max(1,viewport.clientWidth))));viewport.scrollLeft=page*viewport.clientWidth;viewport.scrollTop=0;}else{viewport.scrollLeft=0;viewport.scrollTop=anchor>=length?viewport.scrollHeight:Math.max(0,at-18);}report(true);}
function reflow(){if(!ready)return;if(reflowing){reflowPending=true;return;}reflowPending=false;reflowing=true;var w=viewport.clientWidth,h=viewport.clientHeight,m=Math.max(6,(w<340?14:w<600?22:Math.max(32,(w-(w>h?960:670))/2))+(window.__yzMargin||0));viewport.classList.toggle('paged',paged);book.style.width=(w-m*2)+'px';book.style.margin='12px '+m+'px';book.style.height=paged?Math.max(1,h-24)+'px':'auto';book.style.columnWidth=paged?(w-m*2)+'px':'auto';book.style.columnGap=paged?(m*2)+'px':'normal';book.style.columnFill='auto';requestAnimationFrame(function(){reflowing=false;if(reflowPending){reflow();return;}jump(anchor);if(pendingMove){var delta=pendingMove;pendingMove=0;move(delta);}});}
var reflowTimer=0;function scheduleReflow(){if(reflowTimer)clearTimeout(reflowTimer);reflowTimer=setTimeout(function(){reflowTimer=0;reflow();},120);}
function pause(){velocity=0;if(autoframe)cancelAnimationFrame(autoframe);autoframe=0;lastTime=0;}
function move(delta){pause();if(reflowing){pendingMove=Math.max(-3,Math.min(3,pendingMove+delta));return;}releaseRestore();if(paged){var target=page+delta;if(target<0||target>=pages){call('edge',[delta]);return;}page=target;viewport.scrollLeft=page*viewport.clientWidth;report(false);}else{var before=viewport.scrollTop;viewport.scrollTop+=delta*Math.max(40,viewport.clientHeight-40);if(Math.abs(before-viewport.scrollTop)<1)call('edge',[delta]);else report(false);}}
function auto(enabled,speed){pause();if(!enabled||paged)return;releaseRestore();velocity=Math.max(12,Math.min(72,speed));function tick(t){if(!velocity)return;if(reflowing){lastTime=t;autoframe=requestAnimationFrame(tick);return;}if(lastTime)viewport.scrollTop+=velocity*Math.min(80,t-lastTime)/1000;lastTime=t;if(viewport.scrollTop+viewport.clientHeight>=viewport.scrollHeight-2){pause();report(false);call('stop');return;}autoframe=requestAnimationFrame(tick);}autoframe=requestAnimationFrame(tick);}
window.YZReader={reflow:scheduleReflow,configure:function(s,initial){pause();if(!ready){index();anchor=initial;ready=true;}paged=!!s.paged;document.documentElement.style.setProperty('--size',s.size+'px');document.documentElement.style.setProperty('--spacing',s.spacing);document.documentElement.style.setProperty('--family',s.serif?'serif':'sans-serif');document.documentElement.style.setProperty('--ink',s.ink);document.documentElement.style.setProperty('--accent',s.accent);document.documentElement.style.setProperty('--para',(s.para==null?.5:s.para)+'em');document.documentElement.style.setProperty('--letter',(s.letter||0)+'em');document.documentElement.style.setProperty('--weight',s.weight||400);document.documentElement.style.setProperty('--indent',(s.indent==null?2:s.indent)+'em');window.__yzMargin=s.margin||0;reflow();setTimeout(scheduleReflow,280);setTimeout(scheduleReflow,700);},move:move,seek:function(f){pause();jump(Math.round(Math.max(0,Math.min(1,f))*length));},pause:pause,auto:auto,image:function(id,data){var imgs=book.querySelectorAll('img[data-yz-image]');for(var i=0;i<imgs.length;i++)if(imgs[i].getAttribute('data-yz-image')===id){if(data){imgs[i].onload=reflow;imgs[i].src=data;}else{imgs[i].alt=imgs[i].alt||'图片加载失败';imgs[i].removeAttribute('data-yz-image');scheduleReflow();}}}};
viewport.addEventListener('scroll',schedule,{passive:true});window.addEventListener('resize',scheduleReflow);
viewport.addEventListener('pointerdown',function(e){releaseRestore();down={x:e.clientX,y:e.clientY,id:e.pointerId,moved:false};if(velocity){pause();call('stop');}},{passive:true});
viewport.addEventListener('pointermove',function(e){if(down&&(Math.abs(e.clientX-down.x)>8||Math.abs(e.clientY-down.y)>8))down.moved=true;},{passive:true});
viewport.addEventListener('click',function(e){e.preventDefault();var moved=down&&down.moved;down=null;if(moved||String(window.getSelection()||'').length)return;var target=e.target.closest('[data-yz-action]');if(target&&book.contains(target)){call('action',[target.getAttribute('data-yz-action')]);return;}var col=Math.max(0,Math.min(2,Math.floor(e.clientX/Math.max(1,viewport.clientWidth)*3))),row=Math.max(0,Math.min(2,Math.floor(e.clientY/Math.max(1,viewport.clientHeight)*3)));call('tap',[row*3+col]);});
viewport.addEventListener('keydown',function(e){var target=e.target.closest('[data-yz-action]');if(target&&(e.key==='Enter'||e.key===' ')){e.preventDefault();call('action',[target.getAttribute('data-yz-action')]);}});
book.querySelectorAll('img').forEach(function(img){img.addEventListener('load',reflow);img.addEventListener('error',scheduleReflow);});
})();
</script></body></html>
""".trimIndent()
