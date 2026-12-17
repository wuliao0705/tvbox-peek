package dev.yingzhou.app.diagnostics

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.yingzhou.app.MainActivity

/**
 * 崩溃后的错误恢复页。刻意只用原生 View、不走 Compose/主题库：
 * 崩溃若源于主题或 Compose 初始化，恢复页本身不能再依赖它们。
 * 重启必须由用户手动点，避免启动即崩时自动重启形成崩溃循环。
 * 整页可滚动：小窗口/大字体下按钮不被摘要挤出可见区。
 */
class CrashRecoveryActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val summary = intent.getStringExtra(EXTRA_SUMMARY).orEmpty().take(4000)
        // 内边距/按钮高按 dp 换算：写死 px 在高密度屏上会挤成一团、按钮不够 48dp。
        val dp = resources.displayMetrics.density
        fun px(value: Int) = (value * dp).toInt()
        val status = TextView(this).apply {
            textSize = 14f; setPadding(0, px(12), 0, 0)
            accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(px(28), px(36), px(28), px(28))
        }
        root.addView(TextView(this).apply {
            text = "映舟刚才异常退出"
            textSize = 22f
        })
        root.addView(TextView(this).apply {
            text = "已记录这次异常，你的站源、历史和收藏仍保留。\n重新打开后若再次出现，可在设置里导出诊断日志。"
            textSize = 15f
            setPadding(0, px(14), 0, px(18))
        })
        lateinit var reopen: Button
        reopen = Button(this).apply {
            text = "重新打开映舟"
            minHeight = px(48)
            setOnClickListener {
                // 启动期间禁用防连点；失败不 finish、原地反馈可重试。
                isEnabled = false
                status.text = ""
                val started = runCatching {
                    startActivity(
                        Intent(this@CrashRecoveryActivity, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                }.isSuccess
                if (started) finish() else {
                    isEnabled = true
                    status.text = "重新打开失败，请重试，或点下方「关闭」后从桌面图标打开。"
                }
            }
        }
        root.addView(reopen, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(Button(this).apply {
            text = "关闭"
            minHeight = px(48)
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(status)
        if (summary.isNotBlank()) {
            root.addView(TextView(this).apply {
                text = summary
                textSize = 12f
                setPadding(0, px(18), 0, 0)
                setTextIsSelectable(true)
            })
        }
        setContentView(ScrollView(this).apply { addView(root) })
    }

    companion object {
        const val EXTRA_SUMMARY = "crash_summary"
    }
}
