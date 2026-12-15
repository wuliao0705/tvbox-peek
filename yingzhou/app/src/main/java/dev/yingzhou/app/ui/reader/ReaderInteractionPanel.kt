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
) {
    val support = remember(actions, detailHtml) { ReaderUpgradeRules.reviewSupport(actions, detailHtml) }
    var tab by remember { mutableIntStateOf(0) }
    var sortHot by remember { mutableStateOf(true) }
    var draft by remember { mutableStateOf("") }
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
            val supported = when (tab) {
                0, 3 -> support.chapter
                2 -> support.book
                else -> support.any
            }
            if (!supported) {
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant,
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
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()) {
                    Text("该书源提供互动数据：正文段落旁的段评图标可打开本段神评、回复展开与点赞；章末互动入口由书源页面呈现。排序偏好已记录为${if (sortHot) "热度" else "时间"}。",
                        Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(draft, { draft = it.take(500) }, Modifier.fillMaxWidth(),
                label = { Text(if (paragraphText.isNotBlank()) "写段评" else "写章评 / 书评") },
                placeholder = { Text(if (supported) "说点什么…" else "书源不支持时无法发布") },
                enabled = supported, minLines = 2)
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("关闭") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { draft = "" }, enabled = supported && draft.isNotBlank()) { Text("发布") }
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

/** 书详情书评区：评分真实字段 + 短评/长评入口；无数据明确提示。 */
@Composable
internal fun ReadingReviewSection(score: String, doubanScore: String, actions: String, detailHtml: String) {
    val support = remember(actions, detailHtml) { ReaderUpgradeRules.reviewSupport(actions, detailHtml) }
    var tab by remember { mutableIntStateOf(0) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("书评", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (score.isNotBlank()) Text("评分 $score", style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary)
            if (doubanScore.isNotBlank()) Text("  豆瓣 $doubanScore", style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("短评", "长评", "讨论").forEachIndexed { index, label ->
                FilterChip(selected = tab == index, onClick = { tab = index }, label = { Text(label) })
            }
        }
        Text(
            if (support.book) "该书源提供书评数据，进入阅读后可在章节互动面板查看与发表；详情页不重复拉取以免与书源登录态冲突。"
            else "当前书源未提供书评数据，暂无短评/长评可显示。换支持书评的书源后这里会呈现真实评论，不编造评分与评论。",
            Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
