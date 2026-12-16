package dev.yingzhou.app.player.kernel

import android.content.Context

enum class BufferPreset(val title: String, val minMs: Int, val maxMs: Int, val startMs: Int) {
    QUICK("快速起播", 5000, 15000, 500), BALANCED("均衡", 15000, 50000, 1500),
    STABLE("弱网优先", 30000, 90000, 3000)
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
