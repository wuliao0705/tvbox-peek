package dev.yingzhou.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.update.LatestRelease
import dev.yingzhou.app.update.UpdateDecision
import dev.yingzhou.app.update.UpdateDecider
import dev.yingzhou.app.update.UpdateGate
import dev.yingzhou.app.update.UpdateInstallRules
import dev.yingzhou.app.update.UpdateInstaller
import dev.yingzhou.app.update.UpdatePrefsStore
import kotlinx.coroutines.launch
import java.io.File

/**
 * 应用更新（2026-12-24 预览核对补齐）：只显示更新，
 * 软件内检测 → 下载安装包 → 校验签名与大小 → 覆盖安装，
 * 历史收藏配置保留，不跳浏览器。检查走 UpdateGate 远程配置，
 * 手动检查不被忽略记录吞掉；拉取失败明确降级，不假装已是最新。
 */
@Composable
internal fun AboutUpdateSection(onLogs: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var latest by remember { mutableStateOf<LatestRelease?>(null) }
    var latestForced by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var pendingInstall by remember { mutableStateOf(UpdateInstaller.pendingFile(context)) }
    var showChangelog by remember { mutableStateOf(false) }
    // 授权回来自动续装后，待装行同步消失，不留可重复点的旧入口。
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME)
                pendingInstall = UpdateInstaller.pendingFile(context)
                    .takeUnless { UpdateInstaller.canInstall(context) }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val prefsStore = remember { UpdatePrefsStore(context) }
    var prefs by remember { mutableStateOf(prefsStore.read()) }
    fun updatePrefs(value: dev.yingzhou.app.update.UpdatePrefs) {
        prefs = value; prefsStore.write(value)
    }
    val versionName = dev.yingzhou.app.BuildConfig.VERSION_NAME
    val versionCode = remember { UpdateGate.currentVersionCode(context) }
    val apkBytes = remember {
        runCatching {
            File(context.packageManager
                .getApplicationInfo(context.packageName, 0).sourceDir).length()
        }.getOrDefault(0L)
    }
    val lastCheckText = remember(checking) {
        val ms = UpdateGate.lastCheckMs(context)
        if (ms <= 0) "尚未检查过"
        else "上次检查 " + java.text.SimpleDateFormat("MM-dd HH:mm",
            java.util.Locale.ROOT).format(java.util.Date(ms))
    }
    fun startDownload(release: LatestRelease) {
        if (downloading) return
        if (!UpdateInstallRules.admitDownload(
                versionCode, release.versionCode, release.apkUrl, release.sha256)) {
            dialog = "这个更新包来源或校验信息不合规，已取消下载。"
            return
        }
        downloading = true; progress = null
        scope.launch {
            when (val result = UpdateInstaller.downloadAndInstall(
                context, release.apkUrl, release.sha256, release.sizeBytes, release.versionCode,
            ) { done, total -> progress = done to total }) {
                is UpdateInstaller.Result.Installing ->
                    dialog = "安装包已下载并校验通过，正在打开系统安装器覆盖安装，" +
                        "历史、收藏与配置都会保留。"
                is UpdateInstaller.Result.NeedsPermission -> {
                    pendingInstall = result.file
                    // 下载完立刻跳授权页（此前只弹提示、没跳转，真机装不了）；
                    // 授权回来由 UpdateGateHost 自动续装已下载的包。
                    if (!UpdateInstaller.openInstallPermission(context))
                        dialog = "安装包已下载并校验通过，但没能打开安装权限页。" +
                            "请到系统设置允许映舟安装应用，再回来点「继续安装」。"
                }
                is UpdateInstaller.Result.Failed -> dialog = result.message
            }
            downloading = false; progress = null
        }
    }

    SettingsSection("更新", description = "软件内下载覆盖安装，不跳浏览器。") {
        // 版本信息是纯展示行：无箭头、不可点，不摆假导航键。
        SettingsInfoRow("映舟 $versionName",
            "版本代码 $versionCode · ${UpdateInstallRules.sizeLabel(apkBytes)} · $lastCheckText",
            icon = "info")
        SettingsDivider()
        SettingsNavigationRow(
            if (checking) "正在检查…" else "检查更新",
            if (latest != null) "有新版本 ${latest!!.versionName}" else "软件内检测新版本",
            {
                if (!checking) {
                    checking = true
                    scope.launch {
                        val result = UpdateGate.refreshDetailed(context, force = true)
                        checking = false
                        val config = result.config
                        if (config == null ||
                            result is UpdateGate.RefreshResult.NetworkFailedCache) {
                            dialog = "检查失败：未能联网获取更新信息" +
                                "（网络或发布源不可用）。当前版本 $versionName 可继续使用，稍后再试。"
                            return@launch
                        }
                        when (val d = UpdateDecider.decide(config, versionCode,
                            System.currentTimeMillis() / 1000)) {
                            is UpdateDecision.UpdateAvailable -> {
                                latest = d.latest; latestForced = d.forced
                            }
                            is UpdateDecision.Killed -> dialog = d.message
                            is UpdateDecision.ForcedUpdate -> dialog = d.message
                            UpdateDecision.Ok -> {
                                latest = null
                                dialog = "已是最新版本（$versionName）。"
                            }
                        }
                    }
                }
            }, enabled = !checking, icon = "refresh")

        latest?.let { release ->
            SettingsDivider()
            Column(Modifier.fillMaxWidth().padding(
                horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(SettingsVisualRules.INNER_GAP_DP.dp)) {
                Text("有新版本 ${release.versionName}" +
                    if (release.sizeBytes > 0)
                        " · ${UpdateInstallRules.sizeLabel(release.sizeBytes)}" else "",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                // 新版本更新内容完整显示，不截断。
                val releaseLog = dev.yingzhou.app.update.Changelog.forVersion(release.versionName)
                if (releaseLog != null) releaseLog.items.forEach { item ->
                    Text("· $item", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (release.notes.isNotBlank()) Text(release.notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (downloading) {
                    val (done, total) = progress ?: (0L to -1L)
                    if (total > 0) LinearProgressIndicator(
                        progress = { (done.toFloat() / total).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth())
                    else LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("正在下载安装包… ${UpdateInstallRules.sizeLabel(done)}" +
                        if (total > 0) " / ${UpdateInstallRules.sizeLabel(total)}" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(SettingsVisualRules.INNER_GAP_DP.dp)) {
                    if (!latestForced) dev.yingzhou.app.ui.YzTonalButton(
                        "忽略此版", onClick = {
                            UpdateGate.dismiss(context, release.versionCode)
                            latest = null
                            dialog = "已忽略 ${release.versionName}，下个版本再提醒。"
                        }, modifier = Modifier.weight(1f))
                    dev.yingzhou.app.ui.YzPrimaryButton(
                        if (downloading) "下载中…" else "下载并安装",
                        onClick = { startDownload(release) },
                        enabled = !downloading, modifier = Modifier.weight(1.4f))
                }
                Text("校验不过不安装；覆盖安装保留数据。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        pendingInstall?.let { file ->
            SettingsDivider()
            SettingsNavigationRow("继续安装",
                "先允许映舟安装应用，再回来完成覆盖安装",
                {
                    when (val result = UpdateInstaller.install(context, file)) {
                        is UpdateInstaller.Result.Installing -> {
                            pendingInstall = null
                            dialog = "正在打开系统安装器覆盖安装。"
                        }
                        is UpdateInstaller.Result.Failed -> dialog = result.message
                        is UpdateInstaller.Result.NeedsPermission ->
                            if (!UpdateInstaller.openInstallPermission(context))
                                dialog = "没能打开安装权限页，请到系统设置允许映舟安装应用。"
                    }
                }, icon = "download")
        }

        SettingsDivider()
        SettingsSwitchRow("自动检查更新", "打开应用时在后台检查",
            checked = prefs.autoCheck,
            onCheckedChange = { updatePrefs(prefs.copy(autoCheck = it)) },
            icon = "refresh")
        SettingsDivider()
        Row(Modifier.fillMaxWidth().padding(horizontal = dev.yingzhou.app.ui.YzSpace.page,
            vertical = 6.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SettingsVisualRules.INNER_GAP_DP.dp)) {
            Text("检查频率", style = MaterialTheme.typography.labelMedium,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(SettingsVisualRules.CHIP_GAP_DP.dp)) {
                UpdateInstallRules.CheckFrequency.entries.forEach { frequency ->
                    dev.yingzhou.app.ui.YzChip(frequency.title,
                        selected = prefs.frequency == frequency,
                        onClick = { updatePrefs(prefs.copy(frequency = frequency)) })
                }
            }
        }
        SettingsDivider()
        SettingsSwitchRow("仅 Wi-Fi 下载", "移动网络只提醒，不自动下载",
            checked = prefs.wifiOnly,
            onCheckedChange = { updatePrefs(prefs.copy(wifiOnly = it)) },
            icon = "globe")
        SettingsDivider()
        SettingsSwitchRow("后台下载", "下载完再提醒安装",
            checked = prefs.backgroundDownload,
            onCheckedChange = { updatePrefs(prefs.copy(backgroundDownload = it)) },
            icon = "download")
        SettingsDivider()
        SettingsNavigationRow("版本与作者", "版本 $versionName · 作者 无聊",
            {
                dialog = "映舟 $versionName（构建 $versionCode）\n作者：无聊\n\n" +
                    "本地优先的聚合播放与阅读工具：接口、书源、网盘与频道均由你自己添加，" +
                    "收藏、历史、书架与进度保存在本机。映舟不提供任何影视、书籍或音乐内容。"
            }, icon = "info")
        SettingsDivider()
        SettingsNavigationRow("隐私说明", "数据存哪里、联网做什么、凭据如何处理",
            {
                dialog = "隐私说明\n\n" +
                    "· 本地优先：收藏、历史、书架、阅读进度、主题与设置只保存在本机，不上传到映舟服务器（映舟没有账号系统）。\n" +
                    "· 内容来源：影片、书籍、直播、音乐与频道内容来自你自己添加的接口/书源/链接，请求直接发往那些站点；映舟不提供内容，也不转发你的浏览记录。\n" +
                    "· 账号凭据：网盘、书源等登录凭据只保存在本机应用私有目录，用于向对应站点请求；备份导出不包含任何凭据。\n" +
                    "· 更新检查：启动与手动检查时会向 GitHub 拉取更新配置（版本号与下载地址），不携带你的使用数据。\n" +
                    "· 日志：日志记录默认在本机，导出前自动隐藏凭据类字段；只有你主动分享时才会离开本机。\n" +
                    "· 删除：清除缓存不删数据；卸载应用会删除本机全部数据，请先导出备份。"
            }, icon = "shield")
        SettingsDivider()
        SettingsNavigationRow("调试日志", "诊断摘要、错误与请求，导出分享定位问题",
            onLogs, icon = "logs")
        SettingsDivider()
        SettingsNavigationRow("版本更新日志",
            "当前 $versionName · 共 ${dev.yingzhou.app.update.Changelog.entries.size} 个版本",
            { showChangelog = !showChangelog }, icon = "logs")
        if (showChangelog) {
            Column(Modifier.fillMaxWidth().padding(
                horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                dev.yingzhou.app.update.Changelog.entries.forEach { entry ->
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("映舟 ${entry.versionName}" +
                            if (entry.versionName == versionName) "（当前版本）" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                            color = if (entry.versionName == versionName)
                                MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface)
                        entry.items.forEach { item ->
                            Text("· $item", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        SettingsDivider()
        SettingsNavigationRow("复制版本信息", "反馈问题时附上，方便定位",
            {
                val info = "映舟 $versionName（$versionCode）" +
                    " Android ${android.os.Build.VERSION.RELEASE}" +
                    " ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"
                val clipboard = context.getSystemService(
                    android.content.ClipboardManager::class.java)
                clipboard?.setPrimaryClip(
                    android.content.ClipData.newPlainText("映舟版本", info))
                dialog = "版本信息已复制：\n$info"
            }, icon = "copy")
    }

    dialog?.let { text ->
        dev.yingzhou.app.ui.YzConfirmDialog(
            title = "映舟", body = "", confirmLabel = "知道了",
            onConfirm = { dialog = null }, onDismiss = { dialog = null },
            extraContent = {
                Column(Modifier.heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())) { Text(text) }
            },
        )
    }
}
