package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.ui.YzBottomSheet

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
 * 章节互动面板：按源能力显隐本章说/书籍讨论/段评页签，点开进书源面板。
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
    // 页签只列源真实支持的层级（见 interactionTabs）：作家说/讨论圈没有
    // 独立数据，不摆假页签；排序在书源面板内，这里不放无效的热度/时间钮。
    val tabs = remember(support, rows) {
        interactionTabs(support.book, support.chapter, support.paragraph,
            rows.map { it.reviewKind() }.toSet())
    }
    val selected = tab.coerceIn(0, tabs.lastIndex)
    YzBottomSheet(onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxHeight(.82f).verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text("章节互动", style = MaterialTheme.typography.headlineSmall)
            Text(chapter, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(12.dp))
            ScrollableTabRow(selectedTabIndex = selected, edgePadding = 0.dp) {
                tabs.forEachIndexed { index, label ->
                    Tab(selected = selected == index, onClick = { tab = index }, text = { Text(label.first) })
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("评论列表在书源面板内打开，排序与发表都在面板里完成",
                    Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            // Source panels (e.g. 番茄 fq3Tap) contain 本章说/书籍讨论 tabs
            // internally, so a chapter action also serves the book tab here.
            // 其余层级严格按 kind 取行：段评气泡不冒充本章说按钮。
            val kind = tabs[selected].second
            val tabRows = when (kind) {
                "book" -> rows.filter { it.reviewKind() == "book" }
                    .ifEmpty { rows.filter { it.reviewKind() == "chapter" } }
                // 段评气泡一章几十个、标题全同，面板里只留一个入口；
                // 具体段落的段评从正文气泡点开，上下文才对。
                "paragraph" -> rows.filter { it.reviewKind() == "paragraph" }.take(1)
                else -> rows.filter { it.reviewKind() == kind }
            }
            val supported = tabRows.isNotEmpty() || when (kind) {
                "book" -> support.book
                "paragraph" -> support.paragraph
                else -> support.chapter
            }
            if (!supported) {
                Surface(shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card), color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(dev.yingzhou.app.ui.appGlyph("danmaku"), null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        Text("当前书源未提供${tabs[selected].first}数据", style = MaterialTheme.typography.titleMedium)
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
                            Text(when (kind) {
                                "paragraph" -> "该书源支持段评：正文段落旁的段评气泡可打开本段神评；本章暂未解析到气泡入口，可刷新章节后重试。"
                                "book" -> "该书源支持书籍讨论：入口在书籍详情的书籍讨论行，或章末互动卡片内。"
                                else -> "该书源支持本章说：章末互动卡片可直接点开；本章暂未解析到卡片入口，可刷新章节后重试。"
                            },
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
            Text(if (capabilities.bookReview) "书评" else "阅读互动",
                style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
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
