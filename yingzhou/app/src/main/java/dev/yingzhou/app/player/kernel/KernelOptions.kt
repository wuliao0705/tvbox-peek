package dev.yingzhou.app.player.kernel

import android.content.Context

enum class BufferPreset(
    val title: String, val minMs: Int, val maxMs: Int,
    /** 首帧门槛：攒够这么多毫秒就开播，越小起播越快（旧均衡 1500ms 是起播慢主因之一）。 */
    val startMs: Int,
    /** 卡顿恢复门槛：与首帧分开，恢复时多攒一点防反复卡。 */
    val rebufferMs: Int,
) {
    QUICK("快速起播", 5000, 20000, 300, 800),
    BALANCED("均衡", 10000, 50000, 700, 1500),
    STABLE("弱网优先", 20000, 90000, 1500, 3000)
}
enum class DecoderMode(val title: String, val detail: String) {
    AUTO("自动选择", "优先使用系统推荐解码器，失败时尝试兼容解码器"),
    HARDWARE("硬解优先", "优先硬件解码，保留系统软件解码作为后备"),
    SOFTWARE("软解优先", "优先系统软件解码，缺少对应软解时使用硬件解码")
}
data class KernelOptions(val preferredKernel: String = "exo", val hardwareDecoding: Boolean = true,
    val audioFocus: Boolean = true, val buffer: BufferPreset = BufferPreset.BALANCED,
    val decoderMode: DecoderMode = if (hardwareDecoding) DecoderMode.AUTO else DecoderMode.SOFTWARE)
class KernelOptionsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("kernel-options", Context.MODE_PRIVATE)
    fun read(): KernelOptions {
        val mode = runCatching { DecoderMode.valueOf(prefs.getString("decoder-mode", "").orEmpty()) }
            .getOrDefault(if (prefs.getBoolean("hw", true)) DecoderMode.AUTO else DecoderMode.SOFTWARE)
        return KernelOptions("exo", mode != DecoderMode.SOFTWARE, prefs.getBoolean("focus", true),
            runCatching { BufferPreset.valueOf(prefs.getString("buffer", "BALANCED").orEmpty()) }.getOrDefault(BufferPreset.BALANCED), mode)
    }
    fun write(value: KernelOptions) { prefs.edit().putString("kernel", "exo")
        .putBoolean("hw", value.decoderMode != DecoderMode.SOFTWARE).putString("decoder-mode", value.decoderMode.name)
        .putBoolean("focus", value.audioFocus).putString("buffer", value.buffer.name).apply() }
}
data class KernelCapability(val id: String, val title: String, val available: Boolean, val detail: String)
object KernelRegistry {
    fun capabilities(context: Context): List<KernelCapability> =
        listOf(KernelCapability("exo", "Exo / Media3", true, "系统硬件 / 软件解码 · HLS / DASH / 字幕"))
    fun create(context: Context, id: String, options: KernelOptions): dev.yingzhou.app.player.VideoKernel {
        require(id == "exo" || id == "exo-media3") { "当前版本使用 Exo 播放器" }
        return dev.yingzhou.app.player.ExoKernel(context, options)
    }
}
