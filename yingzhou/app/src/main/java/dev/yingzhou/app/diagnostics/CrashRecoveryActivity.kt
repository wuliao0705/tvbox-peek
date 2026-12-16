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
 */
class CrashRecoveryActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val summary = intent.getStringExtra(EXTRA_SUMMARY).orEmpty().take(4000)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(56, 72, 56, 56)
        }
        root.addView(TextView(this).apply {
            text = "映舟刚才异常退出"
            textSize = 22f
        })
        root.addView(TextView(this).apply {
            text = "已记录这次异常，你的站源、历史和收藏仍保留。\n重新打开后若再次出现，可在设置里导出诊断日志。"
            textSize = 15f
            setPadding(0, 28, 0, 36)
        })
        root.addView(Button(this).apply {
            text = "重新打开映舟"
            setOnClickListener {
                runCatching {
                    startActivity(
                        Intent(this@CrashRecoveryActivity, MainActivity::class.java)
                            .addFlags(
                                Intent.FLAG_ACTIVITY_NEW_TASK or
                                    Intent.FLAG_ACTIVITY_CLEAR_TASK,
                            ),
                    )
                }
                finish()
            }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(Button(this).apply {
            text = "关闭"
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        if (summary.isNotBlank()) {
            root.addView(ScrollView(this).apply {
                addView(TextView(this@CrashRecoveryActivity).apply {
                    text = summary
                    textSize = 12f
                    setPadding(0, 36, 0, 0)
                    setTextIsSelectable(true)
                })
            }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        setContentView(root)
    }

    companion object {
        const val EXTRA_SUMMARY = "crash_summary"
    }
}
