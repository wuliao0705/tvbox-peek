package dev.yingzhou.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.data.BadgeLayout
import dev.yingzhou.app.data.BadgeRatingSystem
import dev.yingzhou.app.data.BadgeSettings
import dev.yingzhou.app.data.BadgeSettingsStore
import dev.yingzhou.app.data.BadgeStyle
import dev.yingzhou.app.data.MediaBadges
import dev.yingzhou.app.ui.YzSlider
import kotlin.math.roundToInt

/**
 * 徽章设置（2026-12-24 预览核对补齐）：平台·画质·分级·角标，
 * 只显示真实识别到的。分级标识/样式排版/大小/每行最多/
 * 无识别隐藏/多包同时匹配，改动落盘并同步进程内状态。
 * 徽章包商店/自定义源未接线（无包源协议），不摆假入口。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BadgeSettingsSection() {
    val context = LocalContext.current
    val store = remember { BadgeSettingsStore(context) }
    var settings by remember { mutableStateOf(store.read()) }
    fun update(value: BadgeSettings) {
        settings = value.normalized(); store.write(settings)
    }
    // 识别预览：用真实识别规则跑示例片名，不编徽章。
    val preview = MediaBadges.of("庆余年 第二季 4K 杜比视界 更新至36集", limit = 8)

    SettingsSection("徽章",
        description = "平台 · 画质 · 分级 · 角标，只显示真实识别到的。") {
        Column(Modifier.padding(horizontal = dev.yingzhou.app.ui.YzSpace.page,
            vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("识别预览", style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold)
            Text("庆余年 第二季 · 2024 · 剧情 · 更新至 36 集",
                style = MaterialTheme.typography.bodyMedium)
            if (settings.rowVisible(preview)) FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                settings.apply(preview).forEach { badge ->
                    dev.yingzhou.app.ui.YzChip(badge, selected = true, onClick = {})
                }
            } else Text("无识别时隐藏徽章行，不摆空徽章",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)

            Text("分级标识", style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold)
            Text("片名带分级时按哪套显示；不显示则整枚隐藏，不编造分级。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BadgeRatingSystem.entries.forEach { system ->
                    dev.yingzhou.app.ui.YzChip(system.title,
                        selected = settings.ratingSystem == system,
                        onClick = { update(settings.copy(ratingSystem = system)) })
                }
            }

            Text("样式与排版", style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BadgeStyle.entries.forEach { style ->
                    dev.yingzhou.app.ui.YzChip(style.title,
                        selected = settings.style == style,
                        onClick = { update(settings.copy(style = style)) })
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BadgeLayout.entries.forEach { layout ->
                    dev.yingzhou.app.ui.YzChip(layout.title,
                        selected = settings.layout == layout,
                        onClick = { update(settings.copy(layout = layout)) })
                }
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("徽章大小", style = MaterialTheme.typography.labelLarge)
                YzSlider(settings.sizePx.toFloat(),
                    { update(settings.copy(sizePx = it.roundToInt())) },
                    valueRange = 9f..16f, modifier = Modifier.weight(1f))
                Text("${settings.sizePx}px", style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("每行最多", style = MaterialTheme.typography.labelLarge)
                YzSlider(settings.perRow.toFloat(),
                    { update(settings.copy(perRow = it.roundToInt())) },
                    valueRange = 1f..8f, modifier = Modifier.weight(1f))
                Text("${settings.perRow} 枚", style = MaterialTheme.typography.bodySmall)
            }
        }
        SettingsSwitchRow("无识别时隐藏徽章行",
            "短剧 / 无 TMDB 也一样，不摆空徽章",
            checked = settings.hideWhenEmpty,
            onCheckedChange = { update(settings.copy(hideWhenEmpty = it)) },
            icon = "eye-off")
        SettingsDivider()
        SettingsSwitchRow("多包同时匹配",
            "开：已启用包一起识别去重；关：只用优先级最高的一包",
            checked = settings.multiPack,
            onCheckedChange = { update(settings.copy(multiPack = it)) },
            icon = "layers")
        SettingsDivider()
        SettingsNavigationRow("恢复默认", "分级/样式/排版/大小回到默认",
            onClick = { update(BadgeSettings.DEFAULT) }, icon = "refresh")
    }
}
