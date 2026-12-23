package io.legado.app.ui.book.source.manage

import io.legado.app.ui.main.YingzhouReaderType
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.legado.app.R
import io.legado.app.data.entities.BookSourcePart
import io.legado.app.lib.theme.backgroundColor
import io.legado.app.ui.widget.compose.AppDialogStyle
import io.legado.app.ui.widget.compose.rememberAppDialogStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 书源管理总览（18，43 强化）：点底栏「书源管理」先落这里，再进完整管理列表。
 * 层级：状态主卡（启用数只出现一次，停用/发现/需登录并入卡内）→ 导入 → 搜索
 * → 健康（分段条可视化）→ 分组（换行 chips 带启用数）→ 最近使用。
 * 所有数字来自书源表/书架表/本次校验记录，不编造；原管理列表功能全保留，
 * 总览只是前置层（搜索/分组/状态点进列表时带上对应筛选）。顶栏已按 42 删除，不加回。
 */
data class BookSourceRecentUse(
    val bookName: String,
    val sourceName: String,
    val sourceUrl: String,
    val lastReadTime: Long
)

// 筛选哨兵：Activity 侧映射为本地化筛选词（列表按字符串匹配）。
const val QUERY_ENABLED = "__yz_enabled__"
const val QUERY_DISABLED = "__yz_disabled__"
const val QUERY_NEED_LOGIN = "__yz_need_login__"

private val OverviewCardShape = RoundedCornerShape(18.dp)
private val OverviewPillShape = RoundedCornerShape(999.dp)

