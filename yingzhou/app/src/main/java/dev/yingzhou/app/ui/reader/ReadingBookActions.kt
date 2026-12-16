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
        for (i in 0 until minOf(array.length(), 200)) array.optJSONObject(i)?.let { row ->
            val script = row.optString("script")
            if (script.isNotBlank() && script.length <= 100_000) items += BookAction(row.optString("title").ifBlank { "查看讨论" }.take(150), script)
        }
    }
    if (html.length <= 1_200_000) runCatching {
        Jsoup.parse(html).select("button,a,span").forEach { element ->
            val text = element.ownText()
            val index = text.lastIndexOf("@onclick:")
            if (index >= 0) {
                val script = text.substring(index + 9).trim()
                if (script.isNotBlank() && script.length <= 100_000)
                    items += BookAction(text.substring(0, index).trim().ifBlank { "查看讨论" }.take(150), script)
            }
        }
    }
    return items.distinctBy { it.script }.take(50)
}

/** Book-discussion (书籍评论) action: explicit label or declared book mode in its context. */
internal fun BookAction.isBookDiscussion(): Boolean {
    val label = title.lowercase()
    if (listOf("书籍讨论", "书籍评论", "本书记评论", "书评", "评论与回复", "讨论")
            .any { it in label }) return true
    val token = Regex("[A-Za-z0-9_\\-]{24,}").find(script)?.value ?: return false
    val decoded = runCatching {
        String(java.util.Base64.getUrlDecoder().decode(token + "=".repeat((4 - token.length % 4) % 4)),
            Charsets.UTF_8)
    }.getOrNull() ?: return false
    return Regex("\"mode\"\\s*:\\s*\"book\"").containsMatchIn(decoded)
}

/** Declared review kind of an action: book / chapter / paragraph, or null. */
internal fun BookAction.reviewKind(): String? {
    val label = title.lowercase()
    when {
        listOf("段评", "段落评论").any { it in label } -> return "paragraph"
        listOf("本章说", "章评", "章节互动", "章节讨论").any { it in label } -> return "chapter"
        isBookDiscussion() -> return "book"
    }
    val token = Regex("[A-Za-z0-9_\\-]{24,}").find(script)?.value ?: return null
    val decoded = runCatching {
        String(java.util.Base64.getUrlDecoder().decode(token + "=".repeat((4 - token.length % 4) % 4)),
            Charsets.UTF_8)
    }.getOrNull() ?: return null
    return Regex("\"mode\"\\s*:\\s*\"(book|chapter|paragraph)\"")
        .find(decoded)?.groupValues?.get(1)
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
internal fun ReadingBookActions(target: SourceSearchResult, excludeScripts: Set<String> = emptySet()) {
    if (target.origin.kind != "LEGADO") return
    val rows = remember(target.vod.actions, target.vod.detailHtml, excludeScripts) {
        readingBookActions(target.vod.actions, target.vod.detailHtml)
            .filter { it.script !in excludeScripts }
    }
    if (rows.isEmpty()) return
    val launch = rememberBookActionLauncher(target)
    SettingsSection("书友互动") {
        rows.forEach { row ->
            TextButton(onClick = { launch(row) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                Icon(dev.yingzhou.app.ui.appGlyph("danmaku"), null, Modifier.size(21.dp))
                Spacer(Modifier.width(10.dp))
                Text(row.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}
