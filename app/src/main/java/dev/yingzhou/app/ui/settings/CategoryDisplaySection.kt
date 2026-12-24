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
    val filterLayoutLabel = when (CategoryDisplayRules.filterLayout(layout)) {
        "wrap" -> "展开平铺"
        "grid" -> "等宽网格 ${CategoryDisplayRules.filterColumns(layout)} 列"
        else -> "维度行横滑"
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SettingsSection(
            "进入分类后几卡一行",
            description = "只影响分类/文件夹页片目网格，精选首页仍按主题列数；" +
                "宽屏不被手机档位砍小，列表卡恒一列、横卡手机最多两列。",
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
            description = "点分类进入时卡片错峰升起、分类胶囊选中过渡、" +
                "沉浸背景交叉淡入。系统开启「移除动画」时恒关闭，不受此档位影响。",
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
            description = "分类小显示在精选首页大图下方（沉浸形态已有全部分类图块不重复）；" +
                "沉浸背景铺满整个主界面随当前片目/分类变化，样式与强度由主题决定。",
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
            description = "二级分类的位置（轨下/轨上/筛选按键）、布局（行式/平铺/网格列数）、" +
                "颜色与字号、分类小显示样式、沉浸背景样式都在主题里：" +
                "外观页 → 首页布局 →「分类 / 筛选与站源 / 配色」节可细调，" +
                "主题文件 home.detail 同名字段导入即生效。当前状态：${prefs.statusLabel()}。",
        ) {}
    }
}
