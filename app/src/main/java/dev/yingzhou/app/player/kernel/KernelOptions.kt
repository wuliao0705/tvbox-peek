package dev.yingzhou.app.player.kernel

import android.content.Context
import dev.yingzhou.app.data.getBooleanSafe
import dev.yingzhou.app.data.getStringSafe
import dev.yingzhou.app.data.getStringSetSafe
import dev.yingzhou.app.plugin.KernelPlugins

enum class BufferPreset(
    val title: String, val minMs: Int, val maxMs: Int,
    /** 首帧门槛：攒够这么多毫秒就开播，越小起播越快（旧均衡 1500ms 是起播慢主因之一）。 */
    val startMs: Int,
    /** 卡顿恢复门槛：与首帧分开，恢复时多攒一点防反复卡。 */
    val rebufferMs: Int,
) {
    QUICK("快速起播", 5000, 20000, 300, 800), // 默认档：流式边下边播，攒300ms出画面，不等整集/大缓冲
    BALANCED("均衡", 10000, 50000, 700, 1500),
    STABLE("弱网优先", 20000, 90000, 1500, 3000)
}
enum class DecoderMode(val title: String, val detail: String) {
    AUTO("自动选择", "优先使用系统推荐解码器，失败时尝试兼容解码器"),
    HARDWARE("硬解优先", "优先硬件解码，保留系统软件解码作为后备"),
    SOFTWARE("软解优先", "优先系统软件解码，缺少对应软解时使用硬件解码")
}
/** 响度均衡档（学 MyDouyin 跨流响度均衡）：只在 Exo 内核用系统 LoudnessEnhancer
 *  抬小声源的增益，带限幅防爆音；默认关，不改原声。IJK/MPV 暂不套用，设置页明示。 */
enum class LoudnessLevel(val title: String, val detail: String, val gainMb: Int) {
    OFF("关闭", "原声播放，不做增益", 0),
    MILD("轻度", "小声片源抬约 +3.5dB，适合对白偏小的源", 350),
    STRONG("强力", "抬约 +7dB 并限幅，适合整体音量很小的源", 700);
    companion object {
        fun fromName(name: String?): LoudnessLevel =
            entries.firstOrNull { it.name == name } ?: OFF
    }
}
/** MPV 画质档（mpv 官方 scale/deband/correct-downscaling）：只在 MPV 生效。 */
enum class MpvPicture(val title:String,val detail:String){FAST("流畅","快速缩放、不去色带，低端机优先"),BALANCED("均衡","spline36 缩放 + 轻去色带"),QUALITY("画质","ewa_lanczossharp 缩放 + 强去色带 + 正确缩小")}
/** Media3 自适应上限（DefaultTrackSelector.setMaxVideoSize）：多码率源封顶省流量/防弱机硬解 4K。 */
enum class ExoMaxVideo(val title:String,val detail:String,val w:Int,val h:Int){UNLIMITED("不限","按网速自适应到最高码率",Int.MAX_VALUE,Int.MAX_VALUE),P1080("最高 1080p","多码率源封顶 1920×1080",1920,1080),P720("最高 720p","省流量、弱机更稳",1280,720)}
/** MPV 硬解编码范围（hwdec-codecs，mpv-android 同款）：范围外编码走软解，避免个别编码硬解花屏。 */
enum class MpvHwCodecs(val title:String,val detail:String,val value:String){ALL("全部编码","所有编码尝试硬解", "all"),COMMON("常用编码","H.264/HEVC/MPEG/VP8/VP9/AV1 硬解，其余软解","h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1"),MAIN("仅 H.264+HEVC","最稳，其余编码软解","h264,hevc")}
/** IJK 硬解范围（mediacodec-all-videos/avc/hevc，bilibili/ijkplayer ff_ffplay_options）。 */
enum class IjkHwScope(val title:String,val detail:String){ALL("全部视频","mediacodec-all-videos，老格式也尝试硬解"),AVC_HEVC("H.264+HEVC","只硬解主流编码，其余软解"),AVC("仅 H.264","HEVC 等走软解，兼容优先")}
/** IJK 探测大小（probesize/analyzeduration）：小起播快，大兼容怪源。 */
enum class IjkProbe(val title:String,val detail:String,val bytes:Int,val micros:Int){FAST("快速探测","512KB 探测，起播快",512*1024,500_000),BALANCED("均衡探测","1MB 探测（默认）",1024*1024,1_000_000),COMPAT("兼容探测","4MB 探测，怪源/多音轨识别更全、起播慢",4*1024*1024,3_000_000)}
enum class IjkFrameDrop(val title:String,val detail:String,val value:Int){OFF("不丢帧","画面完整，弱机可能音画不同步",0),BALANCED("均衡丢帧","CPU 跟不上时丢少量帧保同步",1),STRONG("强力丢帧","直播/弱机优先保流畅",5)}
data class KernelOptions(val preferredKernel: String = KernelSelectionRules.AUTO, val hardwareDecoding: Boolean = true,
    val audioFocus: Boolean = true, val buffer: BufferPreset = BufferPreset.QUICK,
    val decoderMode: DecoderMode = if (hardwareDecoding) DecoderMode.AUTO else DecoderMode.SOFTWARE,
    /**
     * 本次内核实例的直播档开关（不落盘、非用户设置）：PlaybackService 按
     * 当前条目是否直播决定，直播走 LiveDolbyRules.LIVE_BUFFER 小缓冲+
     * 直播边缘起播，点播走上面的 buffer 预设（默认 QUICK 不受影响）。
     * 缓冲参数在内核构造期定型，直播/点播切换时 Service 重建同 id 内核。
     */
    val live: Boolean = false,
    val loudness: LoudnessLevel = LoudnessLevel.OFF, val mpvPicture: MpvPicture = MpvPicture.BALANCED, val ijkFrameDrop: IjkFrameDrop = IjkFrameDrop.BALANCED, val ijkAccurateSeek: Boolean = true, val exoDecoderFallback: Boolean = true, val exoBackBufferSec: Int = 10, val exoTunneling: Boolean = false, val exoAudioOffload: Boolean = false, val exoMaxVideo: ExoMaxVideo = ExoMaxVideo.UNLIMITED, val mpvInterpolation: Boolean = false, val mpvHwCodecs: MpvHwCodecs = MpvHwCodecs.COMMON, val mpvFastDecode: Boolean = false, val mpvOpenSles: Boolean = false, val ijkHwScope: IjkHwScope = IjkHwScope.AVC_HEVC, val ijkOpenSles: Boolean = false, val ijkSkipLoopFilter: Boolean = false, val ijkProbe: IjkProbe = IjkProbe.BALANCED)
