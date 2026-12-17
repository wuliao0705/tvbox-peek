package dev.yingzhou.app.ui.reader

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.reader.legado.account.ReadingActions
import dev.yingzhou.app.ui.LocalThemeDark
import dev.yingzhou.app.ui.player.SourceSearchResult
import dev.yingzhou.app.ui.settings.SettingsSection
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.jsoup.Jsoup

internal fun readingBookActions(raw: String, html: String): List<BookAction> {
    val items = ArrayList<BookAction>()
    runCatching {
        val array = JSONArray(raw.ifBlank { "[]" })
        // A long chapter carries one action per paragraph bubble plus the
        // chapter-end card last; scanning only the first 200 dropped that card.
        for (i in 0 until minOf(array.length(), 4096)) array.optJSONObject(i)?.let { row ->
            val script = row.optString("script")
            if (script.isNotBlank() && script.length <= 100_000)
                items += BookAction(row.optString("title").trim().take(150), script)
        }
    }
    if (html.length <= 1_200_000) runCatching {
        Jsoup.parse(html).select("button,a,span").forEach { element ->
            val text = element.ownText()
            val index = text.lastIndexOf("@onclick:")
            if (index >= 0) {
                val script = text.substring(index + 9).trim()
                if (script.isNotBlank() && script.length <= 100_000)
                    items += BookAction(text.substring(0, index).trim().take(150), script)
            }
        }
    }
    // Keep book/chapter entries ahead of the per-paragraph bubble flood:
    // a plain take(50) kept only bubbles and lost 本章说/书籍讨论 entirely.
    val classified = items.distinctBy { it.script }.map { action ->
        val kind = action.reviewKind()
        val titled = if (action.title.isBlank() || action.title == "查看讨论") action.copy(title = when (kind) {
            "book" -> "书籍讨论"; "chapter" -> "本章说"; "paragraph" -> "段评"; else -> "查看讨论"
        }) else action
        titled to kind
    }
    fun takeKind(kind: String?, cap: Int) = classified.filter { it.second == kind }.take(cap).map { it.first }
    return takeKind("book", 4) + takeKind("chapter", 4) +
        takeKind("paragraph", 12) + takeKind(null, 50)
}

/** Launch one source action (book discussion etc.) with book context. */
@Composable
internal fun rememberBookActionLauncher(target: SourceSearchResult): (BookAction) -> Unit {
    val dark = LocalThemeDark.current
    val scope = rememberCoroutineScope()
    // 评论面板打开要跑源脚本（番茄首开还要注册游客设备），连点会并发跑两遍
    // 同一脚本、面板叠两层；同一入口在途时忽略后续点按，结束才放行。
    val inFlight = remember(target.key) { java.util.concurrent.atomic.AtomicBoolean(false) }
    return remember(target, dark, scope, inFlight) {
        { row: BookAction ->
            if (inFlight.compareAndSet(false, true)) scope.launch {
                try {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        dev.yingzhou.app.reader.legado.account.ReadingAccountStore.put(target.origin.sourceId, "__ui_dark", dark.toString())
                    }
                    // execute 而非 launch：等源脚本跑完/面板打开才放行连点门控，
                    // launch 是即发即忘，门控会在面板出现前就失效。
                    ReadingActions.execute(target.origin.sourceId, row.script, mapOf("baseUrl" to target.vod.vodId,
                        "book" to mapOf("bookUrl" to target.vod.vodId, "name" to target.vod.vodName)))
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { ReadingActions.message("书籍讨论暂未打开，请重试或检查书源账号") }
                finally { inFlight.set(false) }
            }
        }
    }
}

@Composable
internal fun ReadingBookActions(target: SourceSearchResult, excludeScripts: Set<String> = emptySet(),
    capabilities: dev.yingzhou.app.reader.legado.SourceCapabilities? = null,
    isVideo: Boolean = false) {
    if (target.origin.kind != "LEGADO") return
    val rows = remember(target.vod.actions, target.vod.detailHtml, excludeScripts, capabilities, isVideo) {
        // 详情页只放书籍层入口：章评/段评归阅读器内，不在详情成排出现
        // （见 detailVisibleActions）；非评论动作照常显示。
        detailVisibleActions(
            readingBookActions(target.vod.actions, target.vod.detailHtml)
                .filter { it.script !in excludeScripts },
            capabilities?.bookReview, isVideo)
    }
    if (rows.isEmpty()) return
    val launch = rememberBookActionLauncher(target)
    SettingsSection("书友互动") {
        rows.forEach { row ->
            TextButton(onClick = { launch(row) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                Icon(dev.yingzhou.app.ui.appGlyph("danmaku"), null, Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text(row.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}
