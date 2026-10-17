package com.wuliao.tvboxpeek

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.wuliao.tvboxpeek.engine.SpiderEngine
import com.wuliao.tvboxpeek.ui.PeekApp

/**
 * 主入口
 * 作者: 无聊
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // 初始化 Python 源引擎
        SpiderEngine.init(applicationContext)
        setContent {
            PeekApp()
        }
    }
}
