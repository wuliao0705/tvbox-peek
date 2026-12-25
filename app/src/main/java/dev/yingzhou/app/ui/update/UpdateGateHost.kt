package dev.yingzhou.app.ui.update

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.update.UpdateDecision
import dev.yingzhou.app.update.UpdateGate
import kotlinx.coroutines.launch

/**
 * 更新/拉闸宿主：包在主界面外层。
 *  - 启动先用本地缓存判定（拉闸状态秒生效），再后台刷新远程配置。
 *  - 拉闸：全屏停用页，显示原因，可点“重新检查”恢复；不删数据。
 *  - 强制更新：弹窗不可关闭，按钮直达 GitHub APK 下载地址。
 *  - 可选更新：弹窗可忽略该版本。
 *  - 拉取失败：什么都不弹，正常使用。
 */
@Composable
fun UpdateGateHost(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var decision by remember {
        mutableStateOf<UpdateDecision>(UpdateGate.decide(context, UpdateGate.cachedConfig(context)))
    }
    var checking by remember { mutableStateOf(false) }
    var openFailed by remember { mutableStateOf(false) }
    var openFailureReason by remember { mutableStateOf("") }
    var linkCopied by remember { mutableStateOf(false) }
    // 判定切换（新版本/拉闸解除等）时清掉旧的下载失败提示，不串话。
    LaunchedEffect(decision) { openFailed = false; openFailureReason = ""; linkCopied = false }
    var lastRecheckAt by remember { mutableStateOf("") }
    // 拉闸复查区分「联网确认仍停用」与「没联网、只能看缓存」，
    // 后者不能报成已确认仍停用（错误静默会误导用户干等）。
    var recheckOffline by remember { mutableStateOf(false) }

    // 启动 + 每次回前台复查（UpdateGate 内 30 分钟节流）：关停/强制更新尽快生效，
    // 拉取失败沿用缓存或放行，绝不因断网拦截。
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) scope.launch {
                val config = UpdateGate.refresh(context)
                decision = UpdateGate.decide(context, config)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        try { kotlinx.coroutines.awaitCancellation() }
        finally { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val recheck: () -> Unit = {
        if (!checking) {
            checking = true
            scope.launch {
                val result = UpdateGate.refreshDetailed(context, force = true)
                recheckOffline =
                    result is UpdateGate.RefreshResult.NetworkFailedCache
                decision = UpdateGate.decide(context, result.config)
                lastRecheckAt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT)
                    .format(java.util.Date())
                checking = false
            }
        }
    }

    // content() 只在一个调用点：更新弹窗出现/消失时主界面组合身份不变，
    // 各页临时状态（滚动/输入）不被重置。拉闸时内容在下层、停用页覆盖拦截。
    content()
    when (val d = decision) {
        is UpdateDecision.Killed -> KilledScreen(
            message = d.message,
            downloadUrl = d.downloadUrl,
            checking = checking,
            lastRecheckAt = lastRecheckAt,
            recheckOffline = recheckOffline,
            onRecheck = recheck,
        )
        is UpdateDecision.UpdateAvailable -> {
            dev.yingzhou.app.ui.YzConfirmDialog(
                title = if (d.forced) "需要更新映舟" else "映舟有新版本",
                body = "",
                confirmLabel = "下载并安装",
                cancelLabel = if (d.forced) "" else "跳过此版本",
                dismissible = !d.forced,
                onConfirm = {
                    // 软件内下载校验后覆盖安装，不跳浏览器。
                    linkCopied = false
                    scope.launch {
                        when (val result = dev.yingzhou.app.update.UpdateInstaller
                            .downloadAndInstall(context,
                                d.downloadUrl.ifBlank { d.latest.apkUrl },
                                d.latest.sha256, d.latest.sizeBytes)) {
                            is dev.yingzhou.app.update.UpdateInstaller.Result.Failed -> {
                                openFailed = true
                                openFailureReason = result.message
                            }
                            is dev.yingzhou.app.update.UpdateInstaller
                                .Result.NeedsPermission -> {
                                openFailed = true
                                openFailureReason = "请先允许映舟安装应用，再点下载并安装"
                                dev.yingzhou.app.update.UpdateInstaller
                                    .openInstallPermission(context)
                            }
                            is dev.yingzhou.app.update.UpdateInstaller
                                .Result.Installing -> { openFailed = false }
                        }
                    }
                },
                onCancel = {
                    UpdateGate.dismiss(context, d.latest.versionCode)
                    decision = UpdateDecision.Ok
                },
                onDismiss = {
                    // 点外面/返回只是「以后再说」：24 小时内不再弹，不永久跳过。
                    if (!d.forced) {
                        UpdateGate.snooze(context, d.latest.versionCode)
                        decision = UpdateDecision.Ok
                    }
                },
                extraContent = {
                    Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                        Text("新版本 ${d.latest.versionName}（当前 ${UpdateGate.currentVersionName(context)}）",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        if (d.latest.notes.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            SelectionContainer { Text(d.latest.notes, style = MaterialTheme.typography.bodySmall) }
                        }
                        if (d.latest.sha256.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text("安装包校验码 ${d.latest.sha256.take(12)}…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (d.forced) {
                            Spacer(Modifier.height(8.dp))
                            Text(d.forceMessage.ifBlank {
                                "当前版本已停止支持，请更新后继续使用。你的书源、收藏与记录都在本机，覆盖安装不会清除。"
                            })
                        }
                        if (openFailed) {
                            Spacer(Modifier.height(8.dp))
                            // 强制更新弹窗不可关闭、到不了设置页：必须原地给
                            // 可复制的直达链接，不能只指一条走不通的路。
                            Text("软件内下载安装没完成，可复制下面的链接手动下载。" +
                                if (openFailureReason.isNotBlank()) "（原因：$openFailureReason）" else "",
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive })
                            Spacer(Modifier.height(8.dp))
                            SelectionContainer {
                                Text(d.latest.apkUrl,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            val clipboard = LocalClipboardManager.current
                            dev.yingzhou.app.ui.YzGhostButton(
                                if (linkCopied) "链接已复制" else "复制下载链接",
                                onClick = {
                                    clipboard.setText(AnnotatedString(d.latest.apkUrl))
                                    linkCopied = true
                                })
                        }
                    }
                },
            )
        }
        is UpdateDecision.ForcedUpdate -> dev.yingzhou.app.ui.YzConfirmDialog(
            title = "需要更新映舟", body = "",
            // 有下载地址时主行动下载、次行动重新检查；无地址时重新检查升主行动。
            confirmLabel = if (d.downloadUrl.isNotBlank()) "下载并安装"
                else if (checking) "检查中…" else "重新检查",
            confirmEnabled = d.downloadUrl.isNotBlank() || !checking,
            cancelLabel = if (d.downloadUrl.isNotBlank())
                if (checking) "检查中…" else "重新检查" else "",
            cancelEnabled = !checking,
            dismissible = false, // 强制更新不可跳过
            onConfirm = {
                if (d.downloadUrl.isNotBlank()) {
                    scope.launch {
                        when (val result = dev.yingzhou.app.update.UpdateInstaller
                            .downloadAndInstall(context, d.downloadUrl, "")) {
                            is dev.yingzhou.app.update.UpdateInstaller.Result.Failed -> {
                                openFailed = true
                                openFailureReason = result.message
                            }
                            is dev.yingzhou.app.update.UpdateInstaller
                                .Result.NeedsPermission -> {
                                openFailed = true
                                openFailureReason = "请先允许映舟安装应用，再点下载并安装"
                                dev.yingzhou.app.update.UpdateInstaller
                                    .openInstallPermission(context)
                            }
                            is dev.yingzhou.app.update.UpdateInstaller
                                .Result.Installing -> { openFailed = false }
                        }
                    }
                } else recheck()
            },
            onCancel = recheck,
            onDismiss = { /* 强制更新不可跳过 */ },
            extraContent = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    // 原因可长按复制：强制更新弹窗关不掉、到不了设置页，
                    // 下载失败必须原地给可复制链接/原因（R10）。
                    SelectionContainer { Text(d.message, style = MaterialTheme.typography.bodySmall) }
                    if (openFailed && d.downloadUrl.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        DownloadFailureHelp(d.downloadUrl, openFailureReason)
                    }
                }
            },
        )
        UpdateDecision.Ok -> Unit
    }
}

