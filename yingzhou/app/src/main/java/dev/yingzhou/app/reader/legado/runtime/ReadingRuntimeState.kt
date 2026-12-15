package dev.yingzhou.app.reader.legado.runtime

import dev.yingzhou.app.reader.legado.account.ReadingAccountStore

/** Production state is owned by the account module; no second preference store or cookie jar. */
object ReadingRuntimeState : RuntimeState {
    override fun get(source: String, key: String) = ReadingAccountStore.get(source, key)
    override fun put(source: String, key: String, value: String) = ReadingAccountStore.put(source, key, value)
    override fun variable(source: String) = ReadingAccountStore.variable(source)
    override fun setVariable(source: String, value: String) = ReadingAccountStore.setVariable(source, value)
    override fun loginInfo(source: String) = ReadingAccountStore.loginInfo(source)
    override fun putLoginInfo(source: String, json: String) = ReadingAccountStore.putLoginInfo(source, json)
    override fun loginHeaders(source: String) = ReadingAccountStore.loginHeaders(source)
    override fun putLoginHeader(source: String, json: String) = ReadingAccountStore.putLoginHeader(source, json)
    override fun cookie(source: String, url: String) = ReadingAccountStore.cookie(source, url)
    override fun setCookie(source: String, url: String, value: String) = ReadingAccountStore.setCookie(source, url, value)
    override fun removeCookie(source: String, url: String) = ReadingAccountStore.removeCookie(source, url)
    override fun headersFor(source: String, url: String) = ReadingAccountStore.headersFor(source, url)
}
