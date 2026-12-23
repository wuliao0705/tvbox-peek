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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 全 App 紧凑页头规格（优化15，用户真机反馈顶部固定区过大难看不和谐）。
 *
 * 旧版三段式（编号徽标+英文眉题行 / 34sp 大标题 / 副标题）固定占约 141dp，
 * 滑动时整段不动压内容，且 07 SETTINGS、06 MUSIC 编号装饰与各页比例不一。
 * 新规格单行式：水痕标记 + 标题/副标题叠排（左）+ 动作（右），
 * 展开约 64dp、收缩约 56dp，各页同高同语言；编号徽标与英文眉题退出页头
 * （识别点只留船头形与水痕，眉题信息并入副标题或直接省略冗余）。
 * collapseFraction 0=展开、1=收缩：调用方按列表滚动传入，副标题淡出收高、
 * 标题收一档，动作键恒保留（搜索/返回滑多深都可达）。
 */
object YzHeaderSpec {
    /** 展开态标题字号（短标题）；长标题自动收一档。 */
    val titleSp = 21f
    val titleLongSp = 19f
    /** 收缩态标题字号。 */
    val titleCollapsedSp = 18f
    val subtitleSp = 12f
    /** 页头上下内边距：展开 / 收缩。 */
    val padTop = 8.dp
    val padBottom = 8.dp
    val padCollapsed = 4.dp
}

/**
 * 页头纯规则（优化53）：一级页与内页共用同一套标题字号/副题显隐判定，
 * 此前子页页头不随 collapse 收字号、内边距写死收缩档，与一级页两张脸。
 * subtitle 只放真实状态（如「3 个源 · 已启用 1 个」），无真数据就留空，
 * 不编造计数/状态文案。
 */
fun yzHeaderTitleSp(titleLength: Int, collapseFraction: Float): Float {
    val collapse = collapseFraction.coerceIn(0f, 1f)
    val base = if (titleLength <= 8) YzHeaderSpec.titleSp else YzHeaderSpec.titleLongSp
    return base + (YzHeaderSpec.titleCollapsedSp - base) * collapse
}

/** 副题显隐：空副题不占位；收缩到 0.98 后彻底收起（此前 alpha 淡出占高）。 */
fun yzHeaderSubtitleVisible(subtitle: String, collapseFraction: Float): Boolean =
    subtitle.isNotBlank() && collapseFraction.coerceIn(0f, 1f) < 0.98f

/** 页头纵向内边距随收缩插值（展开 8 → 收缩 4），一级/内页同公式。 */
fun yzHeaderPadDp(collapseFraction: Float): Float {
    val collapse = collapseFraction.coerceIn(0f, 1f)
    return YzHeaderSpec.padTop.value +
        (YzHeaderSpec.padCollapsed.value - YzHeaderSpec.padTop.value) * collapse
}

/** 页头收尾水痕线（紧凑版）：左端船头强调段 + 向右渐隐发丝线，不再带软影晕占高。 */
@Composable
private fun YzWakeRule(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().height(4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.width(30.dp).height(3.dp).clip(YzShape.prowBadge)
                .background(yzAccentBrush(colors.primary, colors.tertiary)),
        )
        Box(
            Modifier.width(10.dp).height(2.dp).clip(YzShape.prowBadge)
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
}

/**
 * 一级页紧凑页头：水痕标记 + 标题/副标题 + 右侧动作，单行约 64dp。
 * leading 放返回键等左置动作（与系统返回手势同侧）；actions 贴右缘拇指热区。
 * index/eyebrowEn 保留签名兼容旧调用，编号与英文眉题不再渲染（优化15）；
 * eyebrow 中文眉题在无副标题时作副标题显示，有副标题时省略冗余。
 */
@Composable
fun YzPageHeader(
    title: String,
    subtitle: String = "",
    modifier: Modifier = Modifier,
    eyebrow: String = "",
    index: Int? = null,
    eyebrowEn: String = "",
    collapseFraction: Float = 0f,
    leading: @Composable () -> Unit = {},
    actions: @Composable () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val collapse = collapseFraction.coerceIn(0f, 1f)
    val sub = subtitle.ifBlank { eyebrow }
    val titleSp = yzHeaderTitleSp(title.length, collapse)
    val pad = yzHeaderPadDp(collapse).dp
    Column(
        // 顶部安全区在页头内兜底：safeDrawing 含挖孔；调用方已加 statusBarsPadding 时
        // inset 消费机制只补差额，不会重复垫高。漏加的调用方也不会被状态栏遮挡。
        modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 横屏/平板与内页内容同限宽 840 居中，标题左缘与内容左缘恒对齐（优化53）。
        Column(Modifier.widthIn(max = YzInnerSpec.contentMaxWidth).fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(
                    start = YzSpace.page, end = YzSpace.rowGap,
                    top = pad, bottom = pad,
                ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                leading()
                YzWakeMark(height = 18.dp)
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        fontSize = titleSp.sp,
                        lineHeight = (titleSp * 1.18f).sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.4).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() },
                    )
                    if (yzHeaderSubtitleVisible(sub, collapse)) {
                        Text(
                            sub,
                            fontSize = YzHeaderSpec.subtitleSp.sp,
                            lineHeight = (YzHeaderSpec.subtitleSp * 1.25f).sp,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.alpha(1f - collapse),
                        )
                    }
                }
                actions()
            }
            YzWakeRule(Modifier.padding(start = YzSpace.page, end = YzSpace.page))
        }
    }
}

