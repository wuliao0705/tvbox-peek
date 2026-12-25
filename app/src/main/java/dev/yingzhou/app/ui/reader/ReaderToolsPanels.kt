package dev.yingzhou.app.ui.reader
import androidx.compose.foundation.shape.RoundedCornerShape

import dev.yingzhou.app.ui.yzOutlinedTextFieldColors

import dev.yingzhou.app.ui.YzShape

import dev.yingzhou.app.ui.YzChip

import dev.yingzhou.app.ui.YzSlider

import dev.yingzhou.app.ui.YzSwitch

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.reader.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.math.roundToInt

/**
 * 阅读工具面板（包C）：书签 / 替换净化 / 正文搜索 / 亮度·自动翻页·点击区 / 缓存管理。
 * 纯规则在 reader/ReaderToolsRules.kt，这里只做展示与回调。
 */

@Composable
private fun PanelTitle(title: String, hint: String, onClose: () -> Unit) {
    ReaderSheetHeader(title, hint, onClose)
    Spacer(Modifier.height(10.dp))
}

@Composable
private fun SwitchRow(label: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { onChange(!checked) }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (hint.isNotBlank()) Text(hint, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        YzSwitch(checked = checked, onCheckedChange = onChange)
    }
}

// ---------------------------------------------------------------- 书签

@Composable
internal fun ReaderBookmarkPanel(
    bookmarks: List<ReaderBookmark>,
    currentChapterTitle: String,
    canAdd: Boolean,
    onAdd: (String) -> Unit,
    onJump: (ReaderBookmark) -> Unit,
    onRemove: (ReaderBookmark) -> Unit,
    onClose: () -> Unit,
) {
    var note by remember { mutableStateOf("") }
    Column(Modifier.fillMaxHeight(.88f).widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 22.dp).navigationBarsPadding()) {
        PanelTitle("书签", "记下当前章与位置，点条目跳回。", onClose)
        OutlinedTextField(note, { note = it.take(200) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("备注（可空）") }, placeholder = { Text(currentChapterTitle) }, colors = yzOutlinedTextFieldColors(), shape = RoundedCornerShape(12.dp))
        Spacer(Modifier.height(8.dp))
        Button(onClick = { onAdd(note); note = "" }, enabled = canAdd, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Icon(dev.yingzhou.app.ui.appGlyph("bookmark"), null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp)); Text("添加当前位书签")
        }
        if (!canAdd) Text("正文加载后才能添加书签。", Modifier.padding(top = 6.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        if (bookmarks.isEmpty()) {
            dev.yingzhou.app.ui.InlineEmptyState(
                "还没有书签", "点上方「添加当前位书签」，下次一键跳回这里。",
                icon = dev.yingzhou.app.ui.appGlyph("bookmark"))
            Spacer(Modifier.height(24.dp))
        } else LazyColumn(Modifier.weight(1f)) {
            items(bookmarks, key = { it.id }) { bookmark ->
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { onJump(bookmark) }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(dev.yingzhou.app.ui.appGlyph("bookmark"), null, Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(bookmark.note.ifBlank { bookmark.chapterTitle.ifBlank { "第 ${bookmark.episodeIndex + 1} 章" } },
                            style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${bookmark.chapterTitle} · ${(bookmark.fraction * 100).roundToInt()}%" +
                            if (bookmark.excerpt.isNotBlank()) " · ${bookmark.excerpt}" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { onRemove(bookmark) }) {
                        Icon(dev.yingzhou.app.ui.appGlyph("delete"), "删除书签", Modifier.size(20.dp))
                    }
                }
                Spacer(Modifier.height(2.dp))
            }
        }
    }
}

// ---------------------------------------------------------------- 替换净化