/**
 * 下一次播放真生效判定（哥哥 2026-12-26「要真的可以用」）：
 * 设置页只落盘、服务复用旧内核实例时，必须在 accept 前对齐——
 * 手动首选变了就换到首选核（此前只认直播档/自动回退，设置页改
 * Media3→MPV 后下次播放仍是旧核，断链）；专属项变了同核也重建
 * （构造期定型的隧道/插帧/探测等不重建永不生效）。
 * 例外：本集杜比/回退自动切的核同集不抢回，尊重自动结果到换集。
 */
object KernelProfileRules {
    fun targetId(selection: String, preferredResolved: String, currentId: String,
        autoTarget: String?, autoSwitchedSameIdentity: Boolean): String = when {
        autoTarget != null -> autoTarget
        autoSwitchedSameIdentity -> currentId
        KernelSelectionRules.isAuto(selection) -> currentId
        else -> preferredResolved
    }
    /** 构造参数是否变了（首选名本身不算：自动→Media3 且当前就是
     *  Media3 时无需重建；其余任一专属项/直播档变化都要重建）。 */
    fun optionsChanged(applied: KernelOptions?, desired: KernelOptions): Boolean =
        applied == null || applied.copy(preferredKernel = desired.preferredKernel) != desired
}
class KernelOptionsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("kernel-options", Context.MODE_PRIVATE)
    fun read(): KernelOptions {
        val mode = runCatching { DecoderMode.valueOf(prefs.getStringSafe("decoder-mode", "").orEmpty()) }
            .getOrDefault(if (prefs.getBooleanSafe("hw", true)) DecoderMode.AUTO else DecoderMode.SOFTWARE)
        return KernelOptions(KernelSelectionRules.normalizeSelection(prefs.getStringSafe("kernel", KernelSelectionRules.AUTO)),
            mode != DecoderMode.SOFTWARE, prefs.getBooleanSafe("focus", true),
            runCatching { BufferPreset.valueOf(prefs.getStringSafe("buffer", "QUICK").orEmpty()) }.getOrDefault(BufferPreset.QUICK), mode,
            loudness = LoudnessLevel.fromName(prefs.getStringSafe("loudness", "")), mpvPicture=runCatching{MpvPicture.valueOf(prefs.getStringSafe("mpv-picture","").orEmpty())}.getOrDefault(MpvPicture.BALANCED), ijkFrameDrop=runCatching{IjkFrameDrop.valueOf(prefs.getStringSafe("ijk-framedrop","").orEmpty())}.getOrDefault(IjkFrameDrop.BALANCED), ijkAccurateSeek=prefs.getBooleanSafe("ijk-accurate-seek",true), exoDecoderFallback=prefs.getBooleanSafe("exo-decoder-fallback",true), exoBackBufferSec=prefs.getStringSafe("exo-back-buffer","10")?.toIntOrNull()?.takeIf{it in listOf(0,10,30)}?:10, exoTunneling=prefs.getBooleanSafe("exo-tunneling",false), exoAudioOffload=prefs.getBooleanSafe("exo-audio-offload",false), exoMaxVideo=runCatching{ExoMaxVideo.valueOf(prefs.getStringSafe("exo-max-video","").orEmpty())}.getOrDefault(ExoMaxVideo.UNLIMITED), mpvInterpolation=prefs.getBooleanSafe("mpv-interpolation",false), mpvHwCodecs=runCatching{MpvHwCodecs.valueOf(prefs.getStringSafe("mpv-hw-codecs","").orEmpty())}.getOrDefault(MpvHwCodecs.COMMON), mpvFastDecode=prefs.getBooleanSafe("mpv-fast-decode",false), mpvOpenSles=prefs.getBooleanSafe("mpv-opensles",false), ijkHwScope=runCatching{IjkHwScope.valueOf(prefs.getStringSafe("ijk-hw-scope","").orEmpty())}.getOrDefault(IjkHwScope.AVC_HEVC), ijkOpenSles=prefs.getBooleanSafe("ijk-opensles",false), ijkSkipLoopFilter=prefs.getBooleanSafe("ijk-skip-loop",false), ijkProbe=runCatching{IjkProbe.valueOf(prefs.getStringSafe("ijk-probe","").orEmpty())}.getOrDefault(IjkProbe.BALANCED))
    }
    fun write(value: KernelOptions) { prefs.edit()
        .putString("kernel", KernelSelectionRules.normalizeSelection(value.preferredKernel))
        .putBoolean("hw", value.decoderMode != DecoderMode.SOFTWARE).putString("decoder-mode", value.decoderMode.name)
        .putBoolean("focus", value.audioFocus).putString("buffer", value.buffer.name)
        .putString("loudness", value.loudness.name).putString("mpv-picture",value.mpvPicture.name).putString("ijk-framedrop",value.ijkFrameDrop.name).putBoolean("ijk-accurate-seek",value.ijkAccurateSeek).putBoolean("exo-decoder-fallback",value.exoDecoderFallback).putString("exo-back-buffer",value.exoBackBufferSec.toString()).putBoolean("exo-tunneling",value.exoTunneling).putBoolean("exo-audio-offload",value.exoAudioOffload).putString("exo-max-video",value.exoMaxVideo.name).putBoolean("mpv-interpolation",value.mpvInterpolation).putString("mpv-hw-codecs",value.mpvHwCodecs.name).putBoolean("mpv-fast-decode",value.mpvFastDecode).putBoolean("mpv-opensles",value.mpvOpenSles).putString("ijk-hw-scope",value.ijkHwScope.name).putBoolean("ijk-opensles",value.ijkOpenSles).putBoolean("ijk-skip-loop",value.ijkSkipLoopFilter).putString("ijk-probe",value.ijkProbe.name).apply() }

    // 优化40 内核插件启停：停用集与首选同仓落盘，插件中心/播放设置
    // 同一开关；Exo 宿主核心不可停用（KernelPlugins 归一兜底）。
    // 插件模式已删：内核不再有启停闸门，存量停用集忽略，四核恒可选。
    fun disabledKernels(): Set<String> = emptySet()

    /** 切换某内核启停并落盘；停用当前首选时首选回退 Exo，不留悬空选择。 */
    fun setKernelEnabled(kernelId: String, enabled: Boolean): Set<String> {
        val next = KernelPlugins.toggle(disabledKernels(), kernelId, enabled)
        prefs.edit().putStringSet("disabled-kernels", next).apply()
        val options = read()
        // 自动档不因停用某核被打回 Media3：选核时自然跳过停用核。
        if (!KernelSelectionRules.isAuto(options.preferredKernel) &&
            !KernelPlugins.isEnabled(options.preferredKernel, next)) {
            write(options.copy(preferredKernel = KernelPlugins.EXO))
        }
        return next
    }
}
/** 场景预设（优化13）：一次套用解码+缓冲+自动换源+去广告四项；
 *  手动改任一项后组合不再与任一预设一致，界面呈现「自定义组合」，
 *  不假装仍在预设内。后台播放/音频焦点/内核不在预设范围内。 */
