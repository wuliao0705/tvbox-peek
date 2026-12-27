package dev.yingzhou.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 四专区统一骨架（哥哥 2026-12-26「阅读/直播/音乐/导入源整体大改造，
 * 图标/按键/功能/区块都升级，符合映舟风格基调」）。
 *
 * 此前四区各写一套：音乐自绘顶栏+实心 chip+两套区块标题，直播走
 * MediaTopBar，导入源强制暗色舞台+自绘眉题大标题，阅读 Archive 自有
 * 顶栏。结果是同 App 四张脸：页头高矮不一、选中态一处实心金一处玻璃金、
 * 区块标题有的带编号有的不带。
 *
 * 本文件是四区唯一骨架：页头（水痕+专区眉题·页名+真实副题+右动作）、
 * 区块标题（水痕锚点+标题+真实计数/说明+水痕引线+动作）、筛选 chip
 * （玻璃金选中/静默玻璃未选）、功能入口行（彩色玻璃图标块+标题副题+箭头）。
 * 颜色只从 colorScheme 取（主题/日夜/内置主题全跟随），专区差异只剩
 * 眉题文案与图标种子，不再各区一套配色。底栏四区本就共用 GlassBottomBar
 * （阅读 Archive 已投影同逻辑），不在此重复。
 */
enum class YzZone(val label: String, val iconSeed: String) {
    READING("阅读专区", "book"),
    LIVE("直播专区", "live"),
    MUSIC("音乐专区", "music-note"),
    IMPORT("导入源专区", "film"),
    HAIKUO("海阔专区", "grid"),
}

object YzZoneSpec {
    /** 页头标题字号：与 YzPageHeader 同档，四区同高。 */
    const val TITLE_SP = 21f
    const val EYEBROW_SP = 12f
    const val SECTION_TITLE_SP = 16f
    /** 筛选 chip 视觉高（触控由 minimumInteractiveComponentSize 补到 48）。 */
    val chipVisualHeight = 36.dp
    /** 功能入口行最小高。 */
    val entryRowMinHeight = 56.dp
    /** 入口行图标块。 */
    val entryIconSeat = 38.dp
}

/** 页头副题：只放真实状态，无真数据留空不编造；与眉题重复时省略。 */
fun yzZoneSubtitle(zone: YzZone, subtitle: String): String =
    subtitle.trim().takeUnless { it.isEmpty() || it == zone.label } ?: ""

/** 区块计数文案：真实条数才显，0/负数不摆假数字。 */
fun yzZoneCountLabel(count: Int?, unit: String): String =
    if (count != null && count > 0) "$count $unit" else ""

/**
 * 专区页头：水痕标记 + 「专区眉题 · 页名」+ 真实副题，动作贴右缘。
 * 与主界面 YzPageHeader 同高同字阶；返回键由调用方放 actions 前或
 * leading（直播/导入源有返回，音乐/阅读底栏返回主页不占顶栏）。
 */
@Composable
fun YzZoneHeader(
    zone: YzZone,
    pageTitle: String,
    subtitle: String = "",
    modifier: Modifier = Modifier,
    /** 调用方已给页边距时传 false，避免双叠边距（导入源浏览列）。 */
    pagePadding: Boolean = true,
    leading: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val sub = yzZoneSubtitle(zone, subtitle)
    Column(modifier.fillMaxWidth().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(
                start = if (pagePadding) YzSpace.page else 0.dp,
                end = if (pagePadding) YzSpace.rowGap else 0.dp,
                top = YzHeaderSpec.padTop, bottom = YzHeaderSpec.padBottom),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            leading()
            YzWakeMark(height = 18.dp)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(zone.label, fontSize = YzZoneSpec.EYEBROW_SP.sp,
                        lineHeight = 15.sp, fontWeight = FontWeight.Bold,
                        color = colors.onSurfaceVariant, maxLines = 1)
                    Text("·", color = colors.onSurfaceVariant)
                    Text(pageTitle, fontSize = YzZoneSpec.TITLE_SP.sp,
                        lineHeight = 25.sp, fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.4).sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
                if (sub.isNotEmpty()) Text(sub,
                    fontSize = YzHeaderSpec.subtitleSp.sp, lineHeight = 15.sp,
                    color = colors.onSurfaceVariant, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
            actions()
        }
        // 水痕收尾线与 YzPageHeader 同口径，四区页头下缘一致。
        Row(Modifier.fillMaxWidth().padding(horizontal = if (pagePadding) YzSpace.page else 0.dp)
            .height(4.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.width(30.dp).height(3.dp).clip(YzShape.prowBadge)
                .background(yzAccentBrush(colors.primary, colors.tertiary)))
            Box(Modifier.weight(1f).height(1.dp).background(
                Brush.horizontalGradient(listOf(
                    colors.outlineVariant.copy(alpha = YzAlpha.hairline + .18f),
                    Color.Transparent))))
        }
    }
}

