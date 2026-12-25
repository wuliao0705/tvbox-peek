package dev.yingzhou.app.ui.settings

import dev.yingzhou.app.ui.YzSlider


import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.YzMotion
import dev.yingzhou.app.ui.YzWakeMark
import dev.yingzhou.app.ui.yzLiquidGlass
import dev.yingzhou.app.ui.yzOutlinedTextFieldColors
import dev.yingzhou.app.ui.rememberYzReducedMotion
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// 作者：无聊
// 弹幕聚合设置（设置-工具与插件内嵌）。原「更多区块」页只有音乐音源一节，
// 与音乐专区「我的」音源管理双入口重复且路由实际不可达（onBlocks 链零引用），
// 2026-12-19 合并：音源管理只留音乐专区一处，本文件只留弹幕节。
// 函数名 DanmakuSettingsSection：远端残留 BlocksHubScreen 内有同签名
// DanmakuSection 定义，改名消除重载冲突与设置页调用歧义（本地无该文件）。

/** 折叠卡：头部整行可点（标题+状态摘要+展开/收起），内容区只在展开时占高。 */
@Composable
private fun BlockCard(
    title: String,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    SettingsSection("") {
        Surface(onClick = onToggle, color = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.heightIn(min = SettingsInnerPageRules.ROW_MIN_DP.dp)
                .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = SettingsVisualRules.ROW_PAD_V_DP.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    Text(summary, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
                Text(if (expanded) "收起" else "展开",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary)
                val chevronRotation by animateFloatAsState(
                    if (expanded) 90f else 0f,
                    if (rememberYzReducedMotion()) snap() else YzMotion.inPlace(),
                    label = "blockChevron")
                dev.yingzhou.app.ui.SvgIcon("chevron", null,
                    Modifier.graphicsLayer { rotationZ = chevronRotation },
                    tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 18.dp)
            }
        }
        // 展开 medium1 入、收起 short4 出（关比开快）；系统关动画时
        // 不做高度形变、只短淡入，内容不靠动效承载。
        val reducedMotion = rememberYzReducedMotion()
        AnimatedVisibility(visible = expanded,
            enter = if (reducedMotion) fadeIn(YzMotion.inPlace(YzMotion.short2))
                else expandVertically(YzMotion.enter(YzMotion.medium1)) +
                    fadeIn(YzMotion.inPlace()),
            exit = if (reducedMotion) fadeOut(YzMotion.inPlace(YzMotion.short2))
                else shrinkVertically(YzMotion.exit()) +
                    fadeOut(YzMotion.inPlace())) {
            Column(Modifier.padding(start = dev.yingzhou.app.ui.YzSpace.page,
                    end = dev.yingzhou.app.ui.YzSpace.page, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(SettingsVisualRules.INNER_GAP_DP.dp), content = content)
        }
    }
}



/** 弹幕子组标题：水痕锚点+小标题，连接/过滤/显示三组一眼分清。 */
@Composable
private fun DanmakuGroupTitle(title: String, trailing: String = "") {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        YzWakeMark(height = 12.dp)
        Text(title, style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (trailing.isNotBlank()) Text(trailing,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun DanmakuSettingsSection(expanded: Boolean, onToggle: () -> Unit, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val store = remember { dev.yingzhou.app.player.DanmakuPrefsStore(context) }
    // 优化07：地址/历史与播放功能区弹幕页同一数据源 DanmakuConfigStore，
    // 两处改一处另一处打开即同步（启用项同步回 serviceBase，播放链不变）。
    val configStore = remember { dev.yingzhou.app.player.DanmakuConfigStore(context) }
    var prefs by remember { mutableStateOf(store.read()) }
    var baseText by remember { mutableStateOf(configStore.activeBase()) }
    var savedBase by remember { mutableStateOf(configStore.activeBase()) }
    fun saveBase(raw: String): String {
        // 空=清除全部历史与启用地址（防旧历史把已清地址复活）；
        // 非空校验后入历史并启用，校验失败返回空串由调用方提示。
        if (raw.isBlank()) { configStore.clearAll(); return "" }
        val check = dev.yingzhou.app.player.DanmakuConfigs.validateInput(raw)
        if (!check.ok) return ""
        configStore.upsert("", check.base, activate = true)
        return configStore.activeBase()
    }
    fun update(next: dev.yingzhou.app.player.DanmakuPrefs) {
        prefs = next.normalized(); store.write(prefs)
    }
    val summary = SettingsInnerPageRules.danmakuSummary(
        prefs.enabled, savedBase.isNotBlank())
    BlockCard("弹幕", summary, expanded, onToggle) {
        SettingsSwitchRow("启用弹幕", "播放时自动加载；控件操作不影响滚动",
            checked = prefs.enabled,
            onCheckedChange = { update(prefs.copy(enabled = it)) }, icon = "layers")
        DanmakuGroupTitle("连接")
        var probeBusy by remember { mutableStateOf(false) }
        var probeStatus by remember { mutableStateOf("") }
        val probeScope = rememberCoroutineScope()
        Row(Modifier.fillMaxWidth()
            .yzLiquidGlass(MaterialTheme.colorScheme, RoundedCornerShape(14.dp))
            .padding(8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(baseText, { baseText = it },
                label = { Text("弹幕 API 地址") },
                placeholder = { Text("https://example.com/TOKEN") }, singleLine = true,
                colors = yzOutlinedTextFieldColors(),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f))
            dev.yingzhou.app.ui.YzPrimaryButton("保存", onClick = {
                val wasBlank = baseText.isBlank()
                val saved = saveBase(baseText)
                if (!wasBlank && saved.isBlank()) {
                    onMessage(dev.yingzhou.app.player.DanmakuConfigs
                        .validateInput(baseText).error)
                } else {
                    baseText = saved; savedBase = saved
                    onMessage(if (wasBlank) "已清空弹幕 API 地址" else "弹幕 API 地址已保存")
                }
            })
            dev.yingzhou.app.ui.YzTonalButton(
                if (probeBusy) "探活中…" else "探活", onClick = {
                // 探活先保存：旧版只探不存，用户探活成功没点保存，
                // 播放页仍是旧/空地址，表现为弹幕用不了。
                val saved = saveBase(baseText)
                if (saved.isBlank()) {
                    probeStatus = dev.yingzhou.app.player.DanmakuConfigs
                        .validateInput(baseText).error
                    return@YzTonalButton
                }
                baseText = saved; savedBase = saved
                probeBusy = true
                probeScope.launch {
                    val result = dev.yingzhou.app.player.DanmakuRepository
                        .probe(savedBase)
                    probeStatus = result.message
                    probeBusy = false
                }
            }, enabled = !probeBusy && baseText.isNotBlank())
        }
        if (probeStatus.isNotBlank()) Text(probeStatus,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth()
                .yzLiquidGlass(MaterialTheme.colorScheme, RoundedCornerShape(12.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp))
        // 历史链接：点选切换启用，清空一键清历史与启用地址。
        var historyTick by remember { mutableIntStateOf(0) }
        val history = remember(historyTick) { configStore.list() }
        if (history.isNotEmpty()) {
            DanmakuGroupTitle("历史链接", "${history.size} 条")
            history.forEach { item ->
                Row(Modifier.fillMaxWidth()
                    .yzLiquidGlass(MaterialTheme.colorScheme, RoundedCornerShape(12.dp),
                        selected = item.base == savedBase)
                    .padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(dev.yingzhou.app.player.DanmakuConfigs.displayLabel(item.base),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (item.base == savedBase)
                            MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f), maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    if (item.base == savedBase) Text("✓ 使用中",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary)
                    else dev.yingzhou.app.ui.YzTonalButton("启用", onClick = {
                        configStore.activate(item.base)
                        baseText = configStore.activeBase()
                        savedBase = baseText; historyTick++
                    })
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                dev.yingzhou.app.ui.YzTonalButton("清空历史", onClick = {
                    configStore.clearAll(); baseText = ""; savedBase = ""; historyTick++
                    onMessage("已清空弹幕历史链接")
                })
            }
        }

        DanmakuGroupTitle("模板与过滤")
        // 自定义 API 模板：{title}/{episode} 占位，测试展开后探活。
        var templateText by remember { mutableStateOf(prefs.customApiTemplate) }
        Row(Modifier.fillMaxWidth()
            .yzLiquidGlass(MaterialTheme.colorScheme, RoundedCornerShape(14.dp))
            .padding(8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(templateText, { templateText = it },
                label = { Text("自定义 API 模板") },
                placeholder = { Text("https://…/danmaku?title={title}&ep={episode}") },
                singleLine = true, modifier = Modifier.weight(1f),
                colors = yzOutlinedTextFieldColors(), shape = RoundedCornerShape(12.dp),
                supportingText = { Text("支持 {title} {episode} 占位，自动替换片名集数") })
            dev.yingzhou.app.ui.YzPrimaryButton("保存", onClick = {
                val value = templateText.trim()
                if (value.isNotEmpty() && !dev.yingzhou.app.player
                        .DanmakuTemplateRules.isValidTemplate(value)) {
                    onMessage("模板不合法：需 http(s) 地址且含 {title} 占位")
                } else {
                    update(prefs.copy(customApiTemplate = value))
                    onMessage(if (value.isEmpty()) "已清空自定义 API 模板"
                        else "自定义 API 模板已保存")
                }
            })
            dev.yingzhou.app.ui.YzTonalButton("测试", onClick = {
                val value = templateText.trim()
                if (!dev.yingzhou.app.player.DanmakuTemplateRules
                        .isValidTemplate(value)) {
                    probeStatus = "模板不合法：需 http(s) 地址且含 {title} 占位"
                } else {
                    val expanded = dev.yingzhou.app.player.DanmakuTemplateRules
                        .expand(value, "测试片名", "1")
                    probeBusy = true
                    probeScope.launch {
                        val result = dev.yingzhou.app.player.DanmakuRepository
                            .probe(expanded)
                        probeStatus = result.message
                        probeBusy = false
                    }
                }
            }, enabled = !probeBusy && templateText.isNotBlank())
        }

        // 类型过滤：滚动/顶部/底部/彩色，即时生效不重新加载。
        DanmakuGroupTitle("类型过滤")
        val blockedModes = prefs.filter.blockedModes
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("滚动" to 1, "顶部" to 5, "底部" to 4).forEach { (label, mode) ->
                dev.yingzhou.app.ui.YzChip(label,
                    selected = mode !in blockedModes,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val next = if (mode in blockedModes) blockedModes - mode
                            else blockedModes + mode
                        update(prefs.copy(filter = prefs.filter.copy(
                            blockedModes = next)))
                    })
            }
        }

        // 屏蔽词：含这些词的弹幕不显示，逗号分隔。
        var blockedText by remember(prefs.filter.blockedKeywords) {
            mutableStateOf(dev.yingzhou.app.player.DanmakuTemplateRules
                .blockedWordsText(prefs.filter.blockedKeywords)) }
        Row(Modifier.fillMaxWidth()
            .yzLiquidGlass(MaterialTheme.colorScheme, RoundedCornerShape(14.dp))
            .padding(8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(blockedText, { blockedText = it },
                label = { Text("屏蔽词") },
                placeholder = { Text("剧透，广告") }, singleLine = true,
                modifier = Modifier.weight(1f),
                supportingText = { Text("含这些词的弹幕不显示，逗号分隔") })
            dev.yingzhou.app.ui.YzPrimaryButton("应用", onClick = {
                val words = dev.yingzhou.app.player.DanmakuTemplateRules
                    .parseBlockedWords(blockedText)
                update(prefs.copy(filter = prefs.filter.copy(
                    blockedKeywords = words)))
                onMessage("屏蔽词已应用（${words.size} 个）")
            })
        }

        DanmakuGroupTitle("显示")
        SettingsTwoColumnSections(listOf<@Composable () -> Unit>(
            { DanmakuSliderRow("密度", prefs.density, 0.1f..1f,
                "${(prefs.density * 100).roundToInt()}%") {
                update(prefs.copy(density = it)) } },
            { DanmakuSliderRow("速度", prefs.speed, 0.5f..2f,
                "×${(prefs.speed * 10).roundToInt() / 10f}") {
                update(prefs.copy(speed = it)) } },
            { DanmakuSliderRow("不透明度", prefs.opacity, 0.1f..1f,
                "${(prefs.opacity * 100).roundToInt()}%") {
                update(prefs.copy(opacity = it)) } },
            { DanmakuSliderRow("字号", prefs.fontScale, 0.7f..1.6f,
                "×${(prefs.fontScale * 10).roundToInt() / 10f}") {
                update(prefs.copy(fontScale = it)) } },
        ))
    }
}

/** 标签+滑杆+数值一行：标签定宽短字、数值定宽右对齐，滑杆吃剩余宽。 */
@Composable
private fun DanmakuSliderRow(
    label: String, value: Float, range: ClosedFloatingPointRange<Float>,
    valueText: String, onChange: (Float) -> Unit,
) {
    Row(Modifier.fillMaxWidth()
        .yzLiquidGlass(MaterialTheme.colorScheme, RoundedCornerShape(12.dp))
        .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.width(48.dp), maxLines = 1)
        YzSlider(value, onChange, valueRange = range, modifier = Modifier.weight(1f))
        Text(valueText, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End,
            modifier = Modifier.width(40.dp), maxLines = 1)
    }
}
