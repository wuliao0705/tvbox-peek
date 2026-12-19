package dev.yingzhou.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 主界面编号与英文眉题（夜航排版）：编号与底栏顺序同源
 * （首页 01 / 推荐 02 / 短剧 03 / 直播 04 / 阅读 05 / 音乐 06 / 设置 07），页头编号与底栏选中位一眼对位；
 * 调用方传 index/eyebrowEn 可覆盖，未知标题不编造、只显示原眉题。
 */
private val YZ_PAGE_INDEX = mapOf(
    "首页" to 1, "推荐" to 2, "短剧" to 3, "直播" to 4,
    "阅读" to 5, "音乐" to 6, "设置" to 7,
)
private val YZ_PAGE_EYEBROW_EN = mapOf(
    "首页" to "HOME", "推荐" to "DISCOVER", "短剧" to "DRAMA", "直播" to "LIVE",
    "阅读" to "READING", "音乐" to "MUSIC", "设置" to "SETTINGS", "片库" to "LIBRARY",
)

/** 页头收尾水痕线：左端船头强调段 + 向右渐隐拖尾，与区块引线同源。 */
@Composable
private fun YzWakeRule(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 船头强调段带色影发光 + 尾随短段拖尾，航迹有速度感而非一条死线。
            Box(
                Modifier.width(38.dp).height(4.dp)
                    .shadow(5.dp, YzShape.prowBadge, clip = false,
                        ambientColor = colors.primary.copy(alpha = YzAlpha.glow),
                        spotColor = colors.primary.copy(alpha = YzAlpha.glow))
                    .clip(YzShape.prowBadge)
                    .background(yzAccentBrush(colors.primary, colors.tertiary)),
            )
            Box(
                Modifier.width(14.dp).height(3.dp).clip(YzShape.prowBadge)
                    .background(colors.tertiary.copy(alpha = .45f)),
            )
            Box(
                Modifier.weight(1f).height(1.dp)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                colors.outlineVariant.copy(alpha = YzAlpha.hairline + .18f),
                                Color.Transparent,
                            ),
                        ),
                    ),
            )
        }
        // 页头下软影晕：标题区与滚动内容分层，内容滑入时有纵深。
        Box(
            Modifier.fillMaxWidth().height(8.dp).background(
                Brush.verticalGradient(listOf(
                    colors.primary.copy(alpha = .07f), Color.Transparent))),
        )
    }
}

/**
 * 各区块沉浸页头「夜航」：编号徽标 + 英文眉题 + 水痕引线 / 超大负字距标题 /
 * 弱化说明，动作槽下沉到标题基线行右侧。
 *
 * 按键位置重排（与底栏配合）：页头动作原在右上角（拇指最难够的死角），
 * 现下沉与标题/说明同行、贴右缘，滚动时拇指顺势可达；高频动作
 * （搜索/返回主页类）离内容区更近，低频信息（眉题/编号）上置只读。
 * 标题字号随长度自适应：短标题 34sp 超大、长标题收一档不截断成省略号墙。
 * eyebrow 为中文眉题、eyebrowEn 为英文眉题（主界面自动映射），
 * 两者都有时英文在前、中文在后以斜线分隔。
 */
