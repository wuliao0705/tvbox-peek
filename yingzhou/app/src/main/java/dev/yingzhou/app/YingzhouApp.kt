package dev.yingzhou.app

import android.content.ComponentCallbacks2

/**
 * 应用入口。继承阅读 Archive 的 io.legado.app.App（整套嵌入，GPL-3.0），
 * 主进程先跑其初始化再叠加映舟初始化。Python 解释器不在 onCreate 里同步启动：
 * Chaquopy 首次 import 会解压标准库，放到后台线程由 PythonBridge 懒加载，
 * 避免冷启动卡白屏，也避免 Python 启动失败直接拖垮整个进程。
 */
class YingzhouApp : io.legado.app.App(), coil.ImageLoaderFactory {

    override fun onCreate() {
        instance = this
        // 阅读 Archive 整套嵌入：主进程先跑 Archive App.onCreate 全套初始化
        // （CrashHandler/主题/LiveEventBus/Cronet 预下载/DefaultData 等），
        // 再叠加映舟初始化。映舟的爱丽丝/登录子进程不跑 Archive 初始化，
        // 与嵌入前子进程只做 prepare 的口径一致（Application.onCreate 本身
        // 为空实现，子进程跳过 super 调用不影响其余生命周期）。
        val isSubProcess =
            dev.yingzhou.app.reader.legado.account.AliceSite.isProcess(this) ||
            dev.yingzhou.app.reader.legado.account.ReaderLoginProcess.isLoginProcess(this)
        if (!isSubProcess) {
            // 首帧必读的 SharedPreferences 文件与更新门缓存提前在后台线程
            // 触发磁盘加载，与 Archive 初始化/Activity 创建并行；否则每个
            // prefs 文件的首次 get 都在主线程等自己的磁盘读（外观/设置/
            // 历史/主题/日志/播放/音乐/搜索历史共十余个文件串行等）。
            // 只预热加载不写任何值，读到的仍是同一份数据；失败不影响启动，
            // 主线程首次读取时按原路径再等一次即可。
            Thread {
                runCatching {
                    for (name in arrayOf(
                        "appearance_v1", "home_appearance", "home_layout",
                        "yingzhou_settings", "yingzhou_library",
                        "yingzhou_theme_library", "app-log",
                        "playback-advanced-v1", "music_plugins_v1",
                        "music_library_v1", "yingzhou_search_history",
                        "update_gate",
                    )) {
                        runCatching {
                            getSharedPreferences(name, MODE_PRIVATE).all
                        }
                    }
                    dev.yingzhou.app.update.UpdateGate.preloadCached(this)
                }
            }.apply { isDaemon = true; name = "startup-prewarm" }.start()
            // Archive 初始化失败不能拖垮映舟冷启动：阅读入口打开时会再暴露问题，
            // 视频/音乐等区块不应陪葬。但失败须留痕，禁止静默吞掉。
            runCatching { super.onCreate() }
                .onFailure { android.util.Log.e("YingzhouApp", "Archive App.onCreate 失败", it) }
        }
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
        runCatching { dev.yingzhou.app.cloudpan.CloudPanCookieBridge.init(this) }
        // 主题恢复（目录扫描+清单解析）在 IO 线程跑；提前到 Application 阶段
        // 启动，与 Activity 创建/首帧并行，ThemeStartupGate 等待时间随之缩短。
        // 预热失败不能拖垮 Application：恢复页与主界面同进程，
        // 这里抛异常会让崩溃恢复页也打不开。失败由 ThemeStartupGate 兜底。
        runCatching { dev.yingzhou.app.themes.ThemeLibrary.get(this) }
        // 阅读首启空源：默认书源（番茄等）后台自动导入 Archive 书源库，
        // 幂等不覆盖老用户；失败留标记未落盘，下次启动重试。
        Thread {
            // 延后到首帧之后，不与冷启动抢 IO。
            runCatching { Thread.sleep(3_000L) }
            runCatching { dev.yingzhou.app.reader.ArchiveDefaultSources.ensureImported(this) }
                .onFailure { android.util.Log.e("YingzhouApp", "默认书源导入失败", it) }
        }.apply { isDaemon = true; name = "archive-default-sources" }.start()
        // 本地自动备份（优化26/27）：延后到首帧后后台跑，每 24 小时
        // 最多一份、保留 3 份，只存私有目录；失败不影响启动，
        // 设置页「恢复最近自动备份」走预览确认恢复。
        Thread {
            runCatching { Thread.sleep(8_000L) }
            runCatching { dev.yingzhou.app.data.AutoBackup.maybeRun(this) }
                .onFailure { android.util.Log.e("YingzhouApp", "自动备份失败", it) }
            // 追剧低频检查（自主想法28）：到期（≥6h）才同步本机历史
            // 集数并通知新集；无后台常驻，进程被杀期间不检查。
            runCatching { dev.yingzhou.app.follow.FollowSync.run(this) }
                .onFailure { android.util.Log.e("YingzhouApp", "追剧检查失败", it) }
        }.apply { isDaemon = true; name = "auto-backup" }.start()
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
        // 优化56-路D：此前只回收 Coil，阅读图片内存层（28+12MB）、
        // 列表/详情/取址/文件夹页短缓存全留着，系统喊紧张仍被杀。
        // 按 MemoryTrimRules 分级真回收：切后台（UI_HIDDEN）不清
        // （回前台还要用），前台紧张清短缓存，危急再清阅读图片
        // 内存层（磁盘层保留）。每项独立 runCatching，一项失败不
        // 挡其余回收；AppGraph 未初始化时 content 访问自动跳过。
        val trimAction = dev.yingzhou.app.player.MemoryTrimRules.action(level)
        if (trimAction != dev.yingzhou.app.player.MemoryTrimRules.Action.NONE) {
            runCatching { AppGraph.content.clearTransientCaches() }
            runCatching { dev.yingzhou.app.player.PlaybackSource.clearResolveCache() }
            runCatching { dev.yingzhou.app.ui.folder.FolderPageCache.clear() }
            if (trimAction == dev.yingzhou.app.player.MemoryTrimRules.Action.FULL) {
                runCatching { dev.yingzhou.app.reader.ReaderImageCache.trimMemory() }
            }
        }
        // TRIM_MEMORY_UI_HIDDEN(20) 只是切后台，不是内存不足，不记 WARN 误导诊断。
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW &&
            level != ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            dev.yingzhou.app.diagnostics.AppLog.record("应用", "系统内存通知", "WARN", "等级 $level")
        }
    }

    @Volatile private var imageLoaderCreated = false

    override fun newImageLoader(): coil.ImageLoader {
        // 构建成功后才标记：构建失败时 onTrimMemory 不应为回收再触发一次构建。
        // 低内存机降档：内存/磁盘缓存与并发都收紧，避免封面墙把进程挤掉。
        val lowRam = runCatching {
            (getSystemService(android.app.ActivityManager::class.java))?.isLowRamDevice == true
        }.getOrDefault(false)
        return coil.ImageLoader.Builder(this)
        // 共享连接池（与接口/播放同主机复用 TLS），但换图片专用调度器。
        // 2026-12-23 卡顿审计 P0-3：并发从 64/16 收敛到 32/8（低内存 5）——
        // 整屏封面同时下+解码抢 CPU 与主线程帧预算，滚动中几十张一起亮
        // 反而掉帧；8 并发仍远高于 OkHttp 默认 5，首屏不排队。
        .okHttpClient(dev.yingzhou.app.net.SharedHttp.builder()
            .dispatcher(okhttp3.Dispatcher().apply {
                maxRequests = IMAGE_MAX_REQUESTS
                maxRequestsPerHost =
                    if (lowRam) IMAGE_MAX_PER_HOST_LOW_RAM else IMAGE_MAX_PER_HOST
            })
            .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(25, java.util.concurrent.TimeUnit.SECONDS)
            // 豆瓣图片防盗链：无 Referer 418、okhttp UA 403，先补头再记日志。
            .addInterceptor(dev.yingzhou.app.recommendation.DoubanMedia.imageInterceptor)
            // Bangumi/CMS 海报同理补浏览器 UA + 同源 Referer（已有头不覆盖）。
            .addInterceptor(dev.yingzhou.app.ui.imaging.ImageHeadersInterceptor())
            .addInterceptor(dev.yingzhou.app.diagnostics.RequestLogInterceptor("图片")).build())
        // 海报站常回 no-cache，尊重它会导致每次进页全量重下；海报按 URL 不可变，强制走磁盘缓存。
        .respectCacheHeaders(false)
        // 双图片栈（Coil 海报 + Glide 阅读封面/漫画）各占一份缓存：
        // Coil 内存 0.20 堆 + Glide 默认池/缓存叠加，后台回收压力大。
        // 海报已按布局尺寸降采样（整屏约十余张 360×540 ≈ 10MB 量级），
        // 0.15 仍够多轮滚动命中；低内存机 0.10。
        .memoryCache { coil.memory.MemoryCache.Builder(this).maxSizePercent(if (lowRam) 0.10 else 0.15).build() }
        .diskCache {
            coil.disk.DiskCache.Builder()
                .directory(java.io.File(cacheDir, "image_cache"))
                // 与 Glide 磁盘缓存同口径 192MB（低内存 96MB）：双栈合计
                // 上限从 512MB 降到 384MB，LRU 淘汰只影响回源重下。
                .maxSizeBytes(if (lowRam) 96L * 1024 * 1024 else 192L * 1024 * 1024)
                .build()
        }
        // 裸 AsyncImage(String) 也统一解析封面形状并按目标尺寸选档，失败回退原图。
        .components { add(dev.yingzhou.app.ui.imaging.CoverHiResInterceptor()) }
        // 全局 crossfade 关（P0-3）：海报墙每张图进屏都淡入，滚动中几十张
        // 同时动画+解码。只详情头图/查看器等单图场景在请求级显式开
        // （CoverUrl.request 的 crossfade 参数 / originalSize）。
        .crossfade(false)
        .build()
        .also { imageLoaderCreated = true }
    }

    companion object {
        lateinit var instance: YingzhouApp
            private set

        /** 图片并发上限（P0-3 收敛值，单测锁定防回退到 64/16）。 */
        const val IMAGE_MAX_REQUESTS = 32
        const val IMAGE_MAX_PER_HOST = 8
        const val IMAGE_MAX_PER_HOST_LOW_RAM = 5
    }
}
