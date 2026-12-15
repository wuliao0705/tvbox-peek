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

@Composable
internal fun ReadingBookActions(target: SourceSearchResult) {
    if (target.origin.kind != "LEGADO") return
    val rows = remember(target.vod.actions, target.vod.detailHtml) { readingBookActions(target.vod.actions, target.vod.detailHtml) }
    if (rows.isEmpty()) return
    val dark = LocalThemeDark.current
    val scope = rememberCoroutineScope()
    SettingsSection("书友互动") {
        rows.forEach { row ->
            TextButton(onClick = {
                scope.launch {
                    try {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            dev.yingzhou.app.reader.legado.account.ReadingAccountStore.put(target.origin.sourceId, "__ui_dark", dark.toString())
                        }
                        ReadingActions.launch(target.origin.sourceId, row.script, mapOf("baseUrl" to target.vod.vodId,
                            "book" to mapOf("bookUrl" to target.vod.vodId, "name" to target.vod.vodName)))
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) { ReadingActions.message("书友互动暂未打开，请重试或检查书源账号") }
                }
            }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                Icon(dev.yingzhou.app.ui.appGlyph("danmaku"), null, Modifier.size(21.dp))
                Spacer(Modifier.width(10.dp))
                Text(row.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}