@Composable
internal fun ReaderReplacePanel(
    rules: List<ReplaceRule>,
    chapterText: String,
    onChange: (List<ReplaceRule>) -> Unit,
    onClose: () -> Unit,
) {
    var find by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var isRegex by remember { mutableStateOf(false) }
    val draft = ReplaceRule(id = "draft", find = find, replacement = replacement, isRegex = isRegex)
    val draftValid = find.isNotEmpty() && ReplaceRules.isValid(draft)
    Column(Modifier.fillMaxHeight(.88f).widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(horizontal = 22.dp).navigationBarsPadding()) {
        PanelTitle("替换净化", "把正文里的广告词、错别字换掉；只影响显示，不改书源原文。", onClose)
        OutlinedTextField(find, { find = it.take(ReplaceRules.MAX_FIND_CHARS) }, Modifier.fillMaxWidth(),
            singleLine = true, label = { Text(if (isRegex) "查找（正则）" else "查找") },
            isError = find.isNotEmpty() && !ReplaceRules.isValid(draft),
            supportingText = {
                if (find.isNotEmpty() && !ReplaceRules.isValid(draft)) Text("正则无效，无法添加")
                else if (find.isNotEmpty() && chapterText.isNotEmpty())
                    Text("本章命中 ${ReplaceRules.countHits(chapterText, draft)} 处")
            }, colors = yzOutlinedTextFieldColors(), shape = RoundedCornerShape(12.dp))
        OutlinedTextField(replacement, { replacement = it.take(ReplaceRules.MAX_REPLACEMENT_CHARS) },
            Modifier.fillMaxWidth(), singleLine = true, label = { Text("替换为（留空即删除）") }, colors = yzOutlinedTextFieldColors(), shape = RoundedCornerShape(12.dp))
        SwitchRow("按正则查找", "替换内容按字面量写入，不展开 $ 引用", isRegex) { isRegex = it }
        Button(onClick = {
            val rule = ReplaceRule(id = "r-${System.currentTimeMillis()}", find = find,
                replacement = replacement, isRegex = isRegex)
            onChange(ReplaceRules.upsert(rules, rule)); find = ""; replacement = ""
        }, enabled = draftValid, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("添加规则") }
        Spacer(Modifier.height(14.dp))
        if (rules.isEmpty()) dev.yingzhou.app.ui.InlineEmptyState(
            "还没有替换规则", "常见用法：删掉站名水印、把繁体词换成简体。",
            icon = dev.yingzhou.app.ui.appGlyph("edit"))
        rules.forEach { rule ->
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${rule.find} → ${rule.replacement.ifBlank { "（删除）" }}",
                        style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(buildString {
                        if (rule.isRegex) append("正则 · ")
                        if (!ReplaceRules.isValid(rule)) append("无效，已跳过 · ")
                        if (chapterText.isNotEmpty()) append("本章命中 ${ReplaceRules.countHits(chapterText, rule)} 处")
                    }, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                YzSwitch(checked = rule.enabled, onCheckedChange = { enabled ->
                    onChange(rules.map { if (it.id == rule.id) it.copy(enabled = enabled) else it })
                })
                IconButton(onClick = { onChange(rules.filterNot { it.id == rule.id }) }) {
                    Icon(dev.yingzhou.app.ui.appGlyph("delete"), "删除规则", Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.height(2.dp))
        }
        Spacer(Modifier.height(24.dp))
    }
}

// ---------------------------------------------------------------- 正文搜索

@Composable
internal fun ReaderTextSearchPanel(
    chapterText: String,
    chapterTitle: String,
    groupTitles: List<List<String>>,
    onJumpOffset: (Int) -> Unit,
    onJumpChapter: (Int, Int) -> Unit,
    onClose: () -> Unit,
    // 正文搜索三范围（当前线路）：某一章 / 第X章到第Y章 / 全部章节；
    // 已缓存先扫，未缓存有界加载，可取消。
    chapterCount: Int = 0,
    currentChapterIndex: Int = 0,
    chapterTitleAt: (Int) -> String = { "" },
    cachedChapters: suspend () -> Set<Int> = { emptySet() },
    loadChapterText: suspend (Int) -> String? = { null },
    onJumpWholeHit: (Int, Float) -> Unit = { _, _ -> },
) {
    var keyword by remember { mutableStateOf("") }
    // 0 搜索章节（名称/序号），1 某一章正文，2 章节范围正文，3 全部章节正文
    var scope by remember { mutableIntStateOf(1) }
    var singleChapter by remember(currentChapterIndex) {
        mutableStateOf((currentChapterIndex + 1).toString()) }
    var fromChapter by remember(currentChapterIndex) {
        mutableStateOf((currentChapterIndex + 1).toString()) }
    var toChapter by remember(chapterCount) {
        mutableStateOf(chapterCount.coerceAtLeast(1).toString()) }
    val titleHits = remember(keyword, groupTitles) {
        val term = keyword.trim()
        val number = term.toIntOrNull()?.takeIf { it > 0 }?.minus(1)
        val byTitle = ReaderSearchRules.inTitles(groupTitles, keyword)
        if (number == null) byTitle else {
            val exact = groupTitles.mapIndexedNotNull { group, titles ->
                titles.getOrNull(number)?.let { ReaderTitleHit(group, number, it) } }
            (exact + byTitle).distinctBy { it.groupIndex to it.episodeIndex }
        }
    }
    var hits by remember { mutableStateOf<List<WholeBookHit>>(emptyList()) }
    var scanned by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    var failed by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    var searchedWord by remember { mutableStateOf("") }
    var searchedLabel by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }
    val panelScope = rememberCoroutineScope()
    DisposableEffect(Unit) { onDispose { job?.cancel() } }

    fun rangeForScope(): Pair<IntRange, String>? = when (scope) {
        1 -> singleChapter.toIntOrNull()?.let {
            WholeBookSearchRules.resolveRange(it, it, chapterCount)
                ?.let { range -> range to "第 ${range.first + 1} 章" } }
        2 -> {
            val from = fromChapter.toIntOrNull(); val to = toChapter.toIntOrNull()
            if (from == null || to == null) null else
                WholeBookSearchRules.resolveRange(from, to, chapterCount)
                    ?.let { range -> range to "第 ${range.first + 1}–${range.last + 1} 章" }
        }
        else -> if (chapterCount > 0) (0 until chapterCount) to "全部 $chapterCount 章" else null
    }

    fun runSearch() {
        val word = keyword.trim()
        val (range, label) = rangeForScope() ?: return
        if (word.isEmpty()) return
        job?.cancel()
        searchedWord = word; searchedLabel = label
        hits = emptyList(); scanned = 0; total = 0; failed = 0; running = true
        job = panelScope.launch {
            try {
                val cached = runCatching { cachedChapters() }.getOrDefault(emptySet())
                val plan = WholeBookSearchRules.scanPlan(
                    chapterCount, currentChapterIndex, cached, range = range)
                total = plan.size
                val collected = mutableListOf<WholeBookHit>()
                val gate = Semaphore(WholeBookSearchRules.CONCURRENCY)
                coroutineScope {
                    plan.map { index -> async {
                        gate.withPermit {
                            val text = try {
                                if (index == currentChapterIndex && chapterText.isNotBlank())
                                    chapterText else loadChapterText(index)
                            } catch (e: CancellationException) { throw e }
                            catch (_: Exception) { null }
                            currentCoroutineContext().ensureActive()
                            synchronized(collected) {
                                if (text.isNullOrEmpty()) failed++
                                else collected += WholeBookSearchRules.hitsInChapter(
                                    0, index, chapterTitleAt(index), text, word)
                                scanned++
                                hits = WholeBookSearchRules.mergeHits(collected)
                            }
                        }
                    } }.awaitAll()
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* 单章失败已计数；整体异常保留已出结果 */ }
            finally { running = false }
        }
    }

    Column(Modifier.fillMaxHeight(.88f).widthIn(max = 640.dp).fillMaxWidth()
        .padding(horizontal = 22.dp).navigationBarsPadding()) {
        PanelTitle("搜索", "搜章节名/序号，或搜正文：某一章、一段章节、全部章节。", onClose)
        OutlinedTextField(keyword, { keyword = it.take(80) }, Modifier.fillMaxWidth(),
            singleLine = true, label = { Text("关键词") },
            leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("search"), null) },
            colors = yzOutlinedTextFieldColors(), shape = RoundedCornerShape(12.dp))
        Spacer(Modifier.height(10.dp))
        // 范围选择：一行四档，选中金框；下面只露当前范围需要的输入。
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReaderChoiceChip("搜索章节", selected = scope == 0, onClick = { scope = 0 })
            ReaderChoiceChip("某一章", selected = scope == 1, onClick = { scope = 1 })
            ReaderChoiceChip("章节范围", selected = scope == 2, onClick = { scope = 2 })
            ReaderChoiceChip("全部章节", selected = scope == 3, onClick = { scope = 3 })
        }
        Spacer(Modifier.height(10.dp))
        when (scope) {
            1 -> Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(singleChapter,
                    { singleChapter = it.filter(Char::isDigit).take(9) },
                    Modifier.width(140.dp), singleLine = true,
                    label = { Text("第几章") },
                    supportingText = { Text("共 $chapterCount 章") },
                    colors = yzOutlinedTextFieldColors(), shape = RoundedCornerShape(12.dp))
                ReaderChoiceChip("本章（第 ${currentChapterIndex + 1} 章）",
                    selected = singleChapter == (currentChapterIndex + 1).toString(),
                    onClick = { singleChapter = (currentChapterIndex + 1).toString() })
            }
            2 -> Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(fromChapter,
                    { fromChapter = it.filter(Char::isDigit).take(9) },
                    Modifier.width(120.dp), singleLine = true, label = { Text("从第几章") },
                    colors = yzOutlinedTextFieldColors(), shape = RoundedCornerShape(12.dp))
                Text("到", color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(toChapter,
                    { toChapter = it.filter(Char::isDigit).take(9) },
                    Modifier.width(120.dp), singleLine = true, label = { Text("第几章") },
                    supportingText = { Text("共 $chapterCount 章") },
                    colors = yzOutlinedTextFieldColors(), shape = RoundedCornerShape(12.dp))
            }
            3 -> Text("逐章搜全部 $chapterCount 章正文，已缓存先出、未缓存边加载边搜；" +
                "超长书单次上限 ${WholeBookSearchRules.MAX_SCAN_CHAPTERS} 章，可随时停止。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> Text("按章节名称或原始序号找章，点结果直接进那一章。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(8.dp))
        if (scope == 0) {
            when {
                keyword.isBlank() -> ReaderEmptyState("输入关键词搜章节", "名称或序号都可以，如「青楼」或「12」。")
                titleHits.isEmpty() -> ReaderEmptyState("目录里没有匹配", "没有匹配的章节名或序号，换个词再试。")
                else -> LazyColumn(Modifier.weight(1f)) {
                    items(titleHits, key = { "${it.groupIndex}-${it.episodeIndex}" }) { hit ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .clickable { onJumpChapter(hit.groupIndex, hit.episodeIndex) }
                            .padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(highlighted(hit.title, keyword.trim()), Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("第 ${hit.episodeIndex + 1} 章",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(Modifier.height(2.dp))
                    }
                }
            }
        } else Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { runSearch() },
                    enabled = keyword.isNotBlank() && rangeForScope() != null && !running) {
                    Text(if (searchedWord.isBlank()) "搜索正文" else "重新搜索")
                }
                Spacer(Modifier.width(10.dp))
                if (running) TextButton(onClick = { job?.cancel() }) { Text("停止") }
                Text(when {
                    chapterCount <= 0 -> "当前线路没有章节目录"
                    rangeForScope() == null -> "章号填好再搜（1–$chapterCount）"
                    total > 0 -> "$searchedLabel · 已扫 $scanned/$total 章" +
                        if (failed > 0) " · $failed 章加载失败" else ""
                    else -> "范围：${rangeForScope()?.second.orEmpty()}"
                }, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (running && total > 0) LinearProgressIndicator(
                progress = { scanned.toFloat() / total },
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
            if (!running && searchedWord.isNotBlank() && hits.isEmpty() &&
                total > 0 && scanned >= total)
                ReaderEmptyState("没有找到", "$searchedLabel 里没有「$searchedWord」，换个词或扩大范围。")
            LazyColumn(Modifier.weight(1f)) {
                items(hits, key = { "${it.episodeIndex}-${it.offset}" }) { hit ->
                    Column(Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        .clickable { onJumpWholeHit(hit.episodeIndex, hit.fraction) }
                        .padding(vertical = 10.dp)) {
                        Text(hit.chapterTitle.ifBlank { "第 ${hit.episodeIndex + 1} 章" },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(highlighted(hit.snippet, searchedWord),
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(2.dp))
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** 搜索结果关键词高亮：命中段金底加粗，其余原样。 */
@Composable
private fun highlighted(text: String, keyword: String): androidx.compose.ui.text.AnnotatedString {
    val primary = MaterialTheme.colorScheme.primary
    return remember(text, keyword, primary) {
        androidx.compose.ui.text.buildAnnotatedString {
            if (keyword.isEmpty()) { append(text); return@buildAnnotatedString }
            var from = 0
            while (true) {
                val at = text.indexOf(keyword, from, ignoreCase = true)
                if (at < 0) { append(text.substring(from)); break }
                append(text.substring(from, at))
                pushStyle(androidx.compose.ui.text.SpanStyle(
                    color = primary, fontWeight = FontWeight.Bold,
                    background = primary.copy(alpha = .18f)))
                append(text.substring(at, at + keyword.length))
                pop()
                from = at + keyword.length.coerceAtLeast(1)
            }
        }
    }
}

// ---------------------------------------------------------------- 亮度 / 自动翻页 / 点击区

@Composable
internal fun ReaderComfortPanel(
    comfort: ReaderComfortSettings,
    zones: List<InkAction>,
    onComfort: (ReaderComfortSettings) -> Unit,
    onZones: (List<InkAction>) -> Unit,
    onOpenTouch: () -> Unit,
    onClose: () -> Unit,
) {
    Column(Modifier.fillMaxHeight(.88f).widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(horizontal = 22.dp).navigationBarsPadding()) {
        PanelTitle("亮度、翻页与标尺", "亮度只作用于阅读页，退出后恢复系统。", onClose)
        SwitchRow("跟随系统亮度", "关掉后用下面的滑杆单独调阅读亮度",
            comfort.followSystemBrightness) { onComfort(comfort.copy(followSystemBrightness = it)) }
        var brightness by remember(comfort.brightness) { mutableFloatStateOf(comfort.brightness) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(dev.yingzhou.app.ui.appGlyph("sun"), null, Modifier.size(20.dp))
            YzSlider(brightness, { brightness = it }, Modifier.weight(1f).padding(horizontal = 8.dp),
                enabled = !comfort.followSystemBrightness,
                valueRange = ReaderComfortSettings.MIN_BRIGHTNESS..1f,
                onValueChangeFinished = { onComfort(comfort.copy(brightness = brightness)) })
            Text("${(brightness * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(2.dp))
        SwitchRow("音量键翻页", "音量减下一页、音量加上一页（小说/漫画都行），末页进下一章；菜单打开时音量键照常调音量",
            comfort.volumeKeyPage) { onComfort(comfort.copy(volumeKeyPage = it)) }
        SwitchRow("自动翻页", "左右翻页模式下按间隔自动下一页，末页进下一章；上下滚动请用自动滚屏",
            comfort.autoFlipEnabled) { onComfort(comfort.copy(autoFlipEnabled = it)) }
        var seconds by remember(comfort.autoFlipSeconds) { mutableFloatStateOf(comfort.autoFlipSeconds.toFloat()) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("间隔", Modifier.width(64.dp), style = MaterialTheme.typography.bodyLarge)
            YzSlider(seconds, { seconds = it }, Modifier.weight(1f).padding(horizontal = 6.dp),
                enabled = comfort.autoFlipEnabled, valueRange = 5f..120f, steps = 22,
                onValueChangeFinished = { onComfort(comfort.copy(autoFlipSeconds = seconds.roundToInt())) })
            Text("${seconds.roundToInt()} 秒", style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(2.dp))
        SwitchRow("专注标尺", "正文上半透明高亮带跟着视线走，在正文页上下拖动定位；默认关",
            comfort.rulerEnabled) { onComfort(comfort.copy(rulerEnabled = it)) }
        var rulerHeight by remember(comfort.rulerHeightDp) {
            mutableFloatStateOf(comfort.rulerHeightDp.toFloat()) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("带高", Modifier.width(64.dp), style = MaterialTheme.typography.bodyLarge)
            YzSlider(rulerHeight, { rulerHeight = it },
                Modifier.weight(1f).padding(horizontal = 6.dp),
                enabled = comfort.rulerEnabled,
                valueRange = ReadingRulerRules.MIN_HEIGHT_DP.toFloat()..
                    ReadingRulerRules.MAX_HEIGHT_DP.toFloat(),
                onValueChangeFinished = {
                    onComfort(comfort.copy(rulerHeightDp = rulerHeight.roundToInt())) })
            Text("${rulerHeight.roundToInt()} dp",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(2.dp))
        ReaderSectionHeader("点击区域", "左 / 中 / 右点按动作，每套都保留菜单")
        Spacer(Modifier.height(4.dp))
        Text("当前：${ReaderComfortRules.presetOf(zones)?.label ?: "自定义"}。" +
            "点屏幕左/中/右区域执行对应动作，每套都保留菜单。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReaderComfortRules.ZonePreset.entries.forEach { preset ->
                ReaderChoiceChip(preset.label, selected = zones == preset.zones, onClick = { onZones(preset.zones) })
            }
        }
        TextButton(onClick = onOpenTouch, modifier = Modifier.heightIn(min = 48.dp)) { Text("逐格自定义点击区域与滚屏速度") }
        Spacer(Modifier.height(24.dp))
    }
}

// ---------------------------------------------------------------- 缓存管理

@Composable
internal fun ReaderCachePanel(
    stats: CacheStats,
    downloading: Boolean,
    onDownload: () -> Unit,
    onCleanup: (Int) -> Unit,
    onClearAll: () -> Unit,
    onClose: () -> Unit,
) {
    var confirmClear by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxHeight(.88f).widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(horizontal = 22.dp).navigationBarsPadding()) {
        PanelTitle("缓存管理", "离线缓存的章节正文/图片列表，清理后重新打开会再加载。", onClose)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf("${stats.chapters} 章" to "已缓存", stats.humanSize to "占用空间",
                ReaderCacheRules.humanBytes(stats.largestBytes) to "最大一章").forEach { (value, label) ->
                Surface(Modifier.weight(1f), shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant) {
                    Column(Modifier.padding(14.dp)) {
                        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(label, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Button(onClick = onDownload, enabled = !downloading, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            if (downloading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else Icon(dev.yingzhou.app.ui.appGlyph("down"), null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp)); Text("缓存本章起十章")
        }
        Spacer(Modifier.height(10.dp))
        ReaderSectionHeader("清理旧缓存", "保留最近的章节，清理后重新打开会再加载")
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(50, 100, 200).forEach { keep ->
                YzChip("$keep 章", selected = false, onClick = { onCleanup(keep) }, enabled = stats.chapters > keep)
            }
        }
        Spacer(Modifier.height(16.dp))
        if (!confirmClear) {
            OutlinedButton(onClick = { confirmClear = true }, enabled = stats.chapters > 0,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("清空全部缓存") }
        } else {
            Text("确定清空全部 ${stats.chapters} 章缓存？书架与阅读进度不受影响。",
                style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { confirmClear = false; onClearAll() }, Modifier.weight(1f).heightIn(min = 48.dp)) { Text("确定清空") }
                OutlinedButton(onClick = { confirmClear = false }, Modifier.weight(1f).heightIn(min = 48.dp)) { Text("取消") }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
