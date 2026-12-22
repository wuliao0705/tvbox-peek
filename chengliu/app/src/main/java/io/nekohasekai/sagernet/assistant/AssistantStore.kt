package io.nekohasekai.sagernet.assistant

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import io.nekohasekai.sagernet.SagerNet
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 澄流助手通道的本地状态存储。
 *
 * - 普通状态（serverUrl/deviceId/cursor/开关/nodeId↔profileId 映射/已见 msgId）
 *   存 SharedPreferences（文件 chengliu_assistant）。
 * - device token 只以 AndroidKeyStore AES-256-GCM 密文落盘，明文不落盘、不打日志。
 * - [encryptToBase64]/[decryptFromBase64] 用同一把 Keystore 密钥，给自导入节点同步
 *   （POST /app/nodes/sync 的 configEnc）做设备端加密：服务端只存密文，助手读不到明文。
 *
 * KeyGenParameterSpec 需要 API 23+；更低版本直接抛错，宁可配对失败也不明文存 token。
 */
object AssistantStore {

    /** 助手后端默认地址（0.4.0 起内置正式域名，设置页仍可改）。 */
    const val DEFAULT_SERVER_URL = "https://chengliu.hxh053010.ccwu.cc"

    private const val PREFS_NAME = "chengliu_assistant"
    private const val KEY_ALIAS = "chengliu_assistant_master"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val GCM_IV_BYTES = 12
    private const val MAX_SEEN_MSG_IDS = 500

    private const val K_SERVER_URL = "server_url"
    private const val K_DEVICE_ID = "device_id"
    private const val K_TOKEN_ENC = "device_token_enc"
    private const val K_PAIRED = "paired"
    private const val K_CURSOR = "cursor"
    private const val K_SYNC_USER_NODES = "sync_user_nodes"
    private const val K_AUTO_REPAIR = "auto_repair"
    private const val K_PINNED = "pinned"
    private const val K_NODE_PROFILE_MAP = "node_profile_map"
    private const val K_SEEN_MSG_IDS = "seen_msg_ids"

    @Volatile
    private var appContext: Context? = null

    /** 可选显式初始化；不调用时回退到 SagerNet.application。 */
    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private fun context(): Context = appContext ?: SagerNet.application

    private val prefs: SharedPreferences
        get() = context().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // ------------------------------------------------------------------ 基础状态

    /**
     * 助手后端地址，设置页可改。未设置时用内置默认 [DEFAULT_SERVER_URL]；
     * 旧版本存下的占位地址（example.invalid）或空值视为未设置，自动回退默认，
     * 避免升级后还连着占位域名导致配对/连接一直失败。
     */
    var serverUrl: String
        get() {
            val stored = prefs.getString(K_SERVER_URL, null)?.trim()?.trimEnd('/')
            return if (stored.isNullOrEmpty() || stored.contains("example.invalid")) {
                DEFAULT_SERVER_URL
            } else {
                stored
            }
        }
        set(value) {
            prefs.edit().putString(K_SERVER_URL, value.trim().trimEnd('/')).apply()
        }

    var deviceId: String?
        get() = prefs.getString(K_DEVICE_ID, null)
        private set(value) {
            prefs.edit().apply {
                if (value == null) remove(K_DEVICE_ID) else putString(K_DEVICE_ID, value)
            }.apply()
        }

    /** 已确认的最大下行 seq，连接时以 ?cursor= 带给服务端补发。 */
    var cursor: Long
        get() = prefs.getLong(K_CURSOR, 0L)
        set(value) {
            prefs.edit().putLong(K_CURSOR, value).apply()
        }

    /** 是否已配对（deviceId 与 token 都在才算）。 */
    val paired: Boolean
        get() = prefs.getBoolean(K_PAIRED, false) &&
            deviceId != null &&
            prefs.contains(K_TOKEN_ENC)

    /** 是否允许把用户自导入节点（密文）同步给助手。默认关，须用户在设置页开启。 */
    var syncUserNodes: Boolean
        get() = prefs.getBoolean(K_SYNC_USER_NODES, false)
        set(value) = prefs.edit().putBoolean(K_SYNC_USER_NODES, value).apply()

    /** 当前节点死了是否自动切到同网络最佳节点。默认开（App 内可改）。 */
    var autoRepair: Boolean
        get() = prefs.getBoolean(K_AUTO_REPAIR, true)
        set(value) = prefs.edit().putBoolean(K_AUTO_REPAIR, value).apply()

    /** 钉住当前节点：开启后永不自动切换（注册登录防风控）。默认关。 */
    var pinned: Boolean
        get() = prefs.getBoolean(K_PINNED, false)
        set(value) = prefs.edit().putBoolean(K_PINNED, value).apply()

    // ------------------------------------------------------------------ 配对与 token

    /** 配对成功后保存 deviceId + token（token 加密落盘），并重置游标与去重表。 */
    @Synchronized
    fun savePairing(deviceId: String, deviceToken: String) {
        val tokenEnc = encryptToBase64(deviceToken)
        prefs.edit()
            .putString(K_DEVICE_ID, deviceId)
            .putString(K_TOKEN_ENC, tokenEnc)
            .putBoolean(K_PAIRED, true)
            .putLong(K_CURSOR, 0L)
            .remove(K_SEEN_MSG_IDS)
            .apply()
    }

