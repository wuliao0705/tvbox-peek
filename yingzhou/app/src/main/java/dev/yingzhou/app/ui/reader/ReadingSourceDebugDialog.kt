package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.ui.yzOutlinedTextFieldColors

import dev.yingzhou.app.ui.YzShape

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.yingzhou.app.reader.legado.BookRules
import dev.yingzhou.app.reader.legado.DebugOutcome
import dev.yingzhou.app.reader.legado.DebugStage
import dev.yingzhou.app.reader.legado.DebugStatus
import dev.yingzhou.app.reader.legado.DebugStep
import dev.yingzhou.app.reader.legado.LegadoStore
import dev.yingzhou.app.reader.legado.SourceEditModel
import dev.yingzhou.app.reader.legado.parseChapterEntries
import dev.yingzhou.app.reader.legado.runDebugChain
import dev.yingzhou.app.subscription.TvBoxJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * Source debug chain: 校验 → 搜索 → 详情 → 目录 → 正文 against the saved
 * rule, one timed log step per stage. Stops at the first empty/failed
 * stage and marks the rest skipped, so a broken rule shows exactly where
 * it breaks instead of one opaque failure.
 */
@Composable
internal fun ReadingSourceDebugDialog(
    sourceId: String, sourceName: String, initialKeyword: String = "斗破苍穹",
    dismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var keyword by remember(sourceId) { mutableStateOf(initialKeyword) }
    var steps by remember(sourceId) { mutableStateOf<List<DebugStep>>(emptyList()) }
    var running by remember { mutableStateOf(false) }
    var started by remember { mutableStateOf(false) }

    fun run() {
        if (running || keyword.isBlank()) return
        running = true; started = true; steps = emptyList()
        scope.launch {
            try {
                var bookName = ""
                var debugBookId = ""
                runDebugChain(
                    clock = { System.nanoTime() / 1_000_000 },
                    validate = {
                        // Reuse the editor's static validation on the saved rule.
                        val check = SourceEditModel.validate(
                            SourceEditModel.extract(LegadoStore.read(sourceId)))
                        if (!check.ok) DebugOutcome(
                            "校验未通过", check.errors.map { "· $it" } +
                                check.warnings.map { "提醒：$it" })
                        else DebugOutcome(
                            if (check.warnings.isEmpty()) "静态校验通过"
                            else "静态校验通过，${check.warnings.size} 条提醒",
                            check.warnings.map { "提醒：$it" }, next = "ok")
                    },
                    search = {
                        val books = TvBoxJson.list(withTimeout(65_000) {
                            BookRules.call(sourceId, "search", keyword = keyword.trim())
                        })
                        val first = books.firstOrNull()
                        bookName = first?.vodName.orEmpty()
                        debugBookId = first?.vodId.orEmpty()
                        DebugOutcome(
                            if (books.isEmpty()) "搜索未返回书籍，检查搜索地址与列表规则（或先登录）"
                            else "搜索返回 ${books.size} 本",
                            books.take(5).map { "《${it.vodName}》" +
                                if (it.author.isNotBlank()) " · ${it.author}" else "" },
                            next = first?.vodId?.takeIf { it.isNotBlank() },
                            empty = books.isEmpty())
                    },
                    detail = { bookId ->
                        val vod = TvBoxJson.list(withTimeout(65_000) {
                            BookRules.call(sourceId, "detail", bookId)
                        }).firstOrNull()
                        if (vod == null) DebugOutcome("详情未返回书籍", empty = true)
                        else DebugOutcome(
                            "详情《${vod.vodName.ifBlank { bookName }}》",
                            listOfNotNull(
                                vod.author.takeIf { it.isNotBlank() }?.let { "作者：$it" },
                                vod.latest.takeIf { it.isNotBlank() }?.let { "最新章节：$it" },
                                vod.vodContent.takeIf { it.isNotBlank() }
                                    ?.let { "简介 ${it.length} 字" },
                                if (vod.vodPic.isBlank()) "封面：无" else "封面：有"),
                            next = vod.vodPlayUrl.takeIf { it.isNotBlank() },
                            empty = vod.vodPlayUrl.isBlank())
                    },
                    toc = { playUrl ->
                        val chapters = parseChapterEntries(playUrl)
                        DebugOutcome(
                            if (chapters.isEmpty()) "目录为空，检查目录列表/章节地址规则"
                            else "目录 ${chapters.size} 章",
                            chapters.take(5).map { it.first } +
                                if (chapters.size > 5) listOf("… 末章：${chapters.last().first}")
                                else emptyList(),
                            next = chapters.firstOrNull()?.second,
                            empty = chapters.isEmpty())
                    },
                    content = { token ->
                        val data = withTimeout(65_000) {
                            BookRules.chapter(sourceId, debugBookId, token)
                        }
                        val preview = novelPreview(data.url)
                        val readable = preview.isNotBlank() || data.html.isNotBlank() ||
                            data.url.isNotBlank()
                        DebugOutcome(
                            when {
                                preview.isNotBlank() -> "正文 ${preview.length} 字起"
                                data.html.isNotBlank() -> "正文 HTML ${data.html.length} 字"
                                data.url.isNotBlank() -> "正文地址已返回（${data.contentType.ifBlank { "媒体" }}）"
                                else -> "正文为空，检查正文规则（或先登录）"
                            },
                            listOfNotNull(preview.take(160).takeIf { it.isNotBlank() }),
                            next = if (readable) "ok" else null,
                            empty = !readable)
                    },
                    onStep = { steps = steps + it },
                )
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (steps.isEmpty()) steps = listOf(DebugStep(DebugStage.VALIDATE,
                    DebugStatus.FAILED, 0, e.message?.take(300) ?: "调试失败，请重试"))
            } finally { running = false }
        }
    }

    val busyEscape = dev.yingzhou.app.ui.rememberBusyEscape(running)
    Dialog(onDismissRequest = { if (!running || busyEscape) dismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(16.dp).widthIn(max = 560.dp).fillMaxWidth()
                .heightIn(max = 760.dp),
            shape = RoundedCornerShape(16.dp), color = colors.surface) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("书源调试", style = MaterialTheme.typography.titleLarge)
                Text("$sourceName · 校验 → 搜索 → 详情 → 目录 → 正文",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(keyword, { keyword = it.take(64) },
                        Modifier.weight(1f), singleLine = true, enabled = !running,
                        shape = YzShape.prowControl,
                        label = { Text("测试关键词") }, colors = yzOutlinedTextFieldColors())
                    Button(enabled = !running && keyword.isNotBlank(), onClick = { run() }) {
                        Text(if (running) "调试中…" else if (started) "重新调试" else "开始调试")
                    }
                }
                if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (busyEscape) dev.yingzhou.app.ui.BusyEscapeHint()
                Column(Modifier.weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!started) Text("用保存后的规则逐段验证，停在第一个出问题的环节。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant)
                    steps.forEach { step -> DebugStepRow(step) }
                    if (running && steps.size < DebugStage.entries.size)
                        Text("正在执行：${DebugStage.entries[steps.size].label}…",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(enabled = !running || busyEscape, onClick = dismiss) { Text("关闭") }
                }
            }
        }
    }
}

@Composable
private fun DebugStepRow(step: DebugStep) {
    val colors = MaterialTheme.colorScheme
    val tint = when (step.status) {
        DebugStatus.OK -> colors.primary
        DebugStatus.EMPTY -> colors.tertiary
        DebugStatus.FAILED -> colors.error
        DebugStatus.SKIPPED -> colors.onSurfaceVariant
    }
    Surface(shape = RoundedCornerShape(12.dp),
        color = colors.surfaceVariant.copy(.35f)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(step.stage.label, style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold)
                Text(step.status.label, style = MaterialTheme.typography.labelMedium,
                    color = tint, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                if (step.status != DebugStatus.SKIPPED)
                    Text("${step.elapsedMs} ms", style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant)
            }
            Text(step.summary, style = MaterialTheme.typography.bodyMedium)
            step.lines.forEach { line ->
                Text(line, style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
            }
        }
    }
}

/** Plain-text preview from a novel:// chapter payload, empty otherwise. */
private fun novelPreview(url: String): String {
    if (!url.startsWith("novel://")) return ""
    return runCatching {
        org.json.JSONObject(url.removePrefix("novel://")).optString("content")
    }.getOrDefault("").trim()
}