/**
 * 子页/内页页头（返回 + 标题 + 真实状态副题 + 计数/动作）：与 YzPageHeader
 * 同规格同高同收缩公式（优化53 统一，此前子页不收字号、内边距写死）。
 * subtitle 只放真实状态（如条目数/启用数/当前值），无真数据留空不编造；
 * count 是真实条目数徽标。返回键船头玻璃座锚左，动作贴右缘拇指热区。
 */
@Composable
fun YzSubPageHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    count: Int? = null,
    onBack: (() -> Unit)? = null,
    eyebrow: String = "",
    collapseFraction: Float = 0f,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val collapse = collapseFraction.coerceIn(0f, 1f)
    val sub = subtitle.ifBlank { eyebrow }
    val titleSp = yzHeaderTitleSp(title.length, collapse)
    val pad = yzHeaderPadDp(collapse).dp
    Column(
        modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = YzInnerSpec.contentMaxWidth).fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(
                    start = YzSpace.chipGap, end = YzSpace.rowGap, // 右缘与 YzPageHeader 同 12dp，动作键右缘全页对齐（优化16）
                    top = pad, bottom = pad,
                ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(YzSpace.chipGap),
            ) {
                if (onBack != null) {
                    YzIconButton("arrow", "返回", onBack)
                } else {
                    Spacer(Modifier.width(YzSpace.itemGap))
                }
                Column(Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(YzSpace.chipGap),
                    ) {
                        Text(
                            title,
                            fontSize = titleSp.sp,
                            lineHeight = (titleSp * 1.18f).sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.4).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                                .semantics { heading() },
                        )
                        if (count != null) Box(
                            Modifier.clip(YzShape.prowBadge)
                                .background(colors.surfaceContainerHigh.copy(alpha = .55f))
                                .border(1.dp, colors.outlineVariant.copy(alpha = .45f),
                                    YzShape.prowBadge)
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        ) {
                            Text(
                                count.toString(),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    letterSpacing = .6.sp),
                                fontWeight = FontWeight.Bold,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                    if (yzHeaderSubtitleVisible(sub, collapse)) Text(
                        sub,
                        fontSize = YzHeaderSpec.subtitleSp.sp,
                        lineHeight = (YzHeaderSpec.subtitleSp * 1.25f).sp,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.alpha(1f - collapse),
                    )
                }
                actions()
            }
            YzWakeRule(Modifier.padding(start = YzSpace.page, end = YzSpace.page))
        }
    }
}

/**
 * 内页页头入口（优化53 路F）：各功能内页统一用这个名字接线，
 * 内部即 YzSubPageHeader 同一实现，不出现第二套页头。
 * onBack 必填（内页恒有返回），subtitle 传真实状态、无则留空。
 */
@Composable
fun YzInnerPageHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    count: Int? = null,
    collapseFraction: Float = 0f,
    actions: @Composable RowScope.() -> Unit = {},
) {
    YzSubPageHeader(
        title = title,
        modifier = modifier,
        subtitle = subtitle,
        count = count,
        onBack = onBack,
        collapseFraction = collapseFraction,
        actions = actions,
    )
}