/** 分组统计：名称 / 总数 / 已启用数。 */
private data class GroupStat(val name: String, val total: Int, val enabled: Int)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BookSourceOverview(
    allSources: List<BookSourcePart>,
    currentBookName: String?,
    currentSourceName: String?,
    recentUses: List<BookSourceRecentUse>,
    checkSuccess: Int,
    checkFailed: Int,
    isChecking: Boolean,
    onBack: () -> Unit,
    onOpenList: (String?) -> Unit,
    onImportOnline: () -> Unit,
    onImportLocal: () -> Unit,
    onImportQr: () -> Unit,
    onAddSource: () -> Unit,
    onEnableAll: () -> Unit,
    onDisableAll: () -> Unit
) {
    val context = LocalContext.current
    val style = rememberAppDialogStyle()
    // 性能：派生统计只随书源表变化重算，不随每次重组全表扫描
    val total = allSources.size
    val enabled = remember(allSources) { allSources.count { it.enabled } }
    val disabled = total - enabled
    val exploreEnabled = remember(allSources) {
        allSources.count { it.enabled && it.enabledExplore }
    }
    val needLogin = remember(allSources) { allSources.count { it.hasLoginUrl } }
    val groups = remember(allSources) {
        val totals = linkedMapOf<String, Int>()
        val enabledCounts = linkedMapOf<String, Int>()
        allSources.forEach { source ->
            source.bookSourceGroup.orEmpty()
                .split(',', '，', ';', '；')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .forEach { name ->
                    totals[name] = (totals[name] ?: 0) + 1
                    if (source.enabled) {
                        enabledCounts[name] = (enabledCounts[name] ?: 0) + 1
                    }
                }
        }
        totals.entries
            .map { GroupStat(it.key, it.value, enabledCounts[it.key] ?: 0) }
            .sortedByDescending { it.total }
    }
    val checked = checkSuccess + checkFailed
    // 已校验源的响应样本（respondTime 出厂默认 180000 视为未测，不计入）。
    val respondSamples = remember(allSources) {
        allSources.map { it.respondTime }.filter { it in 1 until 180000 }
    }
    val avgRespondMs = if (respondSamples.isEmpty()) null
    else respondSamples.average().toLong()
    // 响应分档：<1s / 1–3s / 3–6s / >6s，健康条按真实样本占比绘制。
    val respondBuckets = remember(respondSamples) {
        intArrayOf(
            respondSamples.count { it < 1_000 },
            respondSamples.count { it in 1_000 until 3_000 },
            respondSamples.count { it in 3_000 until 6_000 },
            respondSamples.count { it >= 6_000 }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(context.backgroundColor))
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        // 页头：返回 + 标题；副题只报总数与停用数，不与主卡重复启用数
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_back),
                    contentDescription = "返回",
                    tint = style.primaryText,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "书源管理",
                    color = style.primaryText,
                    fontSize = YingzhouReaderType.PAGE_TITLE_SP.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                Text(
                    text = when {
                        total == 0 -> "还没有书源，先导入一套"
                        disabled > 0 -> "共 $total 个书源 · $disabled 个已停用"
                        else -> "共 $total 个书源 · 全部启用"
                    },
                    color = style.secondaryText,
                    fontSize = YingzhouReaderType.SUBTITLE_SP.sp,
                    maxLines = 1
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 状态主卡：启用数全页只在此出现；停用/发现/需登录并入卡内点按筛选，
            // 全部启停收为卡内小行动，不再单独一张统计卡重复数字。
            OverviewCard(style = style) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = if (total == 0) "0" else enabled.toString(),
                                color = style.primaryText,
                                fontSize = YingzhouReaderType.STAT_SP.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                            Text(
                                text = if (total == 0) " 个书源" else " / $total 已启用",
                                color = style.secondaryText,
                                fontSize = 13.sp,
                                maxLines = 1,
                                modifier = Modifier.padding(start = 4.dp, bottom = 5.dp)
                            )
                        }
                        Text(
                            text = if (total == 0) "先导入一套书源再开始阅读"
                            else "发现可用 $exploreEnabled 个",
                            color = style.secondaryText,
                            fontSize = 12.sp,
                            maxLines = 1,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(OverviewPillShape)
                            .background(style.accent)
                            .clickable { onOpenList(null) }
                            .padding(horizontal = 16.dp, vertical = 9.dp)
                    ) {
                        Text(
                            text = "全部书源",
                            color = style.onAccent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }
                if (total > 0) {
                    Spacer(modifier = Modifier.height(12.dp))
                    SegmentedBar(
                        segments = listOf(
                            enabled.toFloat() / total to style.accent.copy(alpha = 0.8f),
                            disabled.toFloat() / total to style.fieldSurface
                        ),
                        style = style
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(style.stroke)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OverviewMiniStat("已停用", disabled, style, Modifier.weight(1f)) {
                            onOpenList(QUERY_DISABLED)
                        }
                        OverviewMiniStat("发现可用", exploreEnabled, style, Modifier.weight(1f)) {
                            onOpenList(null)
                        }
                        OverviewMiniStat("需登录", needLogin, style, Modifier.weight(1f)) {
                            onOpenList(QUERY_NEED_LOGIN)
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OverviewTextAction("全部启用", style, onEnableAll)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(text = "·", color = style.secondaryText, fontSize = 12.sp)
                        Spacer(modifier = Modifier.width(4.dp))
                        OverviewTextAction("全部停用", style, onDisableAll)
                    }
                }
            }

            // 导入入口：小节标题 + 紧凑四格，不再套一层大卡
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("导入书源", style)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OverviewImportEntry("在线导入", R.drawable.ic_import, style, Modifier.weight(1f), onImportOnline)
                    OverviewImportEntry("本地文件", R.drawable.ic_folder_outline, style, Modifier.weight(1f), onImportLocal)
                    OverviewImportEntry("扫码导入", R.drawable.ic_scan, style, Modifier.weight(1f), onImportQr)
                    OverviewImportEntry("手动新增", R.drawable.ic_add, style, Modifier.weight(1f), onAddSource)
                }
            }

            // 搜索：输入后进列表并带筛选
            var query by remember { mutableStateOf("") }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(OverviewPillShape)
                    .background(style.fieldSurface)
                    .border(1.dp, style.stroke, OverviewPillShape)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_search),
                    contentDescription = null,
                    tint = style.secondaryText,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text(
                            text = "搜索书源名称或地址",
                            color = style.secondaryText,
                            fontSize = 13.sp
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(color = style.primaryText, fontSize = 13.sp),
                        cursorBrush = SolidColor(style.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = { onOpenList(query.trim().ifEmpty { null }) }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // 当前阅读源：紧凑条，不占大卡
            if (!currentSourceName.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(OverviewCardShape)
                        .background(style.surface)
                        .border(1.dp, style.stroke, OverviewCardShape)
                        .clickable { onOpenList(currentSourceName) }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(style.accent)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "当前阅读 · $currentSourceName",
                            color = style.primaryText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!currentBookName.isNullOrBlank()) {
                            Text(
                                text = "正在读《$currentBookName》",
                                color = style.secondaryText,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 1.dp)
                            )
                        }
                    }
                }
            }

            // 健康状态：分段条可视化。本次校验优先（成功/失败/未校验），
            // 否则按已测响应分档；都没有才给文字引导，不画假条。
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("健康状态", style)
                OverviewCard(style = style) {
                    when {
                        isChecking -> Text(
                            text = "正在校验书源…",
                            color = style.secondaryText,
                            fontSize = 13.sp
                        )
                        checked > 0 -> {
                            SegmentedBar(
                                segments = listOf(
                                    checkSuccess.toFloat() / total.coerceAtLeast(1) to
                                        style.accent.copy(alpha = 0.8f),
                                    checkFailed.toFloat() / total.coerceAtLeast(1) to style.danger,
                                    (total - checked).coerceAtLeast(0).toFloat() /
                                        total.coerceAtLeast(1) to style.fieldSurface
                                ),
                                style = style
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                LegendDot(style.accent.copy(alpha = 0.8f), "成功 $checkSuccess", style)
                                LegendDot(style.danger, "失败 $checkFailed", style)
                                LegendDot(
                                    style.fieldSurface,
                                    "未校验 ${(total - checked).coerceAtLeast(0)}",
                                    style
                                )
                            }
                            if (avgRespondMs != null) {
                                Text(
                                    text = "已测响应 ${respondSamples.size} 个源，平均 ${avgRespondMs}ms",
                                    color = style.secondaryText,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(top = 8.dp)
                                )
                            }
                        }
                        respondSamples.isNotEmpty() -> {
                            val sampleTotal = respondSamples.size.toFloat()
                            SegmentedBar(
                                segments = listOf(
                                    respondBuckets[0] / sampleTotal to style.accent.copy(alpha = 0.9f),
                                    respondBuckets[1] / sampleTotal to style.accent.copy(alpha = 0.6f),
                                    respondBuckets[2] / sampleTotal to style.accent.copy(alpha = 0.35f),
                                    respondBuckets[3] / sampleTotal to style.danger.copy(alpha = 0.7f)
                                ),
                                style = style
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                LegendDot(style.accent.copy(alpha = 0.9f), "<1s · ${respondBuckets[0]}", style)
                                LegendDot(style.accent.copy(alpha = 0.6f), "1–3s · ${respondBuckets[1]}", style)
                                LegendDot(style.accent.copy(alpha = 0.35f), "3–6s · ${respondBuckets[2]}", style)
                                LegendDot(style.danger.copy(alpha = 0.7f), ">6s · ${respondBuckets[3]}", style)
                            }
                            Text(
                                text = "已测 ${respondSamples.size} 个源，平均响应 ${avgRespondMs}ms",
                                color = style.secondaryText,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                        else -> Text(
                            text = "还没校验过，进列表选中书源可批量校验",
                            color = style.secondaryText,
                            fontSize = 13.sp
                        )
                    }
                }
            }

            // 分组：换行 chips（不再横滑截断），带启用数，点进列表带分组筛选
            if (groups.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel("分组 · ${groups.size}", style)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        groups.take(12).forEach { group ->
                            Row(
                                modifier = Modifier
                                    .clip(OverviewPillShape)
                                    .background(style.surface)
                                    .border(1.dp, style.stroke, OverviewPillShape)
                                    .clickable { onOpenList("group:${group.name}") }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = group.name,
                                    color = style.primaryText,
                                    fontSize = 12.sp,
                                    maxLines = 1
                                )
                                Text(
                                    text = " ${group.enabled}/${group.total}",
                                    color = style.secondaryText,
                                    fontSize = 11.sp,
                                    maxLines = 1
                                )
                            }
                        }
                        if (groups.size > 12) {
                            Box(
                                modifier = Modifier
                                    .clip(OverviewPillShape)
                                    .clickable { onOpenList(null) }
                                    .padding(horizontal = 8.dp, vertical = 7.dp)
                            ) {
                                Text(
                                    text = "+${groups.size - 12} 个分组",
                                    color = style.secondaryText,
                                    fontSize = 12.sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // 最近使用（书架最近阅读的书所用源）：首字头像 + 源名/书名层级 + 时间
            if (recentUses.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel("最近使用", style)
                    OverviewCard(style = style) {
                        recentUses.forEachIndexed { index, use ->
                            if (index > 0) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 6.dp)
                                        .height(1.dp)
                                        .background(style.stroke)
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onOpenList(use.sourceName) }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(style.accent.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = use.sourceName.trim().take(1).ifEmpty { "源" },
                                        color = style.accent,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = use.sourceName,
                                        color = style.primaryText,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "《${use.bookName}》",
                                        color = style.secondaryText,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 1.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = formatRecentTime(use.lastReadTime),
                                    color = style.secondaryText,
                                    fontSize = 11.sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

/** 分段占比条：各段权重为真实占比，零段不绘制。 */
@Composable
private fun SegmentedBar(
    segments: List<Pair<Float, Color>>,
    style: AppDialogStyle
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(OverviewPillShape)
            .background(style.fieldSurface)
    ) {
        segments.forEach { (fraction, color) ->
            if (fraction > 0f) {
                Box(
                    modifier = Modifier
                        .weight(fraction)
                        .height(6.dp)
                        .background(color)
                )
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, text: String, style: AppDialogStyle) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
                .border(1.dp, style.stroke, CircleShape)
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(text = text, color = style.secondaryText, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun SectionLabel(text: String, style: AppDialogStyle) {
    Text(
        text = text,
        color = style.secondaryText,
        fontSize = YingzhouReaderType.SUBTITLE_SP.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = Modifier.padding(start = 2.dp)
    )
}

private fun formatRecentTime(time: Long): String {
    if (time <= 0) return ""
    val diff = System.currentTimeMillis() - time
    return when {
        diff < 60_000 -> "刚刚"
        diff < 3_600_000 -> "${diff / 60_000}分钟前"
        diff < 86_400_000 -> "${diff / 3_600_000}小时前"
        diff < 7 * 86_400_000L -> "${diff / 86_400_000}天前"
        else -> SimpleDateFormat("MM-dd", Locale.getDefault()).format(Date(time))
    }
}

@Composable
private fun OverviewCard(
    style: AppDialogStyle,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(OverviewCardShape)
            .background(style.surface)
            .border(1.dp, style.stroke, OverviewCardShape)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        content()
    }
}

/** 主卡内小统计：数字在上、标签在下，整格可点进列表筛选。 */
@Composable
private fun OverviewMiniStat(
    label: String,
    value: Int,
    style: AppDialogStyle,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value.toString(),
            color = style.primaryText,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
        Text(
            text = label,
            color = style.secondaryText,
            fontSize = 11.sp,
            maxLines = 1,
            modifier = Modifier.padding(top = 1.dp)
        )
    }
}

@Composable
private fun OverviewTextAction(
    text: String,
    style: AppDialogStyle,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(OverviewPillShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp)
    ) {
        Text(text = text, color = style.accent, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun OverviewImportEntry(
    text: String,
    iconRes: Int,
    style: AppDialogStyle,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(style.surface)
            .border(1.dp, style.stroke, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = style.accent,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = text,
            color = style.primaryText,
            fontSize = 11.sp,
            maxLines = 1,
            modifier = Modifier.padding(top = 5.dp)
        )
    }
}
