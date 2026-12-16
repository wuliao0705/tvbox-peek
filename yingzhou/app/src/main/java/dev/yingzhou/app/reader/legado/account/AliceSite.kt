package dev.yingzhou.app.reader.legado.account

import android.app.Application
import android.os.Build
import android.webkit.WebView
import dev.yingzhou.app.data.PlayerData
import dev.yingzhou.app.data.YingzhouException
import dev.yingzhou.app.reader.ReadingChapterIdentity
import dev.yingzhou.app.reader.TextPagination
import java.net.URI
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/** Isolated Alice site session; only visible article prose returns to the reader. */
internal object AliceSite {
    const val SOURCE = "legado:2d49238245bd1cd82ecfe529998fb88d9dac7e5f8cd04299b19a6823510dd456"
    const val HOME = "https://alicesw6.homes"
    const val LOGIN = "$HOME/login"
    const val MAX_CHARS = 100_000
    private val number = Regex("[0-9]{1,20}")
    private val hosts = setOf("alicesw6.homes", "www.alicesw.com")
    var prepared = false
        private set

    fun isProcess(app: Application) = Build.VERSION.SDK_INT >= 28 &&
        Application.getProcessName() == app.packageName + ":alice_reading"

    fun prepare() {
        if (Build.VERSION.SDK_INT >= 28) prepared = runCatching {
            WebView.setDataDirectorySuffix("alice_reading_v1")
        }.isSuccess
    }

    fun isSite(link: String?): Boolean = runCatching {
        val u = URI(link ?: return false)
        u.scheme.equals("https", true) && u.host?.lowercase() in hosts && u.rawUserInfo == null &&
            u.port in setOf(-1, 443) && u.rawAuthority.lowercase() in setOf(
                "alicesw6.homes", "alicesw6.homes:443", "www.alicesw.com", "www.alicesw.com:443")
    }.getOrDefault(false)

    fun url(chapter: String): String? = chapter.takeIf(number::matches)?.let { "$HOME/read/$it" }

    fun matches(link: String?, chapter: String): Boolean = number.matches(chapter) && isSite(link) &&
        runCatching { URI(link!!).rawPath == "/read/$chapter" }.getOrDefault(false)

    fun available(definition: JSONObject) = definition.optString("bookSourceUrl").trim() == HOME &&
        definition.optString("jsLib").contains("function AliceAuth(") &&
        definition.optString("loginUrl").contains("AliceAuth(")

    fun body(text: String?): PlayerData? {
        val visible = text?.trim()?.takeIf { it.length in 1..MAX_CHARS && TextPagination.hasVisibleText(it) } ?: return null
        return PlayerData(url = "novel://" + JSONObject().put("content", visible), contentType = "novel")
    }

    class Open(val chapter: String, val id: String = UUID.randomUUID().toString(), val check: Boolean = false,
               val clear: Boolean = false) {
        val answer = CompletableDeferred<SiteResult?>()
    }
    data class SiteResult(
        val text: String = "", val state: String = "unknown", val pageUrl: String = "",
        val accessToken: String = "", val refreshToken: String = "")
    private val pendingValue = java.util.concurrent.atomic.AtomicReference<Open?>(null)
    private val pendingFlow = MutableStateFlow<Open?>(null)
    val pending = pendingFlow.asStateFlow()

