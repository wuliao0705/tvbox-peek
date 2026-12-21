package io.nekohasekai.sagernet.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet

/**
 * 助手通道前台服务：保活 AssistantLink 的 WebSocket 长连接，
 * 使助手推送/远程指令在 App 退到后台时也能实时到达（离线消息服务端排队、
 * 上线按 cursor 补发，所以服务被系统杀掉也不会丢指令，只是延迟）。
 *
 * foregroundServiceType：Manifest 线已注册为 dataSync（并声明了
 * FOREGROUND_SERVICE_DATA_SYNC 权限），代码与之对齐传 DATA_SYNC 类型。
 * 注意 Android 15（targetSdk 35）对 dataSync 前台服务有 24 小时内累计 6 小时上限，
 * 到期系统强制停服（onTimeout），长连接会断、靠服务端队列+cursor 补发不丢指令，
 * 但实时推送会降级。若要常驻无上限，改 specialUse：Manifest 改
 * foregroundServiceType="specialUse" + FOREGROUND_SERVICE_SPECIAL_USE 权限 +
 * service 内 android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE 属性，
 * 本文件常量同步改 FOREGROUND_SERVICE_TYPE_SPECIAL_USE（个人侧载不走 Play 审核）。
 *
 * 生命周期：start() 后连接通道，stop()/onDestroy 断开通道；
 * 通道连接状态变化时刷新常驻通知文案。
 */
class AssistantService : Service(), AssistantLink.StateListener {

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        AssistantLink.addStateListener(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundWithType(buildNotification(AssistantLink.connectionState))
        AssistantLink.connect()
        return START_STICKY
    }

    override fun onDestroy() {
        AssistantLink.removeStateListener(this)
        AssistantLink.disconnect()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onConnectionStateChanged(state: AssistantLink.ConnectionState) {
        val manager = ContextCompat.getSystemService(this, NotificationManager::class.java)
            ?: return
        try {
            manager.notify(NOTIFICATION_ID, buildNotification(state))
        } catch (e: Exception) {
            // 通知刷新失败不影响通道
        }
    }

    private fun startForegroundWithType(notification: Notification) {
        // 与 Manifest 声明的 foregroundServiceType="specialUse" 对齐（无 dataSync 的 6 小时上限，个人侧载）；
        // 类型与 Manifest 不一致时系统抛异常，兜底退回两参版（用 Manifest 类型）。
        try {
            if (Build.VERSION.SDK_INT >= 34) { // SPECIAL_USE 类型常量 API 34+
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Throwable) {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = ContextCompat.getSystemService(this, NotificationManager::class.java)
            ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "澄流助手通道",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "助手推送节点与远程操作通道的常驻通知"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(state: AssistantLink.ConnectionState): Notification {
        val text = when (state) {
            AssistantLink.ConnectionState.CONNECTED -> "已连接，助手可推送节点与远程操作"
            AssistantLink.ConnectionState.CONNECTING -> "正在连接助手通道…"
            AssistantLink.ConnectionState.RECONNECTING -> "连接中断，正在重连…"
            AssistantLink.ConnectionState.DISCONNECTED -> "未连接，打开 App 后自动恢复"
            AssistantLink.ConnectionState.UNPAIRED -> "未配对，在设置里输入配对码启用"
        }
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        val pendingIntent = if (launchIntent != null) {
            PendingIntent.getActivity(
                this,
                0,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        PendingIntent.FLAG_IMMUTABLE
                    } else {
                        0
                    }
            )
        } else {
            null
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_service_active)
            .setContentTitle("澄流助手通道")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pendingIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "chengliu-assistant"
        private const val NOTIFICATION_ID = 0x434C // "CL"，避开代理服务通知 id=1

        /**
         * 启动前台服务并连接助手通道。Android 12+ 后台启动前台服务受限，
         * 应在 App 前台（如用户开启助手开关/配对成功）时调用；
         * 启动被系统拒绝时返回 false 并记日志，不抛异常。
         */
        fun start(context: Context = SagerNet.application): Boolean {
            return try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, AssistantService::class.java)
                )
                true
            } catch (e: Exception) {
                AssistantLog.append(
                    "service", "启动助手通道服务失败 ${e.javaClass.simpleName}", "failed"
                )
                false
            }
        }

        /** 停止服务并断开助手通道（不撤销配对，重新 start 即可恢复）。 */
        fun stop(context: Context = SagerNet.application) {
            try {
                context.stopService(Intent(context, AssistantService::class.java))
            } catch (e: Exception) {
                // 服务未运行等情况忽略
            }
            AssistantLink.disconnect()
        }
    }
}
