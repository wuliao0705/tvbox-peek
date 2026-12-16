package dev.yingzhou.app.ui.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.reader.ReaderUpgradeRules

/**
 * 章节互动面板：本章说 / 作家说 / 本书记评论 / 讨论圈，热度·时间排序，写章评入口。
 * 真实数据来自书源富文本 actions（段评/章评图标）；书源未提供时明确提示，不编造评论。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderInteractionSheet(
    chapter: String, sourceName: String, actions: String, detailHtml: String,
    paragraphText: String = "", onDismiss: () -> Unit,
    onLaunchAction: (BookAction) -> Unit = {},
) {
    val support = remember(actions, detailHtml) { ReaderUpgradeRules.reviewSupport(actions, detailHtml) }
    val rows = remember(actions, detailHtml) { readingBookActions(actions, detailHtml) }
    var tab by remember { mutableIntStateOf(0) }
    var sortHot by remember { mutableStateOf(true) }
    val tabs = listOf("本章说", "作家说", "本书记评论", "讨论圈")
    ModalBottomSheet(onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxHeight(.82f).verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text("章节互动", style = MaterialTheme.typography.headlineSmall)
            Text(chapter, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(12.dp))
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
                tabs.forEachIndexed { index, label ->
                    Tab(selected = tab == index, onClick = { tab = index }, text = { Text(label) })
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = sortHot, onClick = { sortHot = true }, label = { Text("热度") })
                Spacer(Modifier.width(8.dp))
                FilterChip(selected = !sortHot, onClick = { sortHot = false }, label = { Text("时间") })
                Spacer(Modifier.weight(1f))
                Text(sourceName.ifBlank { "当前书源" }, style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (paragraphText.isNotBlank()) {
                Surface(shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = .5f),
                    modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text("本段原文", style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary)
                        Text(paragraphText, Modifier.padding(top = 6.dp), maxLines = 4,
                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            // Source panels (e.g. 番茄 fq3Tap) contain 本章说/书籍讨论/作家说 tabs
            // internally, so a chapter action also serves the book tab here.
            val tabRows = when (tab) {
                2 -> rows.filter { it.reviewKind() == "book" }
                    .ifEmpty { rows.filter { it.reviewKind() == "chapter" } }
                0, 3 -> rows.filter { it.reviewKind() == "chapter" }
                    .ifEmpty { rows.filter { it.reviewKind() != null } }
                else -> rows.filter { it.reviewKind() != null }
            }.ifEmpty { if (support.any) rows else emptyList() }
            val supported = tabRows.isNotEmpty() || when (tab) {
                0, 3 -> support.chapter
                2 -> support.book
                else -> support.any
            }
            if (!supported) {
                Surface(shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card), color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(dev.yingzhou.app.ui.appGlyph("danmaku"), null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        Text("当前书源未提供${tabs[tab]}数据", style = MaterialTheme.typography.titleMedium)
                        Text("换支持段评/书评的书源（如番茄共读）后，正文段落旁会出现段评图标，点开即可看神评、回复与点赞。这里不编造评论。",
                            Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (tabRows.isEmpty()) {
                        Surface(shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card), color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()) {
                            Text("该书源提供互动数据：正文段落旁的段评图标可打开本段神评；章末互动卡片也可直接点开。",
                                Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    tabRows.forEach { row ->
                        Button(onClick = { onLaunchAction(row) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                            Text(when (row.reviewKind()) {
                                "book" -> "打开书籍讨论 · 评论与回复"
                                "paragraph" -> "打开段评"
                                else -> "打开本章说 · 章评与书籍讨论"
                            } + if (row.title.isNotBlank() && row.title != "查看讨论") "（${row.title.take(24)}）" else "")
                        }
                    }
                    Text("评论列表、回复、点赞与发表都在书源面板内完成；游客可读，发表/点赞需登录书源账号。段评需在书源设置开启后，正文段落旁才会出现段评气泡。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

/** 书详情书评区：评分真实字段 + 按源能力说明入口；调用方已按 bookReview 门控整块显隐。 */
@Composable
internal fun ReadingReviewSection(score: String, doubanScore: String,
    capabilities: dev.yingzhou.app.reader.legado.SourceCapabilities,
    hasDiscussionEntry: Boolean) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("书评", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (score.isNotBlank()) Text("评分 $score", style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary)
            if (doubanScore.isNotBlank()) Text("  豆瓣 $doubanScore", style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary)
        }
        // 只承诺源真实提供的入口：有讨论行才指向上方简介，章评/段评只在
        // 能力成立时提；都没有时说明入口在书源按钮/面板，不编造短评。
        val hints = buildList {
            if (hasDiscussionEntry) add("点上方简介里的书籍讨论入口即可看书籍评论")
            if (capabilities.chapterReview) add("阅读时章末可看本章说")
            if (capabilities.paragraphReview) add("正文段落旁可看段评")
            if (isEmpty()) add("书籍评论入口在下方书源按钮或书源面板内")
        }
        Text(hints.joinToString("；") + "。游客可读，发表需登录书源账号。",
            Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