data class ScenePreset(val name: String, val tagline: String,
    val decoder: DecoderMode, val buffer: BufferPreset)
object ScenePresets {
    val all = listOf(
        ScenePreset("均衡推荐", "日常首选，起播与稳定兼顾", DecoderMode.AUTO, BufferPreset.BALANCED),
        ScenePreset("弱网稳定", "网络波动时少卡顿，起播稍慢", DecoderMode.AUTO, BufferPreset.STABLE),
        ScenePreset("快速起播", "稳定网络秒开，缓冲余量小", DecoderMode.HARDWARE, BufferPreset.QUICK),
    )
    /** 当前组合命中的预设；四项全一致才算命中，否则 null（自定义组合）。 */
    fun match(decoder: DecoderMode, buffer: BufferPreset,
        autoSwitchSource: Boolean, adFilter: Boolean): ScenePreset? =
        if (!autoSwitchSource || !adFilter) null
        else all.firstOrNull { it.decoder == decoder && it.buffer == buffer }
}

data class KernelCapability(
    val id: String, val title: String,
    /** 本机 native 可用性（.so 能否加载/系统版本），与启停无关。 */
    val available: Boolean, val detail: String,
    /** 内核插件启停（优化40）：停用后不被选择/回退选中；Exo 恒启用。 */
    val enabled: Boolean = true,
) {
    /** 真能被选/被回退选中：可用且启用。 */
    val usable: Boolean get() = available && enabled
}
object KernelRegistry {
    /** 三内核注册为内核插件（KernelPlugins 声明单源）：Exo 宿主核心
     *  默认兜底，IJK / MPV 可启停可选，失败由 Service 回滚/回退。 */
    fun normalize(id: String?): String = KernelPlugins.normalize(id)

