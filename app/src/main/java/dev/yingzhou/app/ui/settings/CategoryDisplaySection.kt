package dev.yingzhou.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.home.CategoryDisplayRules
import dev.yingzhou.app.ui.home.CategoryDisplayStore
import dev.yingzhou.app.ui.home.CategoryMotionTier
import dev.yingzhou.app.ui.home.HomeThemeStore

/**
 * 设置「分类显示」：进分类几卡一行、动态效果档位、主界面分类
 * 小显示、整页沉浸背景、二级筛选默认展开。与首页功能区同一
 * 真源（CategoryDisplayStore），改完回首页/分类页即时生效；
 * 二级筛选的位置/布局/颜色/字号是主题的事，在外观页首页布局
 * 「分类/筛选与站源/配色」节细调或主题文件 detail 里改。
 */
@Composable
internal fun CategoryDisplaySection() {
    val context = LocalContext.current
    val store = remember(context) { CategoryDisplayStore.get(context) }
    val prefs by store.state.collectAsState()
    val layout by remember(context) { HomeThemeStore.get(context) }
        .state.collectAsState()
    val placementLabel = when (CategoryDisplayRules.filterPlacement(layout)) {
        "aboveRail" -> "分类轨上方"
        "button" -> "筛选按键（点开展开）"
        else -> "分类轨下方"
    }
val filterLayoutLabel = "小胶囊横滑"
    Column(verticalArrangement = Arrangement.spacedBy(SettingsVisualRules.SECTION_GAP_DP.dp)) {
        SettingsSection(
            "进入分类后几卡一行",
description = "只影响分类页网格，宽屏自动增列。",
        ) {
            listOf(
                0 to ("跟随主题" to "当前主题 ${layout.effectiveColumns} 列（宽屏自动增列）"),
                2 to ("2 卡一行" to "大卡看封面"),
                3 to ("3 卡一行" to "与多数主题一致"),
                4 to ("4 卡一行" to "小卡多看几部"),
            ).forEachIndexed { index, (value, labels) ->
                if (index > 0) SettingsDivider()
                SettingsChoiceRow(labels.first, labels.second,
                    selected = prefs.columnsPerRow == value) {
                    store.update { it.copy(columnsPerRow = value) }
                }
            }
        }
        SettingsSection(
            "动态效果",
description = "分类进入与选中过渡；系统关动画时恒关。",
        ) {
            listOf(
                CategoryMotionTier.EXPRESSIVE to
                    ("灵动" to "错峰升起+微缩放，分类进入最有动感"),
                CategoryMotionTier.SUBTLE to
                    ("轻柔" to "只淡入微升，克制省电"),
                CategoryMotionTier.OFF to
                    ("关闭" to "直接落位，无进入动画"),
            ).forEachIndexed { index, (tier, labels) ->
                if (index > 0) SettingsDivider()
                SettingsChoiceRow(labels.first, labels.second,
                    selected = prefs.motionTier == tier) {
                    store.update { it.copy(motionTier = tier) }
                }
            }
        }
        SettingsSection(
            "主界面显示",
description = "小显示在大图下方；沉浸背景随片目变化。",
        ) {
            SettingsSwitchRow(
                "分类小显示",
                if (prefs.showMiniCategories) "已开启 · 大图下方小图块点按进分类"
                else "已关闭 · 只留吸顶分类轨",
                checked = prefs.showMiniCategories,
                onCheckedChange = { on ->
                    store.update { it.copy(showMiniCategories = on) }
                },
                icon = "grid",
            )
            SettingsDivider()
            SettingsSwitchRow(
                "整页沉浸背景",
                if (prefs.immersiveBackdrop)
                    "已开启 · 当前主题样式「" +
                        when (layout.detail.s("backdropStyle")) {
                            "glow" -> "主题光晕"
                            "none" -> "无（主题已关）"
                            else -> "片目氛围图"
                        } + "」"
                else "已关闭 · 纯页面底色",
                checked = prefs.immersiveBackdrop,
                onCheckedChange = { on ->
                    store.update { it.copy(immersiveBackdrop = on) }
                },
                icon = "layers",
            )
            SettingsDivider()
            SettingsSwitchRow(
                "二级筛选默认展开",
                "当前主题二级筛选在$placementLabel、$filterLayoutLabel；" +
                    if (prefs.filterDefaultExpanded)
                        "按键式时进分类直接展开面板"
                    else "按键式时进分类先收起，点「筛选」展开",
                checked = prefs.filterDefaultExpanded,
                onCheckedChange = { on ->
                    store.update { it.copy(filterDefaultExpanded = on) }
                },
                icon = "filter",
            )
        }
        SettingsSection(
            "主题管长相",
description = "位置、颜色与字号在外观页首页布局里细调。当前：${prefs.statusLabel()}。",
        ) {}
    }
}
