package dev.yingzhou.app.ui.player

import dev.yingzhou.app.ui.YzShape
import dev.yingzhou.app.ui.yzOutlinedTextFieldColors

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.player.DanmakuConfigStore
import dev.yingzhou.app.player.DanmakuConfigs
import dev.yingzhou.app.player.DanmakuPrefsStore
import dev.yingzhou.app.player.DanmakuRepository
import dev.yingzhou.app.player.DanmakuTemplateRules
import dev.yingzhou.app.player.DanmuApi
import dev.yingzhou.app.ui.YzSwitch
import dev.yingzhou.app.ui.appGlyph
import dev.yingzhou.app.ui.yzPressable
import kotlinx.coroutines.launch

// 作者：无聊
// 优化07：播放功能区弹幕页内嵌链接管理。数据源与设置页同一份
// DanmakuConfigStore（历史+启用项）+ DanmakuPrefsStore（聚合开关），
// 两处改一处另一处打开即同步；保存/切换/清除后立即按新地址重载
// 当前播放弹幕，不用退出重进。探活复用 02 的 DanmakuRepository.probe
// （20 秒预算、本机/公网文案、失败具体原因）。
// 优化41 重排：旧版五颗按钮两行挤（粘贴/保存/探活/一键本机/清除
// 全部同权重）、输入框默认样式与面板脱节、反馈只是裸文字。新版
// 主行动「保存并应用」独占一行，粘贴/探活/一键本机降为等宽次级
// 三格，无可清除内容时不渲染清除钮，反馈进状态横幅。逻辑不变。