    private fun classPresent(name: String): Boolean =
        runCatching { Class.forName(name, false, KernelRegistry::class.java.classLoader) }
            .isSuccess

    // IJK 可用性不能只查 Java 类：.so 加载失败时设置页仍显示可用、
    // 构造期才抛 UnsatisfiedLinkError 靠各处 catch 回退，文案与
    // 真实原因对不上（清单30 根因9）。native 探测结果缓存，
    // capabilities 被回退链/换核/设置页高频调用也不重复 load。
    @Volatile private var ijkNativeLoadable: Boolean? = null

    private fun ijkAvailable(context: Context): Boolean {
        if (!classPresent("tv.danmaku.ijk.media.player.IjkMediaPlayer")) return false
        ijkNativeLoadable?.let { return it }
        return synchronized(this) {
            ijkNativeLoadable ?: run {
                // 探测就是真 load .so：先落崩溃标记（软解口径，加载
                // 崩溃直接整核隔离），否则加载期 SIGSEGV 无标记，
                // 设置页/回退链每次进程启动都再探再崩。
                val guard = dev.yingzhou.app.player.IjkCrashGuard(context)
                val attempt = guard.beginAttemptIfIdle(hardwareDecoding = false)
                try {
                    dev.yingzhou.app.player.IjkKernel.nativeLoadable()
                } finally {
                    guard.clearAttempt(attempt)
                }
            }.also { ijkNativeLoadable = it }
        }
    }

