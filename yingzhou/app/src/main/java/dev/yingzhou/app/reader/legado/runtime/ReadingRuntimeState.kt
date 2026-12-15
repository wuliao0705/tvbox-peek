package dev.yingzhou.app.reader.legado.runtime

import dev.yingzhou.app.reader.legado.account.ReadingAccountStore
import java.util.concurrent.ConcurrentHashMap

/** Production state is owned by the account module; no second preference store or cookie jar.
 *  A write-through memory cache sits in front of the encrypted disk store: discovery
 *  scripts call source.get/put and cache.get dozens of times per listing, and every
 *  disk transaction re-reads and re-decrypts the whole account file. */
object ReadingRuntimeState : RuntimeState {
    private val cache = ConcurrentHashMap<String, String>()
    private fun key(source: String, name: String) = source.length.toString() + ":" + source + ":" + name

    override fun get(source: String, key: String): String {
        cache[key(source, key)]?.let { return it }
        val value = ReadingAccountStore.get(source, key)
        // Never cache blanks: the login flow writes through the store directly,
        // and a cached empty value would hide a fresh login from discovery.
        if (value.isNotEmpty()) cache[key(source, key)] = value
        return value
    }

    override fun put(source: String, key: String, value: String) {
        ReadingAccountStore.put(source, key, value)
        cache[key(source, key)] = value
    }

    override fun variable(source: String) = get(source, "__variable")
    override fun setVariable(source: String, value: String) = put(source, "__variable", value)
    override fun loginInfo(source: String) = get(source, "__loginInfo").ifBlank { "{}" }
    override fun putLoginInfo(source: String, json: String) {
        ReadingAccountStore.putLoginInfo(source, json)
        cache[key(source, "__loginInfo")] = json.ifBlank { "{}" }
    }
    override fun loginHeaders(source: String) = get(source, "__loginHeader").ifBlank { "{}" }
    override fun putLoginHeader(source: String, json: String) {
        ReadingAccountStore.putLoginHeader(source, json)
        cache[key(source, "__loginHeader")] = json.ifBlank { "{}" }
    }
    override fun cookie(source: String, url: String) = ReadingAccountStore.cookie(source, url)
    override fun setCookie(source: String, url: String, value: String) = ReadingAccountStore.setCookie(source, url, value)
    override fun removeCookie(source: String, url: String) = ReadingAccountStore.removeCookie(source, url)
    override fun headersFor(source: String, url: String) = ReadingAccountStore.headersFor(source, url)
}
