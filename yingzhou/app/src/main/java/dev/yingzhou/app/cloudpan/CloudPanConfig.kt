package dev.yingzhou.app.cloudpan

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 网盘一键配置：粘贴一段 JSON（兼容 TVBox/CatVod 生态键名）或逐项填写。
 * 凭据经 AndroidKeyStore AES-256-GCM 加密存本机 noBackup 目录
 * （与阅读账号 ReadingAccountStore 同方案），不进日志、不随订阅导出。
 */
object CloudPanConfigImport {

    data class Result(
        /** 标准键名 -> 值。 */
        val values: Map<String, String>,
        /** 识别到但无法归类的键（提示用户检查）。 */
        val unknownKeys: List<String>,
    )

    /**
     * 解析一键配置文本。支持：
     * - JSON 对象：{"aliyun_refresh_token":"...","quark_cookie":"...","alist_server":"http://...","alist_token":"..."}
     * - JSON 嵌套一层：{"cloudpan": {...}} / {"pan": {...}}
     * - 键值行：aliyun_refresh_token=xxx（每行一个，# 开头为注释）
     * 解析失败返回空 values 与空 unknownKeys，调用方给明确提示。
     */
    fun parse(text: String): Result {
        val raw = text.trim()
        if (raw.isEmpty()) return Result(emptyMap(), emptyList())
        val pairs = linkedMapOf<String, String>()
        if (raw.startsWith("{")) {
            val root = runCatching { JSONObject(raw) }.getOrNull()
                ?: return Result(emptyMap(), emptyList())
            collect(root, pairs)
        } else {
            raw.lineSequence().forEach { line ->
                val trimmed = line.trim()
                if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEach
                val idx = trimmed.indexOfFirst { it == '=' || it == ':' }
                if (idx > 0) pairs[trimmed.substring(0, idx).trim()] =
                    trimmed.substring(idx + 1).trim().trim('"', '\'', ',')
            }
        }
        val values = linkedMapOf<String, String>()
        val unknown = mutableListOf<String>()
        pairs.forEach { (key, value) ->
            if (value.isBlank()) return@forEach
            val canonical = CloudPanProvider.canonicalCredentialKey(key)
            if (CloudPanProvider.credentialKeyToProvider.containsKey(key.lowercase()) ||
                CloudPanProvider.credentialKeyToProvider.containsKey(canonical)
            ) values[canonical] = value.trim() else unknown += key
        }
        return Result(values, unknown)
    }

    private fun collect(obj: JSONObject, out: MutableMap<String, String>) {
        obj.keys().forEach { key ->
            val value = obj.opt(key)
            when (value) {
                is JSONObject -> collect(value, out)
                is String -> out[key] = value
                is Number, is Boolean -> out[key] = value.toString()
            }
        }
    }

    /** 导出为一键配置 JSON（仅用户主动导出时调用；含凭据，须提醒妥善保管）。 */
    fun exportJson(values: Map<String, String>): String =
        JSONObject(values as Map<*, *>).toString(2)
}

class CloudPanStore(context: Context) {

    private val file = File(context.applicationContext.noBackupFilesDir, "cloudpan/credentials.bin")

    @Synchronized
    private fun readAll(): MutableMap<String, String> {
        if (!file.isFile) return mutableMapOf()
        return runCatching {
            val bytes = file.readBytes()
            val iv = bytes.copyOfRange(0, IV_BYTES)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, iv))
            val plain = cipher.doFinal(bytes.copyOfRange(IV_BYTES, bytes.size))
            val obj = JSONObject(String(plain, Charsets.UTF_8))
            obj.keys().asSequence().associateWith { obj.optString(it) }.toMutableMap()
        }.getOrDefault(mutableMapOf())
    }

    @Synchronized
    private fun writeAll(values: Map<String, String>) {
        // 写失败绝不闪退：密钥失效时删旧 alias 重建重试一次，仍失败静默
        // （读路径本就兜底为空，表现为未登录而非崩溃死循环）。
        runCatching { writeAllOnce(values) }.recoverCatching {
            runCatching {
                KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(ALIAS)
            }
            writeAllOnce(values)
        }
    }

    private fun writeAllOnce(values: Map<String, String>) {
        file.parentFile?.mkdirs()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val plain = JSONObject(values as Map<*, *>).toString().toByteArray(Charsets.UTF_8)
        val tmp = File(file.parentFile, "credentials.tmp")
        tmp.writeBytes(cipher.iv + cipher.doFinal(plain))
        check(tmp.renameTo(file) || run { file.delete(); tmp.renameTo(file) }) { "网盘凭据保存失败" }
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).setRandomizedEncryptionRequired(true).build())
        }.generateKey()
    }

    fun get(key: String): String = readAll()[key].orEmpty()

    // 完整读-改-写持同一把锁（readAll/writeAll 的 synchronized 可重入），
    // 并发 putAll/clear 不再从同一旧值出发互相覆盖。
    @Synchronized
    fun putAll(values: Map<String, String>) {
        val current = readAll()
        values.forEach { (k, v) -> if (v.isBlank()) current.remove(k) else current[k] = v.trim() }
        writeAll(current)
    }

    @Synchronized
    fun clearProvider(provider: CloudPanProvider) {
        val current = readAll()
        provider.credentialKeys.forEach { current.remove(it) }
        writeAll(current)
    }

    @Synchronized
    fun clearAll() { file.delete() }

    private companion object {
        const val ALIAS = "yingzhou.cloudpan.v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }

    /** 该供应商是否已配置齐全（全部凭据字段非空；WebDAV 密码可空）。 */
    fun isConfigured(provider: CloudPanProvider): Boolean {
        if (provider.credentialKeys.isEmpty()) return false
        return provider.credentialKeys.all { key ->
            key == "webdav_password" || get(key).isNotBlank()
        }
    }

    fun configuredProviders(): List<CloudPanProvider> {
        // 一次解密快照判定全部供应商，不再逐键反复读盘解密。
        val all = readAll()
        return CloudPanProvider.entries.filter { provider ->
            provider != CloudPanProvider.UNKNOWN && provider.credentialKeys.isNotEmpty() &&
                provider.credentialKeys.all { it == "webdav_password" || !all[it].isNullOrBlank() } }
    }

    /** 已保存的全部凭据（导出/回填表单用）。 */
    fun allValues(): Map<String, String> {
        val all = readAll()
        return CloudPanProvider.entries.flatMap { it.credentialKeys }
            .distinct().mapNotNull { key -> all[key]?.takeIf { it.isNotBlank() }?.let { key to it } }
            .toMap()
    }
}
