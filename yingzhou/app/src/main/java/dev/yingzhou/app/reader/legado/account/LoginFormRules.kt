package dev.yingzhou.app.reader.legado.account

import dev.yingzhou.app.reader.LegadoLoadRules
import dev.yingzhou.app.reader.LoadFailureKind
import org.json.JSONArray
import org.json.JSONObject

/**
 * 登录五形态分类与失效判定（纯规则，只看书源定义的结构信号，不读/不存任何凭据值）：
 * 网页登录 / 表单登录 / token / localStorage / Cookie。
 * 登录态持久化仍由 ReadingAccountStore 加密落盘；本规则只决定入口展示与重登提示。
 */
enum class LoginFormKind { WEB, FORM, TOKEN, LOCAL_STORAGE, COOKIE }

data class LoginProfile(
    val forms: Set<LoginFormKind>,
    val primary: LoginFormKind?,
    val hasLoginCheck: Boolean,
) {
    val hasLogin: Boolean get() = forms.isNotEmpty() || hasLoginCheck
    val label: String get() = when (primary) {
        LoginFormKind.WEB -> "网页登录"
        LoginFormKind.FORM -> "账号表单登录"
        LoginFormKind.TOKEN -> "Token 登录"
        LoginFormKind.LOCAL_STORAGE -> "网页登录（本地存储）"
        LoginFormKind.COOKIE -> "Cookie 登录"
        null -> if (hasLoginCheck) "登录校验" else "未声明登录"
    }
}

object LoginFormRules {
    /**
     * 从书源定义字段分类。loginUi 可能是 JSON 数组字符串或 JS；
     * 解析失败时退回文本信号，不抛错（坏规则也要给诊断而不是崩）。
     */
    fun classify(
        loginUrl: String,
        loginUi: String,
        header: String = "",
        jsLib: String = "",
        enabledCookieJar: Boolean = false,
        loginCheckJs: String = "",
    ): LoginProfile {
        val forms = linkedSetOf<LoginFormKind>()
        val url = loginUrl.trim()
        val ui = loginUi.trim()
        val script = (url + "\n" + ui + "\n" + jsLib).lowercase()

        if (url.startsWith("http://", true) || url.startsWith("https://", true)) forms += LoginFormKind.WEB

        val uiItems = parseLoginUi(ui)
        val uiTypes = uiItems.map { it.second.lowercase() }
        val uiNames = uiItems.map { it.first.lowercase() }
        if (uiTypes.any { it in setOf("text", "password", "button", "select", "toggle") }) forms += LoginFormKind.FORM
        if (ui.isNotBlank() && uiItems.isEmpty() && !ui.startsWith("[")) {
            // loginUi 是 JS 脚本形态（动态生成表单），仍算表单入口。
            forms += LoginFormKind.FORM
        }

        val tokenSignal = uiNames.any { name ->
            listOf("token", "apikey", "api_key", "accesskey", "密钥", "令牌").any { it in name }
        } || listOf("putloginheader", "authorization", "x-token", "accesstoken", "access_token")
            .any { it in script } || header.lowercase().let {
            "authorization" in it || "token" in it
        }
        if (tokenSignal) forms += LoginFormKind.TOKEN

        if (listOf("localstorage", "showbrowser", "startbrowserawait", "sessionstorage")
            .any { it in script }) forms += LoginFormKind.LOCAL_STORAGE

        if (enabledCookieJar || "cookie" in header.lowercase() ||
            listOf("getcookie", "setcookie", "cookie.remove", "cookie.set").any { it in script } ||
            loginCheckJs.isNotBlank()) forms += LoginFormKind.COOKIE

        val primary = when {
            LoginFormKind.FORM in forms && LoginFormKind.WEB in forms -> LoginFormKind.FORM
            forms.isNotEmpty() -> forms.first()
            else -> null
        }
        return LoginProfile(forms, primary, loginCheckJs.isNotBlank())
    }

    fun classify(definition: JSONObject): LoginProfile = classify(
        loginUrl = definition.optString("loginUrl"),
        loginUi = definition.optString("loginUi"),
        header = definition.optString("header"),
        jsLib = definition.optString("jsLib"),
        enabledCookieJar = definition.optBoolean("enabledCookieJar", false),
        loginCheckJs = definition.optString("loginCheckJs"),
    )

    /** loginUi JSON 数组 -> (name, type) 列表；非 JSON 返回空。 */
    fun parseLoginUi(raw: String): List<Pair<String, String>> {
        val text = raw.trim()
        if (!text.startsWith("[")) return emptyList()
        return try {
            val array = JSONArray(text)
            (0 until array.length()).mapNotNull { i ->
                val item = array.optJSONObject(i) ?: return@mapNotNull null
                item.optString("name") to item.optString("type")
            }
        } catch (_: Exception) { emptyList() }
    }

    /** 登录态是否疑似失效（401/未登录文案/token 过期）；普通 403 反爬不误判。 */
    fun authExpired(message: String?, httpCode: Int = 0): Boolean =
        LegadoLoadRules.classify(message, httpCode) == LoadFailureKind.AUTH

    /** 失效时的重登建议，按形态给具体入口说明。 */
    fun reloginAdvice(profile: LoginProfile): String = when {
        !profile.hasLogin -> "此书源未声明登录入口，可换书源或稍后再试"
        LoginFormKind.TOKEN in profile.forms -> "Token 可能已过期，在书源账号里更新 Token 后重试"
        LoginFormKind.LOCAL_STORAGE in profile.forms -> "网页登录态可能已失效，重新打开网页登录后重试"
        LoginFormKind.WEB in profile.forms -> "登录可能已失效，重新网页登录后重试"
        LoginFormKind.FORM in profile.forms -> "登录可能已失效，在书源账号里重新登录后重试"
        else -> "Cookie 可能已失效，重新登录后重试"
    }
}