    fun capabilities(context: Context): List<KernelCapability> {
        // 原生崩溃隔离：软解也崩过则整核不可用，自动选核/回退链/
        // 杜比自动切都不再选 IJK；硬解崩过仍可用但强制软解。
        // 隔离判定必须在 native 探测之前：整核隔离时连 .so 都不许
        // 再 load（旧版先探测，隔离拦不住加载期崩溃循环）。
        val ijkGuardLevel = dev.yingzhou.app.player.IjkCrashGuard(context).level()
        val mpvGuardLevel = dev.yingzhou.app.player.MpvCrashGuard(context).level()
        val ijkOk = !dev.yingzhou.app.player.IjkCrashGuardRules
            .kernelQuarantined(ijkGuardLevel) && ijkAvailable(context)
        val disabled = KernelOptionsStore(context).disabledKernels()
        return listOf(
            KernelCapability("exo", "Exo / Media3（默认）", true,
                "系统硬件 / 软件解码 · HLS / DASH / 字幕 · 起播最快",
                enabled = true),
            KernelCapability("ijk", "IJKPlayer",
                // 可用性必须含 native 真能加载：旧版只看隔离，.so 加载
                // 失败仍报可用，回退链选中后 create 抛错、链被迫绕行；
                // 设置页也对用户说谎。probe 是真 load，失败即不可用。
                ijkOk &&
                    !dev.yingzhou.app.player.IjkCrashGuardRules.kernelQuarantined(ijkGuardLevel),
                when {
                    dev.yingzhou.app.player.IjkCrashGuardRules.kernelQuarantined(ijkGuardLevel) ->
                        "上次原生崩溃已隔离 · 自动使用其他内核 · 更新版本或 7 天后解除"
                    !ijkOk -> "native 库无法加载（本机 ABI/页大小不兼容）· 自动使用其他内核"
                    !dev.yingzhou.app.player.IjkCrashGuardRules.allowsHardware(ijkGuardLevel) ->
                        "上次硬解原生崩溃 · 已强制软解 · 失败自动回退"
                    else -> "FFmpeg 软解 + MediaCodec · 直播/老格式兼容 · 失败自动回退"
                },
                enabled = KernelPlugins.isEnabled("ijk", disabled)),
            KernelCapability("mpv", "MPV",
                android.os.Build.VERSION.SDK_INT >= 26 &&
                    classPresent("dev.jdtech.mpv.MPVLib") &&
                    !dev.yingzhou.app.player.NativeCrashGuardRules.kernelQuarantined(mpvGuardLevel),
                when {
                    dev.yingzhou.app.player.NativeCrashGuardRules.kernelQuarantined(mpvGuardLevel) ->
                        "上次原生崩溃已隔离 · 自动使用其他内核 · 更新版本或 7 天后解除"
                    !dev.yingzhou.app.player.NativeCrashGuardRules.allowsHardware(mpvGuardLevel) ->
                        "上次硬解原生崩溃 · 已强制软解 · 失败自动回退"
                    else ->
                        "libmpv + FFmpeg · gpu-next 修杜比视界/HDR 偏色 · MKV/ASS/多音轨最强 · 需 Android 8.0+ · 失败自动回退"
                },
                enabled = KernelPlugins.isEnabled("mpv", disabled)),
        )
    }

    /** 当前真能被选中的内核 id 集（可用且启用），回退链/首选解析共用。 */
    fun usableIds(context: Context): Set<String> =
        capabilities(context).filter { it.usable }.map { it.id }.toSet()

    fun create(context: Context, id: String, options: KernelOptions): dev.yingzhou.app.player.VideoKernel {
        // 内核插件停用守卫：所有创建路径（首选/手动切/杜比切/回退）
        // 都过注册表，停用的内核不许被任何路径偷偷拉起。
        val target = normalize(id)
        require(KernelPlugins.isEnabled(
            target, KernelOptionsStore(context).disabledKernels())) {
            "${KernelPlugins.displayName(target)} 内核插件已停用，已回退 Exo"
        }
        return when (target) {
            "ijk" -> {
                check(!dev.yingzhou.app.player.IjkCrashGuard(context).kernelQuarantined()) {
                    "IJK 上次原生崩溃已隔离，已回退 Exo"
                }
                check(ijkAvailable(context)) { "IJK native 库无法加载，已回退 Exo" }
                dev.yingzhou.app.player.IjkKernel(context, options)
            }
            "mpv" -> {
                check(!dev.yingzhou.app.player.MpvCrashGuard(context).kernelQuarantined()) {
                    "MPV 上次原生崩溃已隔离，已回退 Exo"
                }
                require(android.os.Build.VERSION.SDK_INT >= 26) { "MPV 内核需 Android 8.0+" }
                dev.yingzhou.app.player.MpvKernel(context, options)
            }
            else -> dev.yingzhou.app.player.ExoKernel(context, options)
        }
    }
}
