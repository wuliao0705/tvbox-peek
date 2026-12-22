package io.legado.app.ui.book.source.manage

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
 * 书源管理总览（18）：点底栏「书源管理」先落这里，再进完整管理列表。
 * 所有数字来自书源表/书架表/本次校验记录，不编造；原管理列表功能全保留，
 * 总览只是前置层（搜索/分组/状态卡点进列表时带上对应筛选）。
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

private val OverviewCardShape = RoundedCornerShape(
    topStart = 20.dp, topEnd = 7.dp, bottomEnd = 20.dp, bottomStart = 7.dp
)
private val OverviewChipShape = RoundedCornerShape(
    topStart = 999.dp, topEnd = 999.dp, bottomEnd = 999.dp, bottomStart = 8.dp
)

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
    val exploreEnabled = remember(allSources) {
        allSources.count { it.enabled && it.enabledExplore }
    }
    val needLogin = remember(allSources) { allSources.count { it.hasLoginUrl } }
    val groups = remember(allSources) {
        val counts = linkedMapOf<String, Int>()
        allSources.forEach { source ->
            source.bookSourceGroup.orEmpty()
                .split(',', '，', ';', '；')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .forEach { counts[it] = (counts[it] ?: 0) + 1 }
        }
        counts.entries.sortedByDescending { it.value }.map { it.key to it.value }
    }
    val checked = checkSuccess + checkFailed
    // 已校验源的平均响应（respondTime 出厂默认 180000 视为未测，不计入）。
    val respondSamples = remember(allSources) {
        allSources.map { it.respondTime }.filter { it in 1 until 180000 }
    }
    val avgRespondMs = if (respondSamples.isEmpty()) null
    else respondSamples.average().toLong()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(context.backgroundColor))
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        // 页头（15 规格：返回 + 标题 + 次级说明，不整条主色块）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_back),
                    contentDescription = null,
                    tint = style.primaryText,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "书源管理",
                    color = style.primaryText,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                Text(
                    text = if (total == 0) "还没有书源，先导入一套" else "启用 $enabled / 共 $total 个书源",
                    color = style.secondaryText,
                    fontSize = 12.sp,
                    maxLines = 1
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 映舟骨架：状态横幅置顶（启用数大字 + 占比条 + 全部书源主行动），
            // 导入四宫格紧随其后，不再沉底；搜索/统计/健康/分组/最近依次其后。
            OverviewCard(style = style) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (total == 0) "还没有书源" else "$enabled / $total",
                            color = style.primaryText,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                        Text(
                            text = if (total == 0) "先导入一套书源再开始阅读"
                            else "个书源已启用 · 发现可用 $exploreEnabled",
                            color = style.secondaryText,
                            fontSize = 12.sp,
                            maxLines = 1,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                    OverviewPrimaryButton(text = "全部书源", style = style) {
                        onOpenList(null)
                    }
                }
                if (total > 0) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(style.fieldSurface)
                    ) {
                        if (enabled > 0) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(enabled.toFloat() / total)
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(style.accent.copy(alpha = 0.75f))
                            )
                        }
                    }
                }
            }

            // 导入入口
            OverviewCard(style = style, title = "导入书源") {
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
                    .clip(OverviewChipShape)
                    .background(style.fieldSurface)
                    .border(1.dp, style.stroke, OverviewChipShape)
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

            // 状态总览卡：启用/停用/发现/需登录，点进列表带筛选
            OverviewCard(style = style) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    OverviewStat(
                        value = enabled.toString(), label = "已启用",
                        style = style, modifier = Modifier.weight(1f)
                    ) { onOpenList(QUERY_ENABLED) }
                    OverviewStat(
                        value = (total - enabled).toString(), label = "已停用",
                        style = style, modifier = Modifier.weight(1f)
                    ) { onOpenList(QUERY_DISABLED) }
                    OverviewStat(
                        value = exploreEnabled.toString(), label = "发现可用",
                        style = style, modifier = Modifier.weight(1f)
                    ) { onOpenList(null) }
                    OverviewStat(
                        value = needLogin.toString(), label = "需登录",
                        style = style, modifier = Modifier.weight(1f)
                    ) { onOpenList(QUERY_NEED_LOGIN) }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OverviewTonalButton("全部启用", style, Modifier.weight(1f), onEnableAll)
                    OverviewTonalButton("全部停用", style, Modifier.weight(1f), onDisableAll)
                }
            }

            // 当前阅读源
            if (!currentSourceName.isNullOrBlank()) {
                OverviewCard(style = style, title = "当前阅读") {
                    Text(
                        text = currentSourceName,
                        color = style.primaryText,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!currentBookName.isNullOrBlank()) {
                        Text(
                            text = "正在读《$currentBookName》",
                            color = style.secondaryText,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }
            }

            // 健康状态：本次校验记录 + 已测响应
            OverviewCard(style = style, title = "健康状态") {
                Text(
                    text = when {
                        isChecking -> "正在校验书源…"
                        checked > 0 -> "本次校验：成功 $checkSuccess · 失败 $checkFailed · 未校验 ${total - checked}"
                        avgRespondMs != null -> "已有 ${respondSamples.size} 个源测过响应，平均 ${avgRespondMs}ms"
                        else -> "还没校验过，进列表选中书源可批量校验"
                    },
                    color = style.secondaryText,
                    fontSize = 13.sp
                )
                if (checked > 0 && avgRespondMs != null) {
                    Text(
                        text = "已测响应 ${respondSamples.size} 个源，平均 ${avgRespondMs}ms",
                        color = style.secondaryText,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }

            // 分组
            if (groups.isNotEmpty()) {
                OverviewCard(style = style, title = "分组") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        groups.forEach { (name, count) ->
                            Box(
                                modifier = Modifier
                                    .clip(OverviewChipShape)
                                    .background(style.fieldSurface)
                                    .border(1.dp, style.stroke, OverviewChipShape)
                                    .clickable { onOpenList("group:$name") }
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                            ) {
                                Text(
                                    text = "$name · $count",
                                    color = style.primaryText,
                                    fontSize = 12.sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // 最近使用（书架最近阅读的书所用源）
            if (recentUses.isNotEmpty()) {
                OverviewCard(style = style, title = "最近使用") {
                    recentUses.forEachIndexed { index, use ->
                        if (index > 0) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(style.stroke)
                                    .padding(vertical = 4.dp)
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenList(use.sourceName) }
                                .padding(vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = use.sourceName,
                                    color = style.primaryText,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "《${use.bookName}》",
                                    color = style.secondaryText,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = formatRecentTime(use.lastReadTime),
                                color = style.secondaryText,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
        }
    }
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
    title: String? = null,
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
        if (title != null) {
            Text(
                text = title,
                color = style.primaryText,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(bottom = 8.dp)
            )
        }
        content()
    }
}

@Composable
private fun OverviewStat(
    value: String,
    label: String,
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
            text = value,
            color = style.primaryText,
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
        Text(
            text = label,
            color = style.secondaryText,
            fontSize = 11.sp,
            maxLines = 1,
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}

@Composable
private fun OverviewPrimaryButton(
    text: String,
    style: AppDialogStyle,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(OverviewChipShape)
            .background(style.accent.copy(alpha = 0.16f))
            .border(1.dp, style.accent.copy(alpha = 0.35f), OverviewChipShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(text = text, color = style.primaryText, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun OverviewTonalButton(
    text: String,
    style: AppDialogStyle,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(OverviewChipShape)
            .background(style.fieldSurface)
            .border(1.dp, style.stroke, OverviewChipShape)
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = text, color = style.primaryText, fontSize = 13.sp)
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
            .background(style.fieldSurface)
            .border(1.dp, style.stroke, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = style.primaryText,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = text,
            color = style.secondaryText,
            fontSize = 11.sp,
            maxLines = 1,
            modifier = Modifier.padding(top = 5.dp)
        )
    }
}