    /** token 轮换时只换 token，不动 deviceId/游标/去重表（避免重放已执行指令）。 */
    @Synchronized
    fun saveToken(deviceToken: String) {
        prefs.edit().putString(K_TOKEN_ENC, encryptToBase64(deviceToken)).apply()
    }

    /** 解密取出 device token；未配对或解密失败返回 null。明文只在内存中短暂存在。 */
    fun deviceToken(): String? {
        val enc = prefs.getString(K_TOKEN_ENC, null) ?: return null
        return try {
            decryptFromBase64(enc)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * 本地撤销助手权限：清 token/配对/游标/去重表。
     * serverUrl、开关、nodeId↔profileId 映射保留（节点还在 App 里；重新配对后
     * 服务端是新设备注册表，旧 nodeId 可能失效，由 CommandDispatcher 自行清理）。
     */
    @Synchronized
    fun revoke() {
        prefs.edit()
            .remove(K_TOKEN_ENC)
            .remove(K_DEVICE_ID)
            .putBoolean(K_PAIRED, false)
            .putLong(K_CURSOR, 0L)
            .remove(K_SEEN_MSG_IDS)
            .apply()
    }

    // ------------------------------------------------------------------ nodeId ↔ profileId 映射

    /** 服务端 nodeId -> 本地 ProxyEntity id。 */
    @Synchronized
    fun nodeProfileMap(): Map<String, Long> {
        val raw = prefs.getString(K_NODE_PROFILE_MAP, null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val result = LinkedHashMap<String, Long>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                result[key] = obj.optLong(key)
            }
            result
        } catch (e: Exception) {
            emptyMap()
        }
    }

    @Synchronized
    fun putNodeProfile(nodeId: String, profileId: Long) {
        val map = nodeProfileMap().toMutableMap()
        map[nodeId] = profileId
        saveNodeProfileMap(map)
    }

    @Synchronized
    fun removeNodeProfile(nodeId: String) {
        val map = nodeProfileMap().toMutableMap()
        if (map.remove(nodeId) != null) saveNodeProfileMap(map)
    }

    fun profileIdFor(nodeId: String): Long? = nodeProfileMap()[nodeId]

    fun nodeIdForProfile(profileId: Long): String? =
        nodeProfileMap().entries.firstOrNull { it.value == profileId }?.key

    // ---- 与其他施工线（NodeProbe/UserNodeSync）约定的别名 ----

    /** [deviceToken] 的别名。 */
    val token: String?
        get() = deviceToken()

    /** [nodeIdForProfile] 的别名。 */
    fun nodeIdOf(profileId: Long): String? = nodeIdForProfile(profileId)

    /** [putNodeProfile] 的别名。 */
    fun mapNode(nodeId: String, profileId: Long) = putNodeProfile(nodeId, profileId)

    @Synchronized
    fun setNodeProfileMap(map: Map<String, Long>) = saveNodeProfileMap(map)

    private fun saveNodeProfileMap(map: Map<String, Long>) {
        val obj = JSONObject()
        for ((nodeId, profileId) in map) obj.put(nodeId, profileId)
        prefs.edit().putString(K_NODE_PROFILE_MAP, obj.toString()).apply()
    }

    // ------------------------------------------------------------------ 下行去重

    @Synchronized
    fun isSeen(msgId: String): Boolean = seenMsgIds().contains(msgId)

    /** 标记已处理；只保留最近 [MAX_SEEN_MSG_IDS] 个，防 ack 丢失重发时重复执行。 */
    @Synchronized
    fun markSeen(msgId: String) {
        val seen = seenMsgIds()
        if (seen.contains(msgId)) return
        seen.add(msgId)
        while (seen.size > MAX_SEEN_MSG_IDS) seen.removeAt(0)
        val arr = JSONArray()
        for (id in seen) arr.put(id)
        prefs.edit().putString(K_SEEN_MSG_IDS, arr.toString()).apply()
    }

    private fun seenMsgIds(): MutableList<String> {
        val raw = prefs.getString(K_SEEN_MSG_IDS, null) ?: return mutableListOf()
        return try {
            val arr = JSONArray(raw)
            MutableList(arr.length()) { arr.optString(it) }
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    // ------------------------------------------------------------------ Keystore 加密

    /**
     * AES-256-GCM 加密，输出 Base64(iv || ciphertext)。每次随机 IV。
     * 用于 device token 落盘与自导入节点 configEnc 同步加密。
     */
    fun encryptToBase64(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, masterKey())
        val iv = cipher.iv
        val cipherText = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + cipherText.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(cipherText, 0, combined, iv.size, cipherText.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    /** [encryptToBase64] 的逆操作。 */
    fun decryptFromBase64(data: String): String {
        val combined = Base64.decode(data, Base64.NO_WRAP)
        require(combined.size > GCM_IV_BYTES) { "ciphertext too short" }
        val iv = combined.copyOfRange(0, GCM_IV_BYTES)
        val cipherText = combined.copyOfRange(GCM_IV_BYTES, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, masterKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(cipher.doFinal(cipherText), Charsets.UTF_8)
    }

    private fun masterKey(): SecretKey {
        check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            "assistant channel requires Android 6.0+ (API 23) for Keystore AES-GCM"
        }
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let {
            return it.secretKey
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }
}
