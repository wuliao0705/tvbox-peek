package dev.yingzhou.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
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
    // 当前状态舱：聚合开关 + 启用地址主机 + 本集匹配状态/失败原因。
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("弹幕聚合", style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(
                    when {
                        !aggregateEnabled -> "已关闭 · 开启后按片名集号自动匹配"
                        active.isBlank() -> "已启用 · 未保存地址，暂用本机 ${DanmuApi.LOCAL_BASE.substringAfter("://")}"
                        else -> "已启用 · ${DanmakuConfigs.displayLabel(active)} · ${DanmakuConfigs.protocolLabel(active)}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
            }
            YzSwitch(checked = aggregateEnabled, onCheckedChange = { on ->
                aggregateEnabled = on
                prefsStore.write(prefsStore.read().copy(enabled = on))
                say(if (on) "弹幕聚合已开启，正在加载" else "弹幕聚合已关闭")
                onReloadDanmaku()
            }, modifier = Modifier.width(46.dp))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("重复弹幕合并 ×N", style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text("3 秒内同文弹幕合成一条并标次数，防刷屏又看得见热度",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
            }
            YzSwitch(checked = mergeDuplicates, onCheckedChange = { on ->
                mergeDuplicates = on
                val prefs = prefsStore.read()
                prefsStore.write(prefs.copy(filter = prefs.filter.copy(
                    dedupeWindowMs = if (on) 3_000L else 0L)))
                say(if (on) "重复合并已开启，正在重新加载弹幕" else "重复合并已关闭，正在重新加载弹幕")
                onReloadDanmaku()
            }, modifier = Modifier.width(46.dp))
        }
        if (danmakuStatus.isNotBlank()) Text("本集状态：$danmakuStatus",
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp, 4.dp, 10.dp, 4.dp))
                .background(colors.surfaceContainerHigh.copy(alpha = .55f))
                .padding(horizontal = 10.dp, vertical = 7.dp),
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)

        OutlinedTextField(
            value = input, onValueChange = { input = it },
            label = { Text("弹幕链接 / 服务地址") },
            placeholder = { Text("https://example.com/TOKEN 或 127.0.0.1:9321") },
            singleLine = false, maxLines = 2,
            isError = feedbackError && feedback.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
            trailingIcon = {
                if (input.isNotBlank()) IconButton(onClick = { input = "" }) {
                    Icon(appGlyph("close"), "清空输入", Modifier.size(18.dp))
                }
            },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                val text = clipboard.getText()?.text.orEmpty()
                if (text.isBlank()) say("剪贴板是空的，先复制弹幕链接再粘贴", error = true)
                else { input = text.trim(); say("已粘贴，点「保存并应用」生效") }
            }, modifier = Modifier.heightIn(min = 44.dp)) {
                Icon(appGlyph("paste"), null, Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp)); Text("粘贴")
            }
            Button(onClick = {
                val check = DanmakuConfigs.validateInput(input)
                if (!check.ok) say(check.error, error = true)
                else applyBase(check.base, "已保存并启用")
            }, modifier = Modifier.weight(1f).heightIn(min = 44.dp)) { Text("保存并应用") }
            OutlinedButton(onClick = {
                val check = DanmakuConfigs.validateInput(input)
                if (!check.ok) say(check.error, error = true) else probe(check.base)
            }, enabled = !probing, modifier = Modifier.heightIn(min = 44.dp)) {
                Text(if (probing) "探活中…" else "探活")
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                input = DanmuApi.LOCAL_BASE
                applyBase(DanmuApi.LOCAL_BASE, "已连接本机 danmu-api")
                probe(DanmuApi.LOCAL_BASE)
            }, enabled = !probing, modifier = Modifier.weight(1f).heightIn(min = 44.dp)) {
                Text("一键连接本机（9321）")
            }
            TextButton(onClick = {
                configStore.clearAll(); refresh(); input = ""
                say("已清除全部弹幕链接，暂用本机默认口加载")
                onReloadDanmaku()
            }, enabled = history.isNotEmpty() || active.isNotBlank(),
                modifier = Modifier.heightIn(min = 44.dp)) { Text("清除全部") }
        }
        if (feedback.isNotBlank()) Text(feedback,
            style = MaterialTheme.typography.bodySmall,
            color = if (feedbackError) colors.error else colors.primary)

        if (history.isNotEmpty()) {
            Text("历史链接（点按切换）", style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold, color = colors.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp))
            history.forEach { config ->
                val isActive = config.base == active
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp, 5.dp, 12.dp, 5.dp))
                        .background(
                            if (isActive) colors.primaryContainer.copy(alpha = .55f)
                            else colors.surfaceContainerHigh.copy(alpha = .4f))
                        .yzPressable(onClick = {
                            if (!isActive) applyBase(config.base, "已切换弹幕链接")
                        }, pressedScale = .99f)
                        .heightIn(min = 48.dp)
                        .padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(appGlyph(if (isActive) "check" else "link"), null,
                        Modifier.size(18.dp),
                        tint = if (isActive) colors.primary else colors.onSurfaceVariant)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(DanmakuConfigs.displayLabel(config.base),
                            style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal)
                        Text(
                            (if (isActive) "当前启用 · " else "") +
                                DanmakuConfigs.protocolLabel(config.base),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = {
                        configStore.remove(config.base); refresh()
                        if (input == config.base) input = active
                        say("已删除 ${DanmakuConfigs.displayLabel(config.base)}")
                        if (isActive) onReloadDanmaku()
                    }) {
                        Icon(appGlyph("delete"), "删除这条链接", Modifier.size(18.dp),
                            tint = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
