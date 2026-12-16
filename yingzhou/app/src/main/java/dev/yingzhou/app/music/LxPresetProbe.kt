package dev.yingzhou.app.music

import dev.yingzhou.app.plugin.PluginRuntime
import okhttp3.Request
import java.util.concurrent.TimeUnit

// 作者：无聊
// 洛雪预置探活：只下载脚本头部（Range + 限读 256KB）验证链接还活着、
// 下到的是不是洛雪脚本，报脚本名/版本/静态平台。不导入、不执行脚本。
// 候选链接依次试（原始 -> 加速），任一通即报通并注明走的哪条。

object LxPresetProbe {

    data class Result(val alive: Boolean, val message: String)

    /** 阻塞调用，须在 IO 线程跑。 */
    fun probe(preset: LxSourcePresets.Preset): Result {
        var lastError = ""
        for ((index, url) in preset.candidates().withIndex()) {
            val via = if (index == 0) "原始链接" else "加速链接${index}"
            runCatching { fetchHead(url) }
                .onSuccess { head ->
                    val meta = MusicPluginParser.parse(head)
                    if (meta.kind == MusicPluginKind.LX_SCRIPT &&
                        meta.name.isNotBlank()) {
                        val platforms = meta.searchTypes
                            .joinToString("/").ifBlank { "平台运行时识别" }
                        return Result(true,
                            "活着（$via）：${meta.name} ${meta.version} · $platforms")
                    }
                    lastError = "$via 下到的不是洛雪脚本"
                }
                .onFailure { lastError = "$via：${it.message ?: "请求失败"}" }
        }
        return Result(false, "探活失败：$lastError（可稍后再试或换一条预置）")
    }

    private fun fetchHead(url: String): String {
        require(PluginRuntime.isPublicHttpUrl(url)) { "链接不合法" }
        val client = dev.yingzhou.app.net.SharedHttp.builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .followRedirects(true).followSslRedirects(true).build()
        val request = Request.Builder().url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android) Yingzhou")
            .header("Range", "bytes=0-${MAX_HEAD_BYTES - 1}")
            .build()
        client.newCall(request).execute().use { response ->
            require(response.isSuccessful) { "HTTP ${response.code}" }
            val body = response.body ?: return ""
            val bytes = body.byteStream().use { input ->
                val out = java.io.ByteArrayOutputStream()
                val block = ByteArray(16384)
                while (out.size() < MAX_HEAD_BYTES) {
                    val n = input.read(block)
                    if (n < 0) break
                    out.write(block, 0, minOf(n, MAX_HEAD_BYTES - out.size()))
                }
                out.toByteArray()
            }
            return String(bytes, Charsets.UTF_8)
        }
    }

    private const val MAX_HEAD_BYTES = 256 * 1024
}
