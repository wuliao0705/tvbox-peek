package dev.yingzhou.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * 软件内更新安装：下载安装包到应用缓存 → 校验大小/sha256 →
 * 交系统安装器覆盖安装（同签名才装得上，历史收藏配置保留）。
 * 不跳浏览器；校验不过不安装；无「安装未知应用」权限时先去授权页。
 */
object UpdateInstaller {
    sealed interface Result {
        data class Installing(val file: File) : Result
        data class NeedsPermission(val file: File) : Result
        data class Failed(val message: String) : Result
    }

    private val client: OkHttpClient by lazy {
        dev.yingzhou.app.net.SharedHttp.builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()

    /** 打开本应用的「安装未知应用」授权页。 */
    fun openInstallPermission(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /**
     * 下载并校验后拉起系统安装器。[onProgress] 报已下/总字节（总未知为 -1）。
     * 调用方须先过 UpdateInstallRules.admitDownload 准入。
     */
    suspend fun downloadAndInstall(context: Context, apkUrl: String,
        expectedSha256: String, expectedBytes: Long = 0,
        onProgress: (Long, Long) -> Unit = { _, _ -> }): Result =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val target = File(dir, "yingzhou-update.apk")
            val part = File(dir, "yingzhou-update.apk.part")
            try {
                client.newCall(Request.Builder().url(apkUrl).build()).execute().use { resp ->
                    if (!resp.isSuccessful)
                        return@withContext Result.Failed("下载失败：HTTP ${resp.code}")
                    val body = resp.body
                    val total = body.contentLength()
                    var done = 0L
                    part.outputStream().use { out ->
                        body.byteStream().use { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                out.write(buffer, 0, read)
                                done += read
                                onProgress(done, total)
                            }
                        }
                    }
                }
                val sha = sha256Hex(part)
                val problem = UpdateInstallRules.verifyDownload(
                    part.length(), expectedBytes, sha, expectedSha256)
                if (problem != null) {
                    part.delete()
                    return@withContext Result.Failed(problem)
                }
                if (target.exists()) target.delete()
                if (!part.renameTo(target)) {
                    part.copyTo(target, overwrite = true); part.delete()
                }
                install(context, target)
            } catch (e: Exception) {
                part.delete()
                Result.Failed("下载失败：${e.message?.take(120) ?: e.javaClass.simpleName}")
            }
        }

    /** 对已下载校验过的安装包拉起系统安装器（覆盖安装）。 */
    fun install(context: Context, file: File): Result {
        if (!file.isFile || file.length() <= 0)
            return Result.Failed("安装包不存在，请重新下载")
        if (!canInstall(context)) return Result.NeedsPermission(file)
        return runCatching {
            val uri = FileProvider.getUriForFile(
                context, "${context.packageName}.fileprovider", file)
            context.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_GRANT_READ_URI_PERMISSION))
            Result.Installing(file)
        }.getOrElse { Result.Failed("没能打开系统安装器：${it.javaClass.simpleName}") }
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
