package dev.yingzhou.app.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.compose.ui.platform.LocalContext
import dev.yingzhou.app.data.PlayGroup
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.reader.PyBookDetailRules

/**
 * py 小说/漫画专属详情（哥哥 2026-12-26 定）：不套影视——
 * 无播放视频/封面视频切换/TMDB/选集/剧照预告。
 * 书封完整显示（Fit 不裁），作者/分类/字数/最新只显真实字段；
 * 主键开始/继续阅读，目录小说按章、漫画按话，点目录直达阅读。
 */
@Composable
fun PyBookDetailPane(
    vod: Vod,
    form: PyBookDetailRules.Form,
    groups: List<PlayGroup>,
    selectedGroup: Int,
    currentIndex: Int?,
    continuing: Boolean,
    isFavorite: Boolean,
    onBack: () -> Unit,
    onRead: (group: Int, index: Int) -> Unit,
    onToggleFavorite: () -> Unit,
    onSelectGroup: (Int) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val episodes = groups.getOrNull(selectedGroup)?.episodes.orEmpty()
    val currentName = currentIndex?.let {
        PyBookDetailRules.chapterLabel(form, it, episodes.getOrNull(it)?.name.orEmpty())
    }.orEmpty()
    val coverContext = LocalContext.current
    val coverUrl = vod.vodPic.ifBlank { vod.vodBackdrop }
    var introExpanded by remember(vod.vodId) { mutableStateOf(false) }
    var reversed by remember(vod.vodId) { mutableStateOf(false) }
    val ordered = remember(episodes, reversed) {
        episodes.withIndex().toList().let { if (reversed) it.reversed() else it }
    }
    val facts = listOf(
        vod.author.takeIf { it.isNotBlank() }?.let { "作者 · $it" },
        vod.typeName.takeIf { it.isNotBlank() },
        vod.wordCount.takeIf { it.isNotBlank() },
        vod.latest.takeIf { it.isNotBlank() }?.let { "最新 · $it" },
        vod.updateTime.takeIf { it.isNotBlank() }?.let { "更新 · $it" },
    ).filterNotNull().distinct()

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("‹", fontSize = 30.sp, color = scheme.onBackground,
                    modifier = Modifier.size(44.dp).clickable { onBack() }
                        .padding(start = 8.dp))
                Text(if (form == PyBookDetailRules.Form.COMIC) "漫画详情" else "书籍详情",
                    fontSize = 17.sp, fontWeight = FontWeight.Bold, color = scheme.onBackground)
            }
        }
        item {
            Row(Modifier.fillMaxWidth()) {
                Box(
                    Modifier.width(118.dp).aspectRatio(3f / 4f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(scheme.surfaceContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    if (coverUrl.isNotBlank()) {
                        // 与列表卡同一封面请求（Referer/UA 头齐全），Fit 完整显示不裁。
                        AsyncImage(
                            model = remember(coverContext, coverUrl, vod.vodPicHeaders) {
                                dev.yingzhou.app.ui.imaging.CoverUrl.request(
                                    coverContext, coverUrl, vod.vodPicHeaders)
                            },
                            contentDescription = vod.vodName,
                            contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                    } else {
                        Text(vod.vodName.take(2), fontSize = 20.sp, color = scheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(vod.vodName, fontSize = 24.sp, fontWeight = FontWeight.Bold,
                        color = scheme.onBackground, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(8.dp))
                    facts.forEach {
                        Text(it, fontSize = 13.sp, color = scheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(4.dp))
                    }
                    Text("共 ${episodes.size} ${PyBookDetailRules.unit(form)}",
                        fontSize = 13.sp, color = scheme.primary)
                }
            }
        }
        if (vod.vodContent.isNotBlank()) item {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(scheme.surfaceContainer.copy(alpha = .72f))
                    .border(1.dp, scheme.outlineVariant.copy(alpha = .5f), RoundedCornerShape(14.dp))
                    .clickable { introExpanded = !introExpanded }.padding(14.dp),
            ) {
                Text("简介", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                Spacer(Modifier.height(6.dp))
                Text(vod.vodContent.trim(), fontSize = 14.sp, lineHeight = 21.sp,
                    color = scheme.onSurfaceVariant,
                    maxLines = if (introExpanded) Int.MAX_VALUE else 4,
                    overflow = TextOverflow.Ellipsis)
                Text(if (introExpanded) "收起" else "展开完整简介",
                    fontSize = 12.sp, color = scheme.primary)
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.weight(1.4f).height(52.dp).clip(RoundedCornerShape(26.dp))
                        .background(Brush.horizontalGradient(
                            listOf(scheme.primary, scheme.tertiary)))
                        .clickable(enabled = episodes.isNotEmpty()) {
                            onRead(selectedGroup, currentIndex ?: 0)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(PyBookDetailRules.readLabel(form, continuing, currentName),
                        fontSize = 16.sp, fontWeight = FontWeight.Bold, color = scheme.onPrimary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(
                    Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(26.dp))
                        .background(scheme.surfaceContainer)
                        .border(1.dp, scheme.outlineVariant, RoundedCornerShape(26.dp))
                        .clickable { onToggleFavorite() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (isFavorite) "已加入书阁" else "加入书阁",
                        fontSize = 15.sp, color = scheme.onSurface)
                }
            }
        }
        if (groups.size > 1) item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                groups.forEachIndexed { index, group ->
                    val selected = index == selectedGroup
                    Box(
                        Modifier.clip(RoundedCornerShape(999.dp))
                            .background(if (selected) scheme.primary else scheme.surfaceContainer)
                            .clickable { onSelectGroup(index) }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text(group.name.ifBlank { "线路 ${index + 1}" }, fontSize = 13.sp,
                            color = if (selected) scheme.onPrimary else scheme.onSurfaceVariant)
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${PyBookDetailRules.directoryTitle(form)} · ${episodes.size} ${PyBookDetailRules.unit(form)}",
                    fontSize = 17.sp, fontWeight = FontWeight.Bold,
                    color = scheme.onBackground, modifier = Modifier.weight(1f))
                Text(if (reversed) "倒序" else "正序", fontSize = 13.sp, color = scheme.primary,
                    modifier = Modifier.clickable { reversed = !reversed }.padding(8.dp))
            }
        }
        if (episodes.isEmpty()) item {
            Text("目录暂时没有内容，可返回后重试或换一个来源。",
                fontSize = 14.sp, color = scheme.onSurfaceVariant)
        }
        itemsIndexed(ordered, key = { _, item -> item.index }) { _, item ->
            val isCurrent = item.index == currentIndex
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(if (isCurrent) scheme.primaryContainer
                        else scheme.surfaceContainer.copy(alpha = .6f))
                    .clickable { onRead(selectedGroup, item.index) }
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${item.index + 1}", fontSize = 12.sp, color = scheme.primary,
                    modifier = Modifier.width(36.dp))
                Text(PyBookDetailRules.chapterLabel(form, item.index, item.value.name),
                    fontSize = 15.sp, color = scheme.onSurface, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (isCurrent) Text(if (continuing) "读到这里" else "当前",
                    fontSize = 12.sp, color = scheme.primary)
            }
        }
    }
}
