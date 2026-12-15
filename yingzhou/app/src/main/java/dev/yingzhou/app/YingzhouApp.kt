package dev.yingzhou.app

import android.app.Application

/**
 * 应用入口。Python 解释器不在 onCreate 里同步启动：
 * Chaquopy 首次 import 会解压标准库，放到后台线程由 PythonBridge 懒加载，
 * 避免冷启动卡白屏，也避免 Python 启动失败直接拖垮整个进程。
 */
class YingzhouApp : Application(), coil.ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        instance = this
        if (dev.yingzhou.app.reader.legado.account.AliceSite.isProcess(this)) {
            dev.yingzhou.app.reader.legado.account.AliceSite.prepare()
            return
        }
        if (dev.yingzhou.app.reader.legado.account.ReaderLoginProcess.isLoginProcess(this)) {
            dev.yingzhou.app.reader.legado.account.ReaderLoginProcess.prepare(this)
            return
        }
        dev.yingzhou.app.diagnostics.AppLog.init(this)
        dev.yingzhou.app.subscription.PlatformHttpTransport.initialize(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (dev.yingzhou.app.reader.legado.account.ReaderLoginProcess.isLoginProcess(this)) return
        if (dev.yingzhou.app.reader.legado.account.AliceSite.isProcess(this)) return
        dev.yingzhou.app.diagnostics.AppLog.record("应用", "系统内存通知", if (level == 20) "INFO" else "WARN", "等级 $level")
    }

    override fun newImageLoader(): coil.ImageLoader = coil.ImageLoader.Builder(this)
        .okHttpClient(okhttp3.OkHttpClient.Builder()
            .addInterceptor(dev.yingzhou.app.diagnostics.RequestLogInterceptor("图片")).build())
        .build()

    companion object {
        lateinit var instance: YingzhouApp
            private set
    }
}
