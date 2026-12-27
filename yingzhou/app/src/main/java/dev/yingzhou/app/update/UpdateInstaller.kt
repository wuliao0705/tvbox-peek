package dev.yingzhou.app.update

import android.app.Activity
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

    private fun prefs(context: Context) = context.applicationContext
        .getSharedPreferences("update_install_pending", Context.MODE_PRIVATE)

    /** 已下载校验、等待授权/继续安装的安装包（跨页面与进程重启保留）。 */
    fun pendingFile(context: Context): File? {
        val path = prefs(context).getString("path", null) ?: return null
        return File(path).takeIf { it.isFile && it.length() > 0 }
            ?: run { clearPending(context); null }
    }

    /** 待装包的版本号（0=未知，旧记录/拉闸直链下载）。 */
    fun pendingVersionCode(context: Context): Int =
        prefs(context).getInt("versionCode", 0)

    /** 丢弃待装记录（待装版本已被更新的版本取代时，防装旧包）。 */
    fun discardPending(context: Context) = clearPending(context)

    private fun rememberPending(context: Context, file: File, versionCode: Int) {
        prefs(context).edit().putString("path", file.absolutePath)
            .putInt("versionCode", versionCode)
            .putBoolean("awaitingPermission", true).apply()
    }

    private fun clearPending(context: Context) {
        prefs(context).edit().clear().apply()
    }

    /**
     * 打开本应用的「安装未知应用」授权页。优先直达本应用开关；
     * 个别 ROM 不认 package uri 时依次退到未知来源列表、应用详情。
     * 返回是否真的拉起了页面，调用方据此提示，不假装已跳转。
     */
    fun openInstallPermission(context: Context): Boolean {
        val intents = listOf(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")),
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")),
        )
        return intents.any { intent ->
            runCatching {
                if (context !is Activity)
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent); true
            }.getOrDefault(false)
        }
    }

    /**
     * 从授权页回到前台时调用：只消费一次等待标记。已授权就直接继续
     * 安装已下载的包（不重下）；未授权保留待装包供「继续安装」再跳；
     * 待装版本不高于当前版本（已装完）则清掉，绝不重复安装。
     */
    fun resumePendingInstall(context: Context): Result? {
        val store = prefs(context)
        if (!store.getBoolean("awaitingPermission", false)) return null
        store.edit().putBoolean("awaitingPermission", false).apply()
        val file = pendingFile(context) ?: return null
        val versionCode = store.getInt("versionCode", 0)
        val current = runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
                info.longVersionCode.toInt() else @Suppress("DEPRECATION") info.versionCode
        }.getOrDefault(0)
        if (versionCode in 1..current) { clearPending(context); return null }
        if (!canInstall(context)) return Result.NeedsPermission(file)
        return install(context, file, versionCode)
    }

    /**
     * 下载并校验后拉起系统安装器。[onProgress] 报已下/总字节（总未知为 -1）。
     * 调用方须先过 UpdateInstallRules.admitDownload 准入。
     */
    suspend fun downloadAndInstall(context: Context, apkUrl: String,
        expectedSha256: String, expectedBytes: Long = 0,
        candidateVersionCode: Int = 0,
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
                install(context, target, candidateVersionCode)
            } catch (e: Exception) {
                part.delete()
                Result.Failed("下载失败：${e.message?.take(120) ?: e.javaClass.simpleName}")
            }
        }

    /** 对已下载校验过的安装包拉起系统安装器（覆盖安装）。 */
    fun install(context: Context, file: File,
        candidateVersionCode: Int = 0): Result {
        if (!file.isFile || file.length() <= 0)
            return Result.Failed("安装包不存在，请重新下载")
        if (!canInstall(context)) {
            // 先落盘待装包再让调用方跳授权页：回来自动续装，不重下。
            rememberPending(context, file, candidateVersionCode)
            return Result.NeedsPermission(file)
        }
        clearPending(context)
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