@Composable
private fun KilledScreen(message: String, downloadUrl: String = "", checking: Boolean, lastRecheckAt: String,
    recheckOffline: Boolean = false, onRecheck: () -> Unit) {
    Surface(modifier = Modifier.fillMaxSize()
        // 覆盖层吸收触摸，拉闸时下层界面不可操作。
        .clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null) {},
        color = MaterialTheme.colorScheme.background) {
        val scheme = MaterialTheme.colorScheme
        Box(Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(
                scheme.primary.copy(alpha = 0.22f), scheme.background, scheme.background)))
            .verticalScroll(rememberScrollState()).padding(16.dp),
            contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.shadow(24.dp, dev.yingzhou.app.ui.YzShape.prow).clip(dev.yingzhou.app.ui.YzShape.prow)
                    .background(Brush.verticalGradient(listOf(
                        scheme.surfaceVariant.copy(alpha = 0.92f), scheme.surface)))
                    .border(1.dp, scheme.primary.copy(alpha = 0.35f), dev.yingzhou.app.ui.YzShape.prow)
                    .padding(horizontal = 20.dp, vertical = 24.dp),
            ) {
                dev.yingzhou.app.ui.YzWakeMark(height = 22.dp)
                Spacer(Modifier.height(12.dp))
                Text("映舟暂时停用", style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading(); liveRegion = LiveRegionMode.Assertive })
                Spacer(Modifier.height(10.dp))
                SelectionContainer { Text(message, textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium) }
                Spacer(Modifier.height(8.dp))
                Text(
                    "你的书源、收藏与记录都还在本机，恢复后照常使用。",
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                )
                if (lastRecheckAt.isNotBlank() && !checking) {
                    Spacer(Modifier.height(8.dp))
                    Text(if (recheckOffline)
                        "已于 $lastRecheckAt 重新检查，但没能联网确认（网络或发布源不可用），" +
                            "当前显示的是上次的停用状态。联网后点「重新检查」再确认。"
                        else "已于 $lastRecheckAt 重新检查，仍处于停用状态。恢复后点这里即可继续。",
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
                Spacer(Modifier.height(16.dp))
                if (downloadUrl.isNotBlank()) {
                    val ctx = LocalContext.current
                    var downloadFailed by remember(downloadUrl) { mutableStateOf(false) }
                    var downloadFailureReason by remember(downloadUrl) { mutableStateOf("") }
                    val downloadScope = rememberCoroutineScope()
                    dev.yingzhou.app.ui.YzPrimaryButton("下载并安装最新版本", onClick = {
                        downloadScope.launch {
                            when (val result = dev.yingzhou.app.update.UpdateInstaller
                                .downloadAndInstall(ctx, downloadUrl, "")) {
                                is dev.yingzhou.app.update.UpdateInstaller
                                    .Result.Failed -> {
                                    downloadFailed = true
                                    downloadFailureReason = result.message
                                }
                                is dev.yingzhou.app.update.UpdateInstaller
                                    .Result.NeedsPermission -> {
                                    downloadFailed = true
                                    downloadFailureReason =
                                        "请先允许映舟安装应用，再点下载并安装"
                                    dev.yingzhou.app.update.UpdateInstaller
                                        .openInstallPermission(ctx)
                                }
                                is dev.yingzhou.app.update.UpdateInstaller
                                    .Result.Installing -> { downloadFailed = false }
                            }
                        }
                    }, modifier = Modifier.fillMaxWidth())
                    if (downloadFailed) {
                        Spacer(Modifier.height(8.dp))
                        // 拉闸页同样到不了别处：原地给可复制链接/原因（R10）。
                        DownloadFailureHelp(downloadUrl, downloadFailureReason)
                    }
                    Spacer(Modifier.height(12.dp))
                }
                dev.yingzhou.app.ui.YzTonalButton(
                    if (checking) "检查中…" else "重新检查",
                    onClick = onRecheck, enabled = !checking,
                    modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(12.dp))
                Text("当前版本 ${UpdateGate.currentVersionName(LocalContext.current)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * R10：更新门下载打开失败时的原地自救——失败原因可读、下载链接可长按
 * 选中也可一键复制，原因同样可复制（报障/手动下载都不必离开当前页）。
 */
@Composable
private fun DownloadFailureHelp(url: String, reason: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(url, reason) { mutableStateOf("") }
    Column {
        Text(
            "没能打开下载页：请确认已安装浏览器，或复制下面的链接到浏览器手动下载。" +
                if (reason.isNotBlank()) "（原因：$reason）" else "",
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
        )
        Spacer(Modifier.height(8.dp))
        SelectionContainer {
            Text(url, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        dev.yingzhou.app.ui.YzGhostButton(
            if (copied == "link") "链接已复制" else "复制下载链接",
            onClick = { clipboard.setText(AnnotatedString(url)); copied = "link" })
        if (reason.isNotBlank()) dev.yingzhou.app.ui.YzGhostButton(
            if (copied == "reason") "原因已复制" else "复制失败原因",
            onClick = { clipboard.setText(AnnotatedString(reason)); copied = "reason" })
    }
}