    /**
     * Activity result must correspond to the active request and exact chapter, and the
     * reporting page must be on the Alice origin. Tokens are origin-scoped localStorage
     * values, so check mode accepts any path on the whitelisted origin (the user may
     * confirm from the home page, profile, etc.); reading mode additionally pins the
     * exact /read/<chapter> route. Anything else completes with null, which [await]
     * surfaces as a closed window, and neither stores tokens nor clears the session.
     */
    fun finish(id: String, chapter: String, text: String?, state: String?, pageUrl: String?, access: String?, refresh: String?): Boolean {
        val request = pendingValue.get() ?: return false
        if (id != request.id || chapter != request.chapter) return false
        val safeState = state?.takeIf { it in setOf("member", "guest") } ?: "unknown"
        val canonical = isSite(pageUrl) &&
            (request.check || runCatching { URI(pageUrl!!).rawPath == "/read/$chapter" }.getOrDefault(false))
        if (!canonical) return request.answer.complete(null)
        if (request.check && safeState == "member" && (access.isNullOrBlank() || access.length > 8192 || access.any { it.isWhitespace() }))
            return request.answer.complete(null)
        // The site itself reports guest, so the exclusive window is already logged out;
        // this only drops the account-store copy. Clearing the store from the UI while
        // the window is still member needs clearSiteSession() instead (see below).
        if (request.check && safeState == "guest") ReadingAccountStore.clearSession(SOURCE)
        val member = request.check && safeState == "member"
        val safeRefresh = if (member) refresh?.takeIf { it.length <= 8192 && it.none(Char::isWhitespace) }.orEmpty() else ""
        return request.answer.complete(SiteResult(text.orEmpty(), safeState, pageUrl.orEmpty(),
            if (member) access.orEmpty() else "", safeRefresh))
    }

    fun cancel(id: String): Boolean {
        val request = pendingValue.get() ?: return false
        if (id != request.id) return false
        return request.answer.complete(null)
    }

    private suspend fun await(request: Open): SiteResult {
        if (!pendingValue.compareAndSet(null, request)) throw YingzhouException("请先关闭已打开的爱丽丝站内窗口")
        pendingFlow.value = request
        return try { request.answer.await() ?: throw YingzhouException("已关闭爱丽丝站内窗口") }
        finally { if (pendingValue.compareAndSet(request, null)) pendingFlow.value = null }
    }

    suspend fun visitLogin(): SiteResult = await(Open("", check = true)).also { response ->
        if (response.state == "member") {
            val values = JSONObject().put("access_token", response.accessToken)
            if (response.refreshToken.isNotBlank()) values.put("refresh_token", response.refreshToken)
            // Register the site origin first: headersFor() only applies the saved
            // login header to requests on the registered origin, so without this
            // the persisted Bearer token never reaches the chapter API.
            ReadingAccountStore.register(SOURCE, HOME)
            ReadingAccountStore.putLoginInfo(SOURCE, values.toString())
            ReadingAccountStore.putLoginHeader(SOURCE, JSONObject().put("Authorization", "Bearer ${response.accessToken}").toString())
            check(ReadingAccountStore.headersFor(SOURCE, "$HOME/api/v1/chapters/1")
                .any { it.key.equals("Authorization", true) }) { "爱丽丝登录态保存后未生效，请重新登录" }
        }
    }

    /**
     * Log out of the exclusive window as well as the account store. The window runs in
     * the :alice_reading process with its own WebView profile (alice_reading_v1), so
     * ReadingAccountStore.clearSession() alone cannot reach its cookies/localStorage;
     * deleting that profile's files from this process would race the other process.
     * Instead this opens the window in clear mode: AliceReadingActivity wipes its own
     * cookies and web storage, then the normal check flow reports guest and [finish]
     * clears the store. Callers that offer "clear session" for this source must call
     * this (it needs a visible window); plain clearSession() leaves the site logged in
     * and the next check would silently re-sync the token.
     */
    suspend fun clearSiteSession(): SiteResult = await(Open("", check = true, clear = true))

    suspend fun open(book: String, token: String): PlayerData {
        val chapter = ReadingChapterIdentity.aliceChapterNumber(book, token)
            ?: throw YingzhouException("爱丽丝章节编号与官网阅读地址不匹配")
        val response = await(Open(chapter))
        if (!ReadingChapterIdentity.validSiteChapter(book, token, chapter, response.pageUrl) || body(response.text) == null)
            throw YingzhouException("爱丽丝正文未通过章节校验，请重试")
        return body(response.text) ?: throw YingzhouException("爱丽丝正文为空，请重试")
    }
}
