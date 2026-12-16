package dev.yingzhou.app

import android.app.Application
import android.content.ComponentCallbacks2

/**
 * 应用入口。Python 解释器不在 onCreate 里同步启动：
 * Chaquopy 首次 import 会解压标准库，放到后台线程由 PythonBridge 懒加载，
 * 避免冷启动卡白屏，也避免 Python 启动失败直接拖垮整个进程。
 */
class YingzhouApp : Application(), coil.ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        instance = this
        // 任一启动组件失败都不能拖垮 Application.onCreate 形成每次启动必崩：
        // 子进程准备失败由对应 Activity 的就绪检查兜底，主进程日志/传输失败降级运行。
        if (dev.yingzhou.app.reader.legado.account.AliceSite.isProcess(this)) {
            runCatching { dev.yingzhou.app.reader.legado.account.AliceSite.prepare() }
            return
        }
        if (dev.yingzhou.app.reader.legado.account.ReaderLoginProcess.isLoginProcess(this)) {
            runCatching { dev.yingzhou.app.reader.legado.account.ReaderLoginProcess.prepare(this) }
            return
        }
        runCatching { dev.yingzhou.app.diagnostics.AppLog.init(this) }
            .onFailure {
                // 日志初始化失败也不能没有崩溃兜底：单独装会话记录+恢复页。
                runCatching { dev.yingzhou.app.diagnostics.SessionDiagnostics.start(this, true) }
            }
        runCatching { dev.yingzhou.app.subscription.PlatformHttpTransport.initialize(this) }
        // 主题恢复（目录扫描+清单解析）在 IO 线程跑；提前到 Application 阶段
        // 启动，与 Activity 创建/首帧并行，ThemeStartupGate 等待时间随之缩短。
        dev.yingzhou.app.themes.ThemeLibrary.get(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (dev.yingzhou.app.reader.legado.account.ReaderLoginProcess.isLoginProcess(this)) return
        if (dev.yingzhou.app.reader.legado.account.AliceSite.isProcess(this)) return
        // 此前只记日志不回收：系统喊内存紧张时海报位图仍占着两成堆，
        // 正是后台被杀/回前台重建的元凶。按等级真回收 Coil 内存缓存；
        // ImageLoader 未建过就不为回收而新建。
        if (imageLoaderCreated) {
            runCatching { coil.Coil.imageLoader(this).memoryCache?.trimMemory(level) }
        }
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            dev.yingzhou.app.diagnostics.AppLog.record("应用", "系统内存通知", "WARN", "等级 $level")
        }
    }

    @Volatile private var imageLoaderCreated = false

    override fun newImageLoader(): coil.ImageLoader {
        imageLoaderCreated = true
        return coil.ImageLoader.Builder(this)
        // 共享连接池（与接口/播放同主机复用 TLS），但换图片专用调度器：
        // 海报墙同图床并发默认只有 5，提到 12 后整屏封面不再排队逐张亮。
        .okHttpClient(dev.yingzhou.app.net.SharedHttp.builder()
            .dispatcher(okhttp3.Dispatcher().apply {
                maxRequests = 48
                maxRequestsPerHost = 12
            })
            .connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(40, java.util.concurrent.TimeUnit.SECONDS)
            // 豆瓣图片防盗链：无 Referer 418、okhttp UA 403，先补头再记日志。
            .addInterceptor(dev.yingzhou.app.recommendation.DoubanMedia.imageInterceptor)
            // Bangumi/CMS 海报同理补浏览器 UA + 同源 Referer（已有头不覆盖）。
            .addInterceptor(dev.yingzhou.app.ui.imaging.ImageHeadersInterceptor())
            .addInterceptor(dev.yingzhou.app.diagnostics.RequestLogInterceptor("图片")).build())
        // 海报站常回 no-cache，尊重它会导致每次进页全量重下；海报按 URL 不可变，强制走磁盘缓存。
        .respectCacheHeaders(false)
        // 0.25 堆在 512MB 堆上就是 128MB 位图，GC 与后台回收压力都大；
        // 海报已按布局尺寸降采样，0.20 仍够整屏多轮滚动命中。
        .memoryCache { coil.memory.MemoryCache.Builder(this).maxSizePercent(0.20).build() }
        .diskCache {
            coil.disk.DiskCache.Builder()
                .directory(java.io.File(cacheDir, "image_cache"))
                .maxSizeBytes(256L * 1024 * 1024)
                .build()
        }
        // 裸 AsyncImage(String) 也统一解析封面形状并按目标尺寸选档，失败回退原图。
        .components { add(dev.yingzhou.app.ui.imaging.CoverHiResInterceptor()) }
        .crossfade(true)
        .build()
    }

    companion object {
        lateinit var instance: YingzhouApp
            private set
    }
}
