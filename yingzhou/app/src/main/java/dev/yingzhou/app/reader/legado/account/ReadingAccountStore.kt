package dev.yingzhou.app.reader.legado.account

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import dev.yingzhou.app.YingzhouApp
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import dev.yingzhou.app.data.getStringSafe

/** Source-scoped private state. Credentials never enter Activity results, exports or logs. */
object ReadingAccountStore {
    private const val ALIAS = "yingzhou.reading.account.v1"
    private val keyGate = Any()
    private val directory get() = File(YingzhouApp.instance.noBackupFilesDir, "reading-accounts-v2")
    private val prefs get() = YingzhouApp.instance.getSharedPreferences("reading-accounts-v1", 0)
    private fun key(): SecretKey = synchronized(keyGate) {
        check(directory.isDirectory || directory.mkdirs() || directory.isDirectory) { "书源账号目录不可写" }
        RandomAccessFile(File(directory, "keystore.lock"), "rw").use { file ->
            file.channel.lock().use {
                val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                (store.getKey(ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
                    init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256).setRandomizedEncryptionRequired(true).build())
                }.generateKey()
            }
        }
    }
    private val disk get() = SourceAccountDisk(directory, ::key,
        { name -> prefs.getStringSafe(name, null)?.let { Base64.decode(it, Base64.NO_WRAP) } },
        { name -> check(prefs.edit().remove(name).commit()) { "旧账号存储迁移清理失败" } })
    private fun <T> read(source: String, block: (JSONObject) -> T): T = try { disk.transaction(source, block = block) }
        catch (_: Exception) { throw IllegalStateException("书源账号存储暂时不可读，请重试") }
    private fun change(source: String, block: (JSONObject) -> Unit) {
        try { disk.transaction(source, update = true, block = block) }
        catch (_: Exception) { throw IllegalStateException("书源账号保存或清理失败，请重试") }
    }
    private fun value(root: JSONObject, name: String) = root.optJSONObject("values")?.optString(name).orEmpty()
    private fun values(root: JSONObject) = root.optJSONObject("values") ?: JSONObject().also { root.put("values", it) }
    fun get(sourceId: String, name: String): String = read(sourceId) { value(it, name) }
    fun put(sourceId: String, name: String, value: String) {
        require(name.length <= 512 && value.length <= 700_000)
        change(sourceId) { values(it).put(name, value) }
    }
    fun variable(sourceId: String) = get(sourceId, "__variable")
    fun setVariable(sourceId: String, value: String) = put(sourceId, "__variable", value)
    fun loginInfo(sourceId: String) = get(sourceId, "__loginInfo").ifBlank { "{}" }
    fun hasLoginInfo(sourceId: String): Boolean = read(sourceId) { SourceLoginInfo.hasSaved(value(it, "__loginInfo")) }
    fun putLoginInfo(sourceId: String, json: String) { val normalized = json.ifBlank { "{}" }; JSONObject(normalized); put(sourceId, "__loginInfo", normalized) }
    fun clearLoginInfo(sourceId: String) = change(sourceId) { SourceLoginInfo.clear(it) }
    /** Merge only user edits under the same file lock; a stale UI must not overwrite JS updates. */
    fun updateLoginInfo(sourceId: String, edits: Map<String, String>, defaults: Map<String, String> = emptyMap()): String {
        require(defaults.size <= 200 && defaults.all { (k, v) -> k.length <= 512 && v.length <= 700_000 })
        require(edits.size <= 200 && edits.all { (k, v) -> k.length <= 512 && v.length <= 700_000 })
        var result = "{}"
        change(sourceId) { root ->
            val saved = JSONObject(value(root, "__loginInfo").ifBlank { "{}" })
            defaults.forEach { (k, v) -> if (!saved.has(k)) saved.put(k, v) }
            edits.forEach { (k, v) -> saved.put(k, v) }
            result = saved.toString()
            require(result.length <= 700_000)
            values(root).put("__loginInfo", result)
        }
        return result
    }
    fun loginHeaders(sourceId: String) = get(sourceId, "__loginHeader").ifBlank { "{}" }
    fun putLoginHeader(sourceId: String, json: String) {
        val normalized = json.ifBlank { "{}" }
        val headers = JSONObject(normalized)
        require(normalized.length <= 160_000)
        change(sourceId) { root ->
            val origin = value(root, "__headerOrigin").toHttpUrlOrNull()
            if (origin != null) headers.keys().forEach { name ->
                if (name.equals("Cookie", true)) SourceCookiePolicy.set(root, origin, headers.optString(name), restrictToOrigin = true)
            }
            values(root).put("__loginHeader", normalized)
        }
    }
    fun register(sourceId: String, url: String) {
        val origin = url.toHttpUrlOrNull()?.let(SourceCookiePolicy::origin) ?: return
        read(sourceId) { value(it, "__headerOrigin") }.let { if (it == origin) return }
        change(sourceId) { root ->
            val state = values(root)
            if (state.optString("__headerOrigin").isNotBlank() && state.optString("__headerOrigin") != origin) state.remove("__loginHeader")
            state.put("__headerOrigin", origin)
        }
    }
    fun cookie(sourceId: String, url: String): String {
        val target = url.toHttpUrlOrNull() ?: return ""
        return read(sourceId) { SourceCookiePolicy.header(it, target) }
    }
    fun setCookie(sourceId: String, url: String, value: String) {
        val target = url.toHttpUrlOrNull() ?: return
        change(sourceId) { SourceCookiePolicy.set(it, target, value) }
    }
    fun removeCookie(sourceId: String, url: String) {
        val target = url.toHttpUrlOrNull() ?: return
        change(sourceId) { SourceCookiePolicy.remove(it, target) }
    }
    /** Only the isolated login process uses these Set-Cookie values. They never cross IPC. */
    internal fun webViewCookies(sourceId: String, url: String): List<Pair<String, String>> {
        val target = url.toHttpUrlOrNull() ?: return emptyList()
        return read(sourceId) { SourceCookiePolicy.importCookies(it, target) }
    }
    internal fun saveWebViewCookies(sourceId: String, snapshots: Map<String, String>) {
        require(snapshots.size <= 384 && snapshots.values.sumOf { it.length.toLong() } <= 8_000_000)
        // A root probe is evidence that a cookie works at /. Apply it before deeper paths.
        // Otherwise an old /login snapshot can mask a newly root-scoped cookie of the same name.
        val ordered = snapshots.entries.mapNotNull { entry -> entry.key.toHttpUrlOrNull()?.let { it to entry.value } }
            .sortedBy { it.first.encodedPath.length }
        require(ordered.any { it.second.isNotBlank() })
        change(sourceId) { root ->
            ordered.forEach { (url, cookie) -> SourceCookiePolicy.webViewSnapshot(root, url, cookie) }
            check(SourceCookiePolicy.hasCookies(root))
        }
    }
    fun headersFor(sourceId: String, url: String): Map<String, String> {
        val target = url.toHttpUrlOrNull() ?: return emptyMap()
        return read(sourceId) { root -> buildMap {
            if (SourceCookiePolicy.origin(target) == value(root, "__headerOrigin")) {
                val headers = JSONObject(value(root, "__loginHeader").ifBlank { "{}" })
                headers.keys().forEach { name ->
                    val v = headers.optString(name)
                    if (name.matches(Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")) && name.lowercase() !in setOf("host", "content-length", "cookie", "set-cookie", "connection", "transfer-encoding") && '\r' !in v && '\n' !in v) put(name, v)
                }
            }
            SourceCookiePolicy.header(root, target).takeIf(String::isNotBlank)?.let { put("Cookie", it) }
        } }
    }
    internal fun loginSnapshot(sourceId: String, includeValues: Boolean): Pair<Boolean, JSONObject> = read(sourceId) { root ->
        val fields = if (includeValues) JSONObject(value(root, "__loginInfo").ifBlank { "{}" }) else JSONObject()
        hasSession(root) to fields
    }
    fun hasSession(sourceId: String): Boolean = read(sourceId) { hasSession(it) }
    private fun hasSession(root: JSONObject): Boolean =
        SourceCookiePolicy.hasCookies(root) || JSONObject(value(root, "__loginHeader").ifBlank { "{}" }).length() > 0
    /**
     * Clears only this store (cookies, login info, login header). It cannot reach the
     * Alice exclusive window's own WebView profile in the :alice_reading process, so
     * for AliceSite.SOURCE the site stays logged in and the next check re-syncs the
     * token; use AliceSite.clearSiteSession() there, which clears both.
     */
    fun clearSession(sourceId: String) = change(sourceId) { root ->
        root.remove("cookies")
        root.optJSONObject("values")?.apply { remove("__loginInfo"); remove("__loginHeader") }
    }
    /** Kept as an explicit cross-process refresh hook; all reads already reload the locked file. */
    fun invalidate(sourceId: String) { require(sourceId.isNotBlank()) }
}
