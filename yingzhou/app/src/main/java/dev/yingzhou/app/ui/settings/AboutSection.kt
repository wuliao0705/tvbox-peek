package dev.yingzhou.app.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.update.UpdateDecision
import dev.yingzhou.app.update.UpdateDecider
import dev.yingzhou.app.update.UpdateGate
import kotlinx.coroutines.launch

/**
 * 关于与更新：版本、隐私说明、真更新检查、反馈日志入口。
 * 检查更新走 UpdateGate 远程配置（与启动拉闸同一通道），手动检查不被
 * 「以后再说」的忽略记录吞掉；拉取失败明确降级，不假装已是最新。
 */
@Composable
internal fun AboutUpdateSection(onLogs: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var updateUrl by remember { mutableStateOf("") }
    var updateForced by remember { mutableStateOf(false) }

    fun open(url: String) {
        runCatching {
            context.startActivity(
                android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            dialog = "没能打开链接：请确认已安装浏览器。链接已可长按复制：\n$url"
        }
    }

    val lastCheckText = remember(checking) {
        val ms = UpdateGate.lastCheckMs(context)
        if (ms <= 0) "尚未检查过"
        else "上次检查 " + java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.ROOT)
            .format(java.util.Date(ms))
    }

    SettingsSection("更新与关于") {
        SettingsNavigationRow("检查更新",
            if (checking) "正在检查…" else "当前版本 ${dev.yingzhou.app.BuildConfig.VERSION_NAME} · $lastCheckText",
            {
                if (!checking) {
                    checking = true
                    scope.launch {
                        val result = UpdateGate.refreshDetailed(context, force = true)
                        checking = false
                        val config = result.config
                        if (config == null || result is UpdateGate.RefreshResult.NetworkFailedCache) {
                            // 联网失败回缓存不等于已是最新，明确报检查失败。
                            dialog = "检查失败：未能联网获取更新信息（网络或发布源不可用）。" +
                                "当前版本 ${UpdateGate.currentVersionName(context)} 可继续使用，稍后再试。"
                            return@launch
                        }
                        when (val d = UpdateDecider.decide(config,
                            UpdateGate.currentVersionCode(context),
                            System.currentTimeMillis() / 1000)) {
                            is UpdateDecision.UpdateAvailable -> {
                                updateUrl = d.downloadUrl.ifBlank { d.latest.apkUrl }
                                updateForced = d.forced
                                dialog = "发现新版本 ${d.latest.versionName}" +
                                    "（当前 ${UpdateGate.currentVersionName(context)}）" +
                                    if (d.latest.notes.isNotBlank()) "\n\n${d.latest.notes}" else ""
                            }
                            is UpdateDecision.Killed -> dialog = d.message
                            is UpdateDecision.ForcedUpdate -> dialog = d.message
                            UpdateDecision.Ok ->
                                dialog = "已是最新版本（${UpdateGate.currentVersionName(context)}）。"
                        }
                    }
                }
            }, enabled = !checking, icon = "refresh")
        SettingsDivider()
        SettingsNavigationRow("更新发布页", "Releases 下载与更新说明",
            { open("https://github.com/wuliao0705/tvbox-peek/releases") }, icon = "download")
        SettingsDivider()
        SettingsNavigationRow("关于映舟",
            "版本 ${dev.yingzhou.app.BuildConfig.VERSION_NAME} · 作者 无聊",
            {
                dialog = "映舟 ${dev.yingzhou.app.BuildConfig.VERSION_NAME}" +
                    "（构建 ${UpdateGate.currentVersionCode(context)}）\n作者：无聊\n\n" +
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
        SettingsNavigationRow("反馈与日志导出", "导出诊断报告或 JSONL，分享给开发者定位问题",
            onLogs, icon = "logs")
        SettingsDivider()
        SettingsNavigationRow("复制版本信息", "反馈问题时附上，方便定位",
            {
                val info = "映舟 ${dev.yingzhou.app.BuildConfig.VERSION_NAME}" +
                    "（${UpdateGate.currentVersionCode(context)}）" +
                    " Android ${android.os.Build.VERSION.RELEASE}" +
                    " ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"
                val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("映舟版本", info))
                dialog = "版本信息已复制：\n$info"
            }, icon = "copy")
    }

    dialog?.let { text ->
        AlertDialog(
            onDismissRequest = { if (!updateForced) { dialog = null; updateUrl = ""; updateForced = false } },
            title = { Text("映舟") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(text)
                    Spacer(Modifier.height(4.dp))
                }
            },
            confirmButton = {
                if (updateUrl.isNotBlank()) {
                    TextButton(onClick = { val url = updateUrl; dialog = null; updateUrl = ""; updateForced = false; open(url) }) {
                        Text("下载更新")
                    }
                } else {
                    TextButton(onClick = { dialog = null; updateForced = false }) { Text("知道了") }
                }
            },
            dismissButton = if (updateUrl.isNotBlank() && !updateForced) {
                { TextButton(onClick = { dialog = null; updateUrl = ""; updateForced = false }) { Text("以后再说") } }
            } else null,
        )
    }
}