@Composable
fun YzPageHeader(
    title: String,
    subtitle: String = "",
    modifier: Modifier = Modifier,
    eyebrow: String = "",
    index: Int? = null,
    eyebrowEn: String = "",
    actions: @Composable () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val pageIndex = index ?: YZ_PAGE_INDEX[title]
    val en = eyebrowEn.ifBlank { YZ_PAGE_EYEBROW_EN[title] ?: "" }
    val eyebrowText = when {
        en.isNotBlank() && eyebrow.isNotBlank() && eyebrow !in title -> "$en / $eyebrow"
        en.isNotBlank() -> en
        else -> eyebrow
    }
    Column(
        // 顶部安全区在页头内兜底：safeDrawing 含挖孔；调用方已加 statusBarsPadding 时
        // inset 消费机制只补差额，不会重复垫高。漏加的调用方也不会被状态栏遮挡。
        modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .fillMaxWidth(),
    ) {
        // 眉题行（只读信息上置）：斜切标记 + 编号 + 英文眉题 + 水痕引线到右缘。
        Row(
            Modifier.fillMaxWidth()
                .padding(start = YzSpace.page, end = YzSpace.page, top = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            YzWakeMark(height = 16.dp)
            if (pageIndex != null) YzIndexBadge(pageIndex)
            if (eyebrowText.isNotBlank()) YzEyebrow(eyebrowText)
            Box(
                Modifier.weight(1f).height(1.dp)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                colors.primary.copy(alpha = .42f),
                                colors.tertiary.copy(alpha = .18f),
                                Color.Transparent,
                            ),
                        ),
                    ),
            )
            Box(
                Modifier.width(5.dp).height(5.dp).clip(YzShape.prowBadge)
                    .background(colors.primary.copy(alpha = .55f)),
            )
        }
        // 标题行：超大标题 + 说明左置，动作下沉基线行贴右缘（拇指热区上沿）。
        Row(
            Modifier.fillMaxWidth()
                .padding(start = YzSpace.page, end = YzSpace.rowGap,
                    top = 10.dp, bottom = 14.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(YzSpace.headerActionGap),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.displayMedium.copy(
                        fontSize = if (title.length <= 6) 34.sp else 28.sp,
                        lineHeight = if (title.length <= 6) 40.sp else 34.sp,
                        letterSpacing = (-0.8).sp,
                    ),
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotBlank()) {
                    Row(
                        Modifier.padding(top = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Box(
                            Modifier.width(14.dp).height(3.dp)
                                .clip(YzShape.prowBadge)
                                .background(yzAccentBrush(
                                    colors.primary.copy(alpha = .75f),
                                    colors.tertiary.copy(alpha = .75f))),
                        )
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            // 动作与说明行底对齐：比标题顶低一档，离滚动内容与拇指都更近。
            Box(Modifier.padding(bottom = 2.dp)) { actions() }
        }
        YzWakeRule(Modifier.padding(start = YzSpace.page, end = YzSpace.page))
    }
}

/**
 * 子页页头（返回 + 标题 + 计数/动作）：取代各页原生 TopAppBar 自绘。
 * 返回键船头玻璃座锚左（与系统返回手势同侧），标题加大加粗负字距，
 * 计数改编号式 prow 徽标贴标题，动作贴右缘同行；底部水痕线收尾。
 * 与 YzPageHeader 同边距、同安全区口径，一级/二级页头左缘对齐。
 * actions 为 RowScope，调用方直接放 YzIconButton/MediaAction 等动作钮。
 */
@Composable
fun YzSubPageHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    count: Int? = null,
    onBack: (() -> Unit)? = null,
    eyebrow: String = "",
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .padding(start = YzSpace.chipGap, end = YzSpace.chipGap,
                    top = YzSpace.chipGap, bottom = YzSpace.rowGap),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YzSpace.chipGap),
        ) {
            if (onBack != null) {
                YzIconButton("arrow", "返回", onBack)
            } else {
                Spacer(Modifier.width(YzSpace.itemGap))
            }
            Column(Modifier.weight(1f)) {
                if (eyebrow.isNotBlank()) YzEyebrow(eyebrow)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(YzSpace.chipGap),
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.headlineSmall.copy(
                            letterSpacing = (-0.4).sp),
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (count != null) Box(
                        Modifier.shadow(3.dp, YzShape.prowBadge, clip = false,
                                ambientColor = colors.primary.copy(alpha = .22f),
                                spotColor = colors.primary.copy(alpha = .18f))
                            .clip(YzShape.prowBadge)
                            .background(Brush.linearGradient(listOf(
                                colors.primaryContainer.copy(alpha = .92f),
                                colors.primaryContainer.copy(alpha = .55f))))
                            .border(1.dp, yzSelectedEdgeBrush(colors.primary),
                                YzShape.prowBadge)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(
                            count.toString(),
                            style = MaterialTheme.typography.labelMedium.copy(
                                letterSpacing = .8.sp),
                            fontWeight = FontWeight.Bold,
                            color = colors.onPrimaryContainer,
                            maxLines = 1,
                        )
                    }
                }
                if (subtitle.isNotBlank()) Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            actions()
        }
        YzWakeRule(Modifier.padding(start = YzSpace.page, end = YzSpace.page))
    }
}