/**
 * 区块标题：水痕锚点 + 标题 + 真实说明/计数 + 水痕引线 + 右动作。
 * 取代音乐两套标题、直播收藏标题、导入源分组标题的各自写法；
 * 不带编号（编号装饰已全 App 退出）。
 */
@Composable
fun YzZoneSectionTitle(
    title: String,
    note: String = "",
    modifier: Modifier = Modifier,
    actionLabel: String = "",
    onAction: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        YzWakeMark(height = 14.dp)
        Text(title, fontSize = YzZoneSpec.SECTION_TITLE_SP.sp, lineHeight = 20.sp,
            fontWeight = FontWeight.Bold, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        if (note.isNotBlank()) Text(note,
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false))
        Box(Modifier.weight(1f).height(1.dp).background(
            Brush.horizontalGradient(listOf(
                colors.primary.copy(alpha = .30f),
                colors.outlineVariant.copy(alpha = YzAlpha.hairline),
                Color.Transparent))))
        if (actionLabel.isNotBlank() && onAction != null) {
            YzZoneChip(actionLabel, selected = false, onClick = onAction)
        }
    }
}

/**
 * 筛选/分类 chip：选中玻璃金+✓+深色字，未选静默玻璃。
 * 取代音乐实心金 chip、导入源白字玻璃片、直播筛选片的各自选中态；
 * 纯标签（onClick=null）紧凑高不冒充可点。
 */
@Composable
fun YzZoneChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier
            .then(if (onClick != null)
                Modifier.selectable(selected = selected, enabled = enabled,
                    role = Role.Button) { onClick() } else Modifier)
            .alpha(if (enabled) 1f else YzAlpha.disabledRow)
            .yzLiquidGlass(colors, YzShape.prowControl, selected = selected,
                elevation = if (selected) 3.dp else 1.dp)
            .heightIn(min = if (onClick != null) YzZoneSpec.chipVisualHeight else 30.dp)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (selected) Text("✓", style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold, color = colors.onPrimary)
        Text(label, style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) colors.onPrimary else colors.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * 功能入口行：彩色液态玻璃图标块 + 标题/真实副题 + 右箭头。
 * 音乐「我的」三入口、直播源管理入口、导入源源行同口径；
 * 选中/使用中由 trailing 槽放玻璃金勾，不整行铺金面。
 */
@Composable
fun YzZoneEntryRow(
    icon: String,
    title: String,
    subtitle: String = "",
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {
        SvgIcon("chevron", null, Modifier.width(17.dp).height(17.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    },
) {
    Row(
        modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.selectable(selected = false,
                role = Role.Button) { onClick() } else Modifier)
            .heightIn(min = YzZoneSpec.entryRowMinHeight)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        YzGlassIconTile(glyph = icon, seed = icon, size = YzZoneSpec.entryIconSeat)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}

/** 入口行分隔线：左缩进对齐标题，四区同值。 */
@Composable
fun YzZoneEntryDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(start = 57.dp, end = 8.dp)
        .height(1.dp).background(MaterialTheme.colorScheme.outlineVariant
            .copy(alpha = YzAlpha.hairline)))
    Spacer(Modifier.height(0.dp))
}
