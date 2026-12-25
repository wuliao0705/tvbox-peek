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
    // 全书逐章正文搜索（当前线路）：已缓存先扫，未缓存有界加载，可取消。
    chapterCount: Int = 0,
    currentChapterIndex: Int = 0,
    chapterTitleAt: (Int) -> String = { "" },
    cachedChapters: suspend () -> Set<Int> = { emptySet() },
    loadChapterText: suspend (Int) -> String? = { null },
    onJumpWholeHit: (Int, Float) -> Unit = { _, _ -> },
) {
    var keyword by remember { mutableStateOf("") }
    var scope by remember { mutableIntStateOf(0) } // 0 本章，1 目录，2 全书正文
    val textHits = remember(keyword, chapterText) { ReaderSearchRules.inChapter(chapterText, keyword) }
    val titleHits = remember(keyword, groupTitles) { ReaderSearchRules.inTitles(groupTitles, keyword) }
    // 全书搜索状态：渐进结果按目录序合并，停止/改词/关面板即取消在飞加载。
    val panelScope = rememberCoroutineScope()
    var wholeHits by remember { mutableStateOf<List<WholeBookHit>>(emptyList()) }
    var wholeScanned by remember { mutableIntStateOf(0) }
    var wholeTotal by remember { mutableIntStateOf(0) }
    var wholeFailed by remember { mutableIntStateOf(0) }
    var wholeRunning by remember { mutableStateOf(false) }
    var wholeKeyword by remember { mutableStateOf("") }
    var wholeJob by remember { mutableStateOf<Job?>(null) }
    DisposableEffect(Unit) { onDispose { wholeJob?.cancel() } }
    fun runWholeSearch() {
        val word = keyword.trim()
        if (word.isEmpty() || chapterCount <= 0) return
        wholeJob?.cancel()
        wholeKeyword = word; wholeHits = emptyList(); wholeScanned = 0
        wholeTotal = 0; wholeFailed = 0; wholeRunning = true
        wholeJob = panelScope.launch {
            try {
                val cached = runCatching { cachedChapters() }.getOrDefault(emptySet())
                val plan = WholeBookSearchRules.scanPlan(chapterCount, currentChapterIndex, cached)
                wholeTotal = plan.size
                val collected = mutableListOf<WholeBookHit>()
                val gate = Semaphore(WholeBookSearchRules.CONCURRENCY)
                coroutineScope {
                    plan.map { index -> async {
                        gate.withPermit {
                            val text = try { loadChapterText(index) }
                            catch (e: CancellationException) { throw e }
                            catch (_: Exception) { null }
                            currentCoroutineContext().ensureActive()
                            synchronized(collected) {
                                if (text.isNullOrEmpty()) wholeFailed++
                                else collected += WholeBookSearchRules.hitsInChapter(
                                    0, index, chapterTitleAt(index), text, word)
                                wholeScanned++
                                wholeHits = WholeBookSearchRules.mergeHits(collected)
                            }
                        }
                    } }.awaitAll()
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* 单章失败已计数；整体异常保留已出结果 */ }
            finally { wholeRunning = false }
        }
    }
    Column(Modifier.fillMaxHeight(.88f).widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 22.dp).navigationBarsPadding()) {
        PanelTitle("搜索正文", "本章搜正文、目录搜章节名；全书逐章搜正文（已缓存先出，未缓存边加载边搜，可停止）。", onClose)
        OutlinedTextField(keyword, { keyword = it.take(80) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("关键词") },
            leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("search"), null) }, colors = yzOutlinedTextFieldColors(), shape = RoundedCornerShape(12.dp))
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReaderChoiceChip("本章${if (keyword.isNotBlank()) " · ${textHits.size}" else ""}", selected = scope == 0, onClick = { scope = 0 })
            ReaderChoiceChip("目录${if (keyword.isNotBlank()) " · ${titleHits.size}" else ""}", selected = scope == 1, onClick = { scope = 1 })
            ReaderChoiceChip("全书正文${if (wholeKeyword.isNotBlank()) " · ${wholeHits.size}" else ""}", selected = scope == 2, onClick = { scope = 2 })
        }
        Spacer(Modifier.height(8.dp))
        when {
            keyword.isBlank() && scope != 2 ->
                ReaderEmptyState("输入关键词开始搜索", "本章搜正文，目录搜章节名，全书逐章搜正文。")
            scope == 2 -> Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { runWholeSearch() },
                        enabled = keyword.isNotBlank() && chapterCount > 0 && !wholeRunning) {
                        Text(if (wholeKeyword.isBlank()) "搜全书正文" else "重新搜索")
                    }
                    Spacer(Modifier.width(10.dp))
                    if (wholeRunning) TextButton(onClick = { wholeJob?.cancel() }) { Text("停止") }
                    Text(
                        when {
                            chapterCount <= 0 -> "当前线路没有章节目录"
                            wholeTotal > 0 -> "已扫 $wholeScanned/$wholeTotal 章" +
                                (if (chapterCount > wholeTotal)
                                    "（全书 $chapterCount 章，本次上限 ${WholeBookSearchRules.MAX_SCAN_CHAPTERS} 章）" else "") +
                                if (wholeFailed > 0) " · $wholeFailed 章加载失败" else ""
                            else -> "共 $chapterCount 章，点搜索开始"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (wholeRunning && wholeTotal > 0) LinearProgressIndicator(
                    progress = { wholeScanned.toFloat() / wholeTotal },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                if (!wholeRunning && wholeKeyword.isNotBlank() && wholeHits.isEmpty() &&
                    wholeTotal > 0 && wholeScanned >= wholeTotal)
                    ReaderEmptyState("全书没有找到", "已扫章节里没有「$wholeKeyword」，换个词再搜。")
                LazyColumn(Modifier.weight(1f)) {
                    items(wholeHits, key = { "${it.episodeIndex}-${it.offset}" }) { hit ->
                        Column(Modifier.fillMaxWidth()
                            .heightIn(min = 56.dp).clickable { onJumpWholeHit(hit.episodeIndex, hit.fraction) }
                            .padding(vertical = 10.dp)) {
                            Text(hit.chapterTitle.ifBlank { "第 ${hit.episodeIndex + 1} 章" },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(hit.snippet, style = MaterialTheme.typography.bodyLarge,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.height(2.dp))
                    }
                }
            }
            scope == 0 && chapterText.isEmpty() ->
                ReaderEmptyState("本章正文尚未加载", "等正文出来后再搜，或切到目录搜章节名。")
            scope == 0 && textHits.isEmpty() ->
                ReaderEmptyState("本章没有找到", "「$chapterTitle」里没有这个词，换个词或搜全书正文。")
            scope == 1 && titleHits.isEmpty() ->
                ReaderEmptyState("目录里没有匹配", "没有匹配的章节名，换个词再试。")
            scope == 0 -> LazyColumn(Modifier.weight(1f)) {
                items(textHits, key = { it.offset }) { hit ->
                    Column(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { onJumpOffset(hit.offset) }
                        .padding(vertical = 10.dp)) {
                        Text(hit.snippet, style = MaterialTheme.typography.bodyLarge,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("位置 ${(ReaderSearchRules.fraction(hit.offset, chapterText.length) * 100).roundToInt()}%",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(2.dp))
                }
            }
            else -> LazyColumn(Modifier.weight(1f)) {
                items(titleHits, key = { "${it.groupIndex}-${it.episodeIndex}" }) { hit ->
                    Row(Modifier.fillMaxWidth()
                        .heightIn(min = 56.dp).clickable { onJumpChapter(hit.groupIndex, hit.episodeIndex) }
                        .padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(hit.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("第 ${hit.episodeIndex + 1} 章", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(2.dp))
                }
            }
        }
        Spacer(Modifier.height(16.dp))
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
