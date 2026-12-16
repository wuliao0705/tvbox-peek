package dev.yingzhou.app.ui.update

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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

    LaunchedEffect(Unit) {
        val config = UpdateGate.refresh(context)
        decision = UpdateGate.decide(context, config)
    }

    val recheck: () -> Unit = {
        if (!checking) {
            checking = true
            scope.launch {
                val config = UpdateGate.refresh(context, force = true)
                decision = UpdateGate.decide(context, config)
                checking = false
            }
        }
    }

    when (val d = decision) {
        is UpdateDecision.Killed -> KilledScreen(
            message = d.message,
            checking = checking,
            onRecheck = recheck,
        )
        is UpdateDecision.UpdateAvailable -> {
            content()
            AlertDialog(
                onDismissRequest = {
                    if (!d.forced) {
                        UpdateGate.dismiss(context, d.latest.versionCode)
                        decision = UpdateDecision.Ok
                    }
                },
                title = { Text(if (d.forced) "需要更新映舟" else "映舟有新版本") },
                text = {
                    Column {
                        Text("新版本 ${d.latest.versionName}（当前 ${UpdateGate.currentVersionName(context)}）")
                        if (d.latest.notes.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(d.latest.notes)
                        }
                        if (d.forced) {
                            Spacer(Modifier.height(8.dp))
                            Text("当前版本已停止支持，请更新后继续使用。")
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        // 直达 GitHub Releases APK 地址，浏览器下载后安装。
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(d.latest.apkUrl))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }) { Text("下载更新") }
                },
                dismissButton = {
                    if (!d.forced) {
                        TextButton(onClick = {
                            UpdateGate.dismiss(context, d.latest.versionCode)
                            decision = UpdateDecision.Ok
                        }) { Text("以后再说") }
                    }
                },
            )
        }
        UpdateDecision.Ok -> content()
    }
}

@Composable
private fun KilledScreen(message: String, checking: Boolean, onRecheck: () -> Unit) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("映舟暂时停用", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(16.dp))
                Text(message, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Text(
                    "你的书源、收藏与记录都还在本机，恢复后照常使用。",
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(24.dp))
                Button(onClick = onRecheck, enabled = !checking) {
                    Text(if (checking) "检查中…" else "重新检查")
                }
            }
        }
    }
}
