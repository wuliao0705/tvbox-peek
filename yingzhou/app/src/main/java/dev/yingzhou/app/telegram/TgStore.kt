package dev.yingzhou.app.telegram

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import dev.yingzhou.app.data.getStringSafe

/** 频道收藏：普通偏好存频道元数据（无凭据），按最近添加倒序。 */
class TgChannelStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("tg_channels_v1", Context.MODE_PRIVATE)

    @Synchronized
    fun list(): List<TgChannel> {
        val raw = prefs.getStringSafe(KEY, "[]").orEmpty()
        val arr = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val name = o.optString("username")
            if (!TgLinkParser.isValidUsername(name)) null else TgChannel(
                username = name, title = o.optString("title"),
                description = o.optString("description"), avatar = o.optString("avatar"),
                subscribers = o.optString("subscribers"), addedAt = o.optLong("addedAt"),
            )
        }
    }

    @Synchronized
    fun upsert(channel: TgChannel) {
        val now = if (channel.addedAt > 0) channel.addedAt else System.currentTimeMillis()
        val merged = listOf(channel.copy(addedAt = now)) +
            list().filterNot { it.username.equals(channel.username, true) }
        save(merged.take(MAX))
    }

    @Synchronized
    fun remove(username: String) =
        save(list().filterNot { it.username.equals(username, true) })

    fun contains(username: String): Boolean =
        list().any { it.username.equals(username, true) }

    private fun save(channels: List<TgChannel>) {
        val arr = JSONArray()
        channels.forEach { c ->
            arr.put(JSONObject().put("username", c.username).put("title", c.title)
                .put("description", c.description).put("avatar", c.avatar)
                .put("subscribers", c.subscribers).put("addedAt", c.addedAt))
        }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    private companion object { const val KEY = "channels"; const val MAX = 200 }
}

/**
 * 私有频道账号授权凭据（二期预留）：api_id/api_hash/session 等经
 * AndroidKeyStore AES-256-GCM 加密存 noBackup 目录（与网盘凭据同方案、独立别名），
 * 不回显、不进日志、不随备份导出。一期只保存/清除与状态判断，不收集账号密码明文，
 * 不代登录；真正 MTProto 接入二期再做，届时 session 只在本机加密保存。
 */
class TgAuthStore(context: Context) {
    private val file = File(context.applicationContext.noBackupFilesDir, "telegram/auth.bin")

    @Synchronized
    private fun readAll(): MutableMap<String, String> {
        if (!file.isFile) return mutableMapOf()
        return runCatching {
            val bytes = file.readBytes()
            val iv = bytes.copyOfRange(0, IV_BYTES)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, iv))
            val obj = JSONObject(String(
                cipher.doFinal(bytes.copyOfRange(IV_BYTES, bytes.size)), Charsets.UTF_8))
            obj.keys().asSequence().associateWith { obj.optString(it) }.toMutableMap()
        }.getOrDefault(mutableMapOf())
    }

    @Synchronized
    fun put(values: Map<String, String>) {
        val current = readAll()
        values.forEach { (k, v) -> if (v.isBlank()) current.remove(k) else current[k] = v.trim() }
        file.parentFile?.mkdirs()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val plain = JSONObject(current as Map<*, *>).toString().toByteArray(Charsets.UTF_8)
        val tmp = File(file.parentFile, "auth.tmp")
        tmp.writeBytes(cipher.iv + cipher.doFinal(plain))
        check(tmp.renameTo(file) || run { file.delete(); tmp.renameTo(file) }) { "TG 授权保存失败" }
    }

    /** 只报是否已保存，永不回显值。 */
    fun has(key: String): Boolean = readAll()[key].orEmpty().isNotBlank()
    fun isConfigured(): Boolean = has("api_id") && has("api_hash")
    fun hasBotToken(): Boolean = has("bot_token")
    /** 仅供本机调用 Bot API，禁止回显/落日志/进历史记录。 */
    internal fun secret(key: String): String = readAll()[key].orEmpty()
    fun clear() { file.delete() }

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

    private companion object {
        const val ALIAS = "yingzhou.telegram.v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
