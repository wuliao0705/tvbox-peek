package dev.yingzhou.app.ui.settings

import dev.yingzhou.app.ui.yzLiquidGlass

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.data.BadgeGroup
import dev.yingzhou.app.data.BadgeKind
import dev.yingzhou.app.data.BadgeLayout
import dev.yingzhou.app.data.BadgeRatingSystem
import dev.yingzhou.app.data.BadgeSettings
import dev.yingzhou.app.data.BadgeSettingsStore
import dev.yingzhou.app.data.BadgeStyle
import dev.yingzhou.app.data.MediaBadges
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.ui.YzShape
import dev.yingzhou.app.ui.YzSlider
import dev.yingzhou.app.ui.medialist.BadgeRow
import kotlin.math.roundToInt

/**
 * 徽章设置（2026-12-25 徽章全显示）：分组开关 + 单枚开关（点按）+
 * 置顶（长按，★ 标）+ 分级标识/样式/排列/大小/每行枚数/无识别
 * 隐藏/多组同时匹配，每项都真接卡片渲染，改完立即生效并落盘。
 * 只显示真实识别到的，无数据不编造。徽章包商店无包源协议，不摆假入口。
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun BadgeSettingsSection() {
    val context = LocalContext.current
    val store = remember { BadgeSettingsStore(context) }
    var settings by remember { mutableStateOf(store.read()) }
    fun update(value: BadgeSettings) {
        settings = value.normalized(); store.write(settings)
    }
    // 识别预览：真实识别规则跑示例片（字段齐全时全显），不编徽章。
    val preview = MediaBadges.forVod(
        Vod(
            vodName = "庆余年 第二季 4K 杜比视界 10bit 60帧 H.265 杜比全景声 DDP 内嵌字幕 中字 限制级 腾讯视频 Netflix",
            vodRemarks = "更新至36集", vodArea = "中国大陆",
            vodDoubanScore = "8.5", vodScore = "8.2", vodYear = "2024",
            vodDuration = "45分钟", vodClass = "剧情",
        ), settings).map { it.label }

    SettingsSection("徽章",
        description = "评分 · 分辨率 · HDR · 编码 · 音频 · 字幕 · 产地 · 年份时长类型 · 评级 · 平台，真实识别到的全显示。") {
        Column(Modifier.padding(horizontal = dev.yingzhou.app.ui.YzSpace.page,
            vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(SettingsVisualRules.INNER_GAP_DP.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(SettingsVisualRules.INNER_GAP_DP.dp)) {
                Text("识别预览", style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold)
                Text("庆余年 第二季 · 更新至 36 集",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            // 识别预览进液态玻璃舱：与下方分组同材质，右上角真实枚数。
            Box(Modifier.fillMaxWidth()
                .yzLiquidGlass(
                    MaterialTheme.colorScheme, YzShape.prowControl)
                .padding(horizontal = 10.dp, vertical = 8.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("当前设置下显示",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.weight(1f))
                        Text("${preview.size} 枚",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary)
                    }
                    BadgeRow(preview, showEmptyPlaceholder = true)
                }
            }

            Text("分组与单枚开关", style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold)
            Text("整组开关管一组；点按单枚开/关，长按置顶（★ 排最前，再长按取消）。关了卡片上真隐藏。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        BadgeGroup.entries.forEach { group ->
            val kinds = BadgeKind.ofGroup(group)
            val onCount = kinds.count { it !in settings.disabledKinds }
            SettingsSwitchRow(group.title,
                "已开 $onCount/${kinds.size} · " +
                    kinds.joinToString(" · ") { it.title },
                checked = settings.isGroupEnabled(group),
                onCheckedChange = { on ->
                    update(settings.copy(disabledGroups =
                        if (on) settings.disabledGroups - group
                        else settings.disabledGroups + group))
                },
                icon = badgeGroupIcon(group))
            FlowRow(
                Modifier.padding(horizontal = dev.yingzhou.app.ui.YzSpace.page,
                    vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(SettingsVisualRules.CHIP_GAP_DP.dp),
                verticalArrangement = Arrangement.spacedBy(SettingsVisualRules.CHIP_GAP_DP.dp)) {
                BadgeKind.ofGroup(group).forEach { kind ->
                    val enabled = kind !in settings.disabledKinds &&
                        settings.isGroupEnabled(group)
                    val pinned = kind in settings.pinnedKinds
                    BadgeToggleChip(
                        label = (if (pinned) "★ " else "") + kind.title,
                        enabled = enabled,
                        onClick = {
                            update(settings.copy(disabledKinds =
                                if (kind in settings.disabledKinds)
                                    settings.disabledKinds - kind
                                else settings.disabledKinds + kind))
                        },
                        onLongClick = {
                            update(settings.copy(pinnedKinds =
                                if (pinned) settings.pinnedKinds - kind
                                else settings.pinnedKinds + kind))
                        })
                }
            }
            SettingsDivider()
        }
        Column(Modifier.padding(horizontal = dev.yingzhou.app.ui.YzSpace.page,
            vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(SettingsVisualRules.INNER_GAP_DP.dp)) {
            Text("分级标识", style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold)
            Text("片名带分级时按哪套显示，不编造分级；不显示则评级徽章全隐藏。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(SettingsVisualRules.CHIP_GAP_DP.dp),
                verticalArrangement = Arrangement.spacedBy(SettingsVisualRules.CHIP_GAP_DP.dp)) {
                BadgeRatingSystem.entries.forEach { system ->
                    dev.yingzhou.app.ui.YzChip(system.title,
                        selected = settings.ratingSystem == system,
                        onClick = { update(settings.copy(ratingSystem = system)) })
                }
            }

            Text("样式与排列", style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(SettingsVisualRules.CHIP_GAP_DP.dp),
                verticalArrangement = Arrangement.spacedBy(SettingsVisualRules.CHIP_GAP_DP.dp)) {
                BadgeStyle.entries.forEach { style ->
                    dev.yingzhou.app.ui.YzChip(style.title,
                        selected = settings.style == style,
                        onClick = { update(settings.copy(style = style)) })
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(SettingsVisualRules.CHIP_GAP_DP.dp),
                verticalArrangement = Arrangement.spacedBy(SettingsVisualRules.CHIP_GAP_DP.dp)) {
                BadgeLayout.entries.forEach { layout ->
                    dev.yingzhou.app.ui.YzChip(layout.title,
                        selected = settings.layout == layout,
                        onClick = { update(settings.copy(layout = layout)) })
                }
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("徽章大小", style = MaterialTheme.typography.labelMedium)
                YzSlider(settings.sizePx.toFloat(),
                    { update(settings.copy(sizePx = it.roundToInt())) },
                    valueRange = 9f..16f, modifier = Modifier.weight(1f))
                Text("${settings.sizePx}px", style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("每行最多", style = MaterialTheme.typography.labelMedium)
                YzSlider(settings.perRow.toFloat(),
                    { update(settings.copy(perRow = it.roundToInt())) },
                    valueRange = 1f..8f, modifier = Modifier.weight(1f))
                Text("${settings.perRow} 枚", style = MaterialTheme.typography.bodySmall)
            }
            Text("每行枚数只管双排分行，不截断总数；单排/轮播横滑看全。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SettingsSwitchRow("无识别时隐藏徽章行",
            "关：无识别的卡片显示「无徽章识别」占位",
            checked = settings.hideWhenEmpty,
            onCheckedChange = { update(settings.copy(hideWhenEmpty = it)) },
            icon = "eye-off")
        SettingsDivider()
        SettingsSwitchRow("多组同时匹配",
            "开：各分组徽章一起显示；关：只显优先级最高的一组",
            checked = settings.multiPack,
            onCheckedChange = { update(settings.copy(multiPack = it)) },
            icon = "cards")
        SettingsDivider()
        SettingsNavigationRow("恢复默认", "分组/单枚/置顶/分级/样式/排列/大小回到默认",
            onClick = { update(BadgeSettings.DEFAULT) }, icon = "refresh")
    }
}

/** 单枚徽章开关芯片：点按开/关、长按置顶，关态置灰划线感（低透明）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BadgeToggleChip(
    label: String, enabled: Boolean,
    onClick: () -> Unit, onLongClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Text(label,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = if (enabled) FontWeight.SemiBold else FontWeight.Normal,
        textDecoration = if (enabled) null else TextDecoration.LineThrough,
        color = if (enabled) c.onPrimary
            else c.onSurfaceVariant.copy(alpha = .55f),
        modifier = Modifier.clip(YzShape.prowBadge)
            .background(if (enabled)
                dev.yingzhou.app.ui.yzLiquidGoldBrush(c)
                else dev.yingzhou.app.ui.yzLiquidQuietBrush(c))
            .background(dev.yingzhou.app.ui.yzLiquidSheenBrush())
            .border(1.dp,
                dev.yingzhou.app.ui.yzLiquidEdgeBrush(c, selected = enabled),
                YzShape.prowBadge)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .semantics { contentDescription =
                "$label，${if (enabled) "已开启" else "已关闭"}，点按切换，长按置顶" }
            .padding(horizontal = 9.dp, vertical = 5.dp),
        maxLines = 1)
}

/** 分组图标区分（2026-12-26 升级）：十组各一语义字形+标题取色，
 * 不再全是粉色 layers；颜色由图标座按标题固定归位/哈希。 */
private fun badgeGroupIcon(group: BadgeGroup): String = when (group) {
    BadgeGroup.SCORE -> "favorite"
    BadgeGroup.RESOLUTION -> "hd"
    BadgeGroup.HDR -> "contrast"
    BadgeGroup.CODEC -> "code"
    BadgeGroup.AUDIO -> "speaker"
    BadgeGroup.SUBTITLE -> "subtitle"
    BadgeGroup.ORIGIN -> "globe"
    BadgeGroup.INFO -> "calendar"
    BadgeGroup.RATING -> "shield"
    BadgeGroup.STATUS -> "refresh"
}