@Composable
internal fun DanmakuSourcePanel(
    danmakuStatus: String,
    onApplied: () -> Unit,
    onReloadDanmaku: () -> Unit,
) {
    val context = LocalContext.current
    val configStore = remember { DanmakuConfigStore(context) }
    val prefsStore = remember { DanmakuPrefsStore(context) }
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var history by remember { mutableStateOf(configStore.list()) }
    var active by remember { mutableStateOf(configStore.activeBase()) }
    var aggregateEnabled by remember { mutableStateOf(prefsStore.read().enabled) }
    // 优化22吸收：重复弹幕合并 ×N 开关（与过滤规则同一数据源）。
    var mergeDuplicates by remember {
        mutableStateOf(prefsStore.read().filter.dedupeWindowMs > 0L) }
    var input by remember { mutableStateOf(active) }
    // 屏蔽词与设置页同一数据源（DanmakuPrefsStore.filter）：面板内可改，
    // 保存落盘并重载本集弹幕当场生效，不用跳设置页。
    var blockedText by remember {
        mutableStateOf(DanmakuTemplateRules.blockedWordsText(
            prefsStore.read().filter.blockedKeywords)) }
    var feedback by remember { mutableStateOf("") }
    var feedbackError by remember { mutableStateOf(false) }
    var probing by remember { mutableStateOf(false) }

    fun refresh() {
        history = configStore.list()
        active = configStore.activeBase()
    }
    fun say(message: String, error: Boolean = false) {
        feedback = message; feedbackError = error
    }
    fun applyBase(base: String, note: String) {
        val saved = configStore.upsert("", base, activate = true)
        if (saved == null) { say("保存失败：地址不合法，检查链接是否完整", error = true); return }
        // 保存即启用聚合+显示并按新地址重载当前集，用户不用再去设置页开开关。
        if (!aggregateEnabled) {
            aggregateEnabled = true
            prefsStore.write(prefsStore.read().copy(enabled = true))
        }
        refresh(); input = active
        say("$note · ${DanmakuConfigs.displayLabel(active)} · ${DanmakuConfigs.protocolLabel(active)}，正在按新地址加载弹幕")
        onApplied()
    }
    fun probe(base: String) {
        probing = true
        scope.launch {
            val result = DanmakuRepository.probe(base)
            probing = false
            say(result.message, error = !result.ok)
        }
    }

    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 状态区：聚合开关（启用地址/协议真实值）+ 重复合并。
        SwitchRow(
            title = "弹幕聚合",
            subtitle = FunctionPanelRules.danmakuAggregateLabel(
                enabled = aggregateEnabled,
                activeLabel = if (active.isBlank()) ""
                    else DanmakuConfigs.displayLabel(active),
                protocolLabel = DanmakuConfigs.protocolLabel(active),
                localHost = DanmuApi.LOCAL_BASE.substringAfter("://")),
            checked = aggregateEnabled,
        ) { on ->
            aggregateEnabled = on
            prefsStore.write(prefsStore.read().copy(enabled = on))
            say(if (on) "弹幕聚合已开启，正在加载" else "弹幕聚合已关闭")
            onReloadDanmaku()
        }
        HorizontalDivider(thickness = 1.dp,
            color = colors.outlineVariant.copy(alpha = .35f))
        SwitchRow(
            title = "重复弹幕合并 ×N",
            subtitle = "3 秒内同文弹幕合成一条并标次数，防刷屏又看得见热度",
            checked = mergeDuplicates,
        ) { on ->
            mergeDuplicates = on
            val prefs = prefsStore.read()
            prefsStore.write(prefs.copy(filter = prefs.filter.copy(
                dedupeWindowMs = if (on) 3_000L else 0L)))
            say(if (on) "重复合并已开启，正在重新加载弹幕" else "重复合并已关闭，正在重新加载弹幕")
            onReloadDanmaku()
        }
        HorizontalDivider(thickness = 1.dp,
            color = colors.outlineVariant.copy(alpha = .35f))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("屏蔽词", style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold)
            Text("含这些词的弹幕不显示，逗号分隔；来源弹幕与聚合弹幕都过滤。",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant)
            OutlinedTextField(
                value = blockedText, onValueChange = { blockedText = it },
                label = { Text("屏蔽词") },
                placeholder = { Text("剧透，广告，前方高能") },
                singleLine = false, maxLines = 3,
                modifier = Modifier.fillMaxWidth(),
                colors = yzOutlinedTextFieldColors(), shape = YzShape.prowControl,
            )
            OutlinedButton(onClick = {
                val words = DanmakuTemplateRules.parseBlockedWords(blockedText)
                val prefs = prefsStore.read()
                prefsStore.write(prefs.copy(filter = prefs.filter.copy(
                    blockedKeywords = words)))
                blockedText = DanmakuTemplateRules.blockedWordsText(words)
                say(if (words.isEmpty()) "屏蔽词已清空，正在重新加载弹幕"
                    else "屏蔽词已应用（${words.size} 个），正在重新加载弹幕")
                onReloadDanmaku()
            }, shape = YzShape.prowControl,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("应用屏蔽词")
            }
        }
        if (danmakuStatus.isNotBlank()) Row(
            Modifier.fillMaxWidth().clip(YzShape.prowControl)
                .background(colors.surfaceContainerHigh)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(appGlyph("info"), null, Modifier.size(18.dp), tint = colors.primary)
            Text("本集状态：$danmakuStatus",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant)
        }

        OutlinedTextField(
            value = input, onValueChange = { input = it },
            label = { Text("弹幕链接 / 服务地址") },
            placeholder = { Text("https://example.com/TOKEN 或 127.0.0.1:9321") },
            singleLine = false, maxLines = 2,
            isError = feedbackError && feedback.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
            colors = yzOutlinedTextFieldColors(), shape = YzShape.prowControl,
            trailingIcon = {
                if (input.isNotBlank()) IconButton(onClick = { input = "" }) {
                    Icon(appGlyph("close"), "清空输入", Modifier.size(18.dp))
                }
            },
        )
        Button(onClick = {
            val check = DanmakuConfigs.validateInput(input)
            if (!check.ok) say(check.error, error = true)
            else applyBase(check.base, "已保存并启用")
        }, shape = YzShape.prowButton,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Text("保存并应用", fontWeight = FontWeight.SemiBold)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryAction(appGlyph("paste"), "粘贴") {
                val text = clipboard.getText()?.text.orEmpty()
                if (text.isBlank()) say("剪贴板是空的，先复制弹幕链接再粘贴", error = true)
                else { input = text.trim(); say("已粘贴，点「保存并应用」生效") }
            }
            SecondaryAction(appGlyph("search"), if (probing) "探活中…" else "探活",
                enabled = !probing) {
                val check = DanmakuConfigs.validateInput(input)
                if (!check.ok) say(check.error, error = true) else probe(check.base)
            }
            SecondaryAction(appGlyph("home"), "一键本机", enabled = !probing) {
                input = DanmuApi.LOCAL_BASE
                applyBase(DanmuApi.LOCAL_BASE, "已连接本机 danmu-api")
                probe(DanmuApi.LOCAL_BASE)
            }
        }
        if (feedback.isNotBlank()) Row(
            Modifier.fillMaxWidth().clip(YzShape.prowControl)
                .background(if (feedbackError) colors.errorContainer
                            else colors.primaryContainer)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(appGlyph(if (feedbackError) "alert" else "check"), null,
                Modifier.size(18.dp),
                tint = if (feedbackError) colors.onErrorContainer
                       else colors.onPrimaryContainer)
            Text(feedback, style = MaterialTheme.typography.bodySmall,
                color = if (feedbackError) colors.onErrorContainer
                        else colors.onPrimaryContainer)
        }

        if (history.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("历史链接（点按切换）", style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold, color = colors.onSurfaceVariant,
                    modifier = Modifier.weight(1f))
                Text("${history.size} 条", style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant)
            }
            history.forEach { config ->
                val isActive = config.base == active
                Row(
                    Modifier.fillMaxWidth()
                        .clip(YzShape.prowControl)
                        // 优化53：当前链接实心主色+✓徽标，未选不透明底。
                        .background(
                            if (isActive) colors.primary
                            else colors.surfaceContainerHigh)
                        .border(1.dp,
                            if (isActive) colors.primary
                            else colors.outlineVariant,
                            YzShape.prowControl)
                        .yzPressable(onClick = {
                            if (!isActive) applyBase(config.base, "已切换弹幕链接")
                        }, pressedScale = .99f)
                        .heightIn(min = 56.dp)
                        .padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (isActive) Box(Modifier.size(24.dp)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(colors.onPrimary),
                        contentAlignment = Alignment.Center) {
                        Icon(appGlyph("check"), null, Modifier.size(16.dp),
                            tint = colors.primary)
                    } else Icon(appGlyph("link"), null,
                        Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(DanmakuConfigs.displayLabel(config.base),
                            style = MaterialTheme.typography.bodyLarge, maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (isActive) colors.onPrimary
                                else colors.onSurface,
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal)
                        Text(
                            (if (isActive) "当前启用 · " else "") +
                                DanmakuConfigs.protocolLabel(config.base),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isActive) colors.onPrimary.copy(alpha = .85f)
                                else colors.onSurfaceVariant, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = {
                        configStore.remove(config.base); refresh()
                        if (input == config.base) input = active
                        say("已删除 ${DanmakuConfigs.displayLabel(config.base)}")
                        if (isActive) onReloadDanmaku()
                    }, modifier = Modifier.size(48.dp)) {
                        Icon(appGlyph("delete"), "删除这条链接", Modifier.size(20.dp),
                            tint = if (isActive) colors.onPrimary
                                else colors.onSurfaceVariant)
                    }
                }
            }
            // 无可清除内容时整钮不渲染，不留假按钮。
            TextButton(onClick = {
                configStore.clearAll(); refresh(); input = ""
                say("已清除全部弹幕链接，暂用本机默认口加载")
                onReloadDanmaku()
            }, modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = colors.error)) {
                Text("清除全部链接")
            }
        }
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean,
    onChange: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
        }
        YzSwitch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun RowScope.SecondaryAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled, shape = YzShape.prowControl,
        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)) {
        Icon(icon, null, Modifier.size(16.dp))
        Spacer(Modifier.width(5.dp))
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
