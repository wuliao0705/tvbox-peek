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

internal data class BookAction(val title: String, val script: String)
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

/** Declared "mode" inside an action's base64 context token, if any. */
private fun BookAction.declaredMode(): String? {
    val token = Regex("[A-Za-z0-9_\\-]{24,}").find(script)?.value ?: return null
    val decoded = runCatching {
        String(java.util.Base64.getUrlDecoder().decode(token + "=".repeat((4 - token.length % 4) % 4)),
            Charsets.UTF_8)
    }.getOrNull() ?: return null
    return Regex("\"mode\"\\s*:\\s*\"(book|chapter|paragraph)\"")
        .find(decoded)?.groupValues?.get(1)
}

/** Book-discussion (书籍评论) action: explicit label or declared book mode in its context. */
internal fun BookAction.isBookDiscussion(): Boolean {
    // No bare 讨论: the untitled-action placeholder 查看讨论 must not turn
    // every paragraph bubble / chapter card into a book discussion.
    val label = title.lowercase()
    if (listOf("书籍讨论", "书籍评论", "本书记评论", "书评", "评论与回复", "讨论区")
            .any { it in label }) return true
    return declaredMode() == "book"
}

/** Declared review kind of an action: book / chapter / paragraph, or null. */
internal fun BookAction.reviewKind(): String? {
    // The script's declared mode is what actually opens; labels are only a
    // fallback for sources that do not encode a context token. Label
    // classification is the single SourceCapability contract, shared with
    // definition keys and detail-signal capability detection.
    declaredMode()?.let { return it }
    return dev.yingzhou.app.reader.legado.SourceCapability.reviewKindOfLabel(title)
        ?: if (isBookDiscussion()) "book" else null
}

/** Launch one source action (book discussion etc.) with book context. */
@Composable
internal fun rememberBookActionLauncher(target: SourceSearchResult): (BookAction) -> Unit {
    val dark = LocalThemeDark.current
    val scope = rememberCoroutineScope()
    return remember(target, dark, scope) {
        { row: BookAction ->
            scope.launch {
                try {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        dev.yingzhou.app.reader.legado.account.ReadingAccountStore.put(target.origin.sourceId, "__ui_dark", dark.toString())
                    }
                    ReadingActions.launch(target.origin.sourceId, row.script, mapOf("baseUrl" to target.vod.vodId,
                        "book" to mapOf("bookUrl" to target.vod.vodId, "name" to target.vod.vodName)))
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { ReadingActions.message("书籍讨论暂未打开，请重试或检查书源账号") }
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
        readingBookActions(target.vod.actions, target.vod.detailHtml)
            .filter { it.script !in excludeScripts }
            // 评论类动作按源能力门控：源不支持的那类（或视频条目）不出现在
            // 详情「书友互动」里；非评论动作（源自定义入口）照常显示。
            .filter { row ->
                when (row.reviewKind()) {
                    null -> true
                    "book" -> !isVideo && capabilities?.bookReview != false
                    "paragraph" -> !isVideo && capabilities?.paragraphReview != false
                    else -> !isVideo && capabilities?.chapterReview != false
                }
            }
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
