package com.wuliao.tvboxpeek.engine

import android.content.Context
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 源引擎：Chaquopy Python 桥接，跑 .py 源
 * 从零实现，吸收 webhtv/PeekPro 的 Chaquopy 经验
 * 作者: 无聊
 */
object SpiderEngine {

    private var py: Python? = null
    private val gson = Gson()

    /** 初始化 Python 运行时 */
    fun init(context: Context) {
        if (py == null) {
            if (!Python.isStarted()) {
                Python.start(AndroidPlatform(context))
            }
            py = Python.getInstance()
        }
    }

    /** 调用 Python 源的某个方法 */
    suspend fun call(pyPath: String, method: String, vararg args: Any): String =
        withContext(Dispatchers.IO) {
            val argsJson = gson.toJson(args.toList())
            try {
                val module = py?.getModule("app")
                val result = module?.callAttr("bridge", pyPath, method, argsJson)
                result?.toString() ?: """{"error":"Python 未初始化"}"""
            } catch (e: Exception) {
                """{"error":"${e.message}"}"""
            }
        }

    /** 解析 JSON 结果 */
    inline fun <reified T> parse(json: String): T? {
        return try {
            gson.fromJson(json, T::class.java)
        } catch (e: Exception) {
            null
        }
    }
}
