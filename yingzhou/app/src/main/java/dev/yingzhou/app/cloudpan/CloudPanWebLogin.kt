package dev.yingzhou.app.cloudpan

import org.json.JSONObject

/**
 * 网盘 App 内 WebView 登录规格与凭据捕获（纯逻辑，可单测）。
 *
 * 登录全程在映舟内置 WebView 打开官方网页版完成，不跳外部浏览器/App；
 * 登录后自动从 CookieManager 与页面 localStorage/sessionStorage 捕获
 * Cookie/Token，写入 CloudPanStore（KeyStore AES-GCM 加密）不回显。
 *
 * 自动保存只认明确登录标记（标记 Cookie 或存储里的 Token），
 * 匿名访客 Cookie 不会被误存；标记不明确的网盘由用户点「完成登录」手动捕获。
 */
data class CloudPanWebLoginSpec(
    val provider: CloudPanProvider,
    /** 官方网页版登录入口（App 内 WebView 打开）。 */
    val loginUrl: String,
    /** 捕获 Cookie 时逐个读取的域名 URL（合并去重）。 */
    val cookieUrls: List<String>,
    /** 出现任一即判定已登录、可自动保存的 Cookie 名。 */
    val markerCookies: List<String> = emptyList(),
    /** 优先从 localStorage/sessionStorage 捕获 Token 的键名。 */
    val storageKeys: List<String> = emptyList(),
)

object CloudPanWebLoginSpecs {
    val all: List<CloudPanWebLoginSpec> = listOf(
        CloudPanWebLoginSpec(CloudPanProvider.QUARK, "https://pan.quark.cn",
            listOf("https://pan.quark.cn", "https://drive.quark.cn", "https://quark.cn"),
            markerCookies = listOf("__puus")),
        CloudPanWebLoginSpec(CloudPanProvider.UC, "https://drive.uc.cn",
            listOf("https://drive.uc.cn", "https://fast.uc.cn", "https://uc.cn"),
            markerCookies = listOf("__puus")),
        CloudPanWebLoginSpec(CloudPanProvider.BAIDU, "https://pan.baidu.com",
            listOf("https://pan.baidu.com", "https://yun.baidu.com", "https://baidu.com"),
            markerCookies = listOf("BDUSS")),
        CloudPanWebLoginSpec(CloudPanProvider.XUNLEI, "https://pan.xunlei.com",
            listOf("https://pan.xunlei.com", "https://xunlei.com"),
            storageKeys = listOf("access_token", "token", "auth_token")),
        CloudPanWebLoginSpec(CloudPanProvider.MOBILE139, "https://yun.139.com",
            listOf("https://yun.139.com", "https://caiyun.139.com", "https://139.com")),
        CloudPanWebLoginSpec(CloudPanProvider.PAN115, "https://115.com",
            listOf("https://115.com", "https://115cdn.com", "https://anxia.com"),
            markerCookies = listOf("UID", "CID", "SEID")),
        CloudPanWebLoginSpec(CloudPanProvider.PAN123, "https://www.123pan.com",
            listOf("https://www.123pan.com", "https://123pan.com", "https://123pan.cn"),
            storageKeys = listOf("authorToken", "access_token", "token", "auth_token")),
        CloudPanWebLoginSpec(CloudPanProvider.TIANYI, "https://cloud.189.cn",
            listOf("https://cloud.189.cn", "https://189.cn"),
            markerCookies = listOf("COOKIE_LOGIN_USER", "loginUser", "SSON")),
        CloudPanWebLoginSpec(CloudPanProvider.ALIYUN, "https://www.alipan.com",
            listOf("https://www.alipan.com", "https://alipan.com"),
            storageKeys = listOf("refresh_token", "token", "access_token")),
        CloudPanWebLoginSpec(CloudPanProvider.GUANGYA, "https://www.guangyapan.com",
            listOf("https://www.guangyapan.com", "https://guangyapan.com",
                "https://account.guangyapan.com"),
            storageKeys = listOf("access_token", "token", "auth_token", "refresh_token")),
    )

    fun of(provider: CloudPanProvider): CloudPanWebLoginSpec? =
        all.firstOrNull { it.provider == provider }
}

object CloudPanWebCapture {
    /** 合并多个域名的 Cookie 头：同名后到覆盖先到，保序输出 "k=v; k2=v2"。 */
    fun mergeCookies(headers: List<String>): String {
        val map = LinkedHashMap<String, String>()
        headers.forEach { header ->
            header.split(';').forEach { part ->
                val kv = part.trim()
                val eq = kv.indexOf('=')
                if (eq > 0) map[kv.substring(0, eq).trim()] = kv.substring(eq + 1).trim()
            }
        }
        return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    fun cookieNames(header: String): Set<String> =
        header.split(';').mapNotNull { part ->
            val kv = part.trim(); val eq = kv.indexOf('=')
            if (eq > 0) kv.substring(0, eq).trim() else null
        }.toSet()

    /** 捕获页面存储的 JS：收集指定键与所有 token 类键（含 JSON 内嵌 refresh/access）。 */
    fun captureScript(keys: List<String>): String {
        val wanted = keys.joinToString(",") { "'$it'" }
        return """(function(){try{var o={},w=[$wanted];
function scan(s){for(var i=0;i<s.length;i++){var k=s.key(i);if(!k)continue;
if(w.indexOf(k)>=0||/token|auth|refresh|session/i.test(k)){var v=s.getItem(k);
if(v&&v.length<16000)o[k]=v;}}}
scan(localStorage);scan(sessionStorage);return JSON.stringify(o);}catch(e){return '{}';}})()"""
    }

    /** 解析 evaluateJavascript 返回值（JSON 字符串的 JSON 编码）为键值表。 */
    fun parseStorage(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank() || raw == "null") return emptyMap()
        val text = runCatching {
            org.json.JSONTokener(raw).nextValue() as? String
        }.getOrNull() ?: raw
        val obj = runCatching { JSONObject(text) }.getOrNull() ?: return emptyMap()
        return obj.keys().asSequence()
            .associateWith { obj.optString(it) }
            .filterValues { it.isNotBlank() }
    }

    /** 在存储表里找目标字段：直查键、再钻一层 JSON 值（如阿里 token 对象）。 */
    fun findInStorage(storage: Map<String, String>, names: List<String>): String? {
        for (name in names) storage[name]?.takeIf { it.isNotBlank() }?.let { return it.trim() }
        for (value in storage.values) {
            val obj = runCatching { JSONObject(value) }.getOrNull() ?: continue
            for (name in names) obj.optString(name).takeIf { it.isNotBlank() }
                ?.let { return it.trim() }
        }
        return null
    }

    private fun cleanToken(value: String): String =
        value.trim().removePrefix("Bearer ").removePrefix("bearer ").trim()

    /**
     * 由捕获到的 Cookie 头与页面存储组装要保存的凭据。
     * auto=true 只在有明确登录标记时返回（供自动保存判定）；
     * auto=false 为用户点「完成登录」手动捕获，尽量组装、由格式校验把关。
     * 返回 null 表示尚未捕获到可用凭据。
     */
    fun credential(provider: CloudPanProvider, cookieHeader: String,
        storage: Map<String, String>, auto: Boolean): Map<String, String>? {
        val spec = CloudPanWebLoginSpecs.of(provider)
        val hasMarker = spec != null &&
            spec.markerCookies.any { it in cookieNames(cookieHeader) }
        val cookie = cookieHeader.trim()
        fun cookieCred(key: String): Map<String, String>? = when {
            auto && !hasMarker -> null
            cookie.length >= 16 && '=' in cookie -> mapOf(key to cookie)
            else -> null
        }
        return when (provider) {
            CloudPanProvider.ALIYUN ->
                findInStorage(storage, listOf("refresh_token", "refreshToken"))
                    ?.let { mapOf("aliyun_refresh_token" to cleanToken(it)) }
            CloudPanProvider.PAN123 ->
                findInStorage(storage, listOf("authorToken", "access_token", "token", "auth_token"))
                    ?.let { mapOf("pan123_token" to cleanToken(it)) }
                    ?: if (auto) null else cookieCred("pan123_token")
            CloudPanProvider.XUNLEI ->
                findInStorage(storage, listOf("access_token", "token", "auth_token"))
                    ?.let { mapOf("xunlei_token" to cleanToken(it)) }
                    ?: if (auto) null else cookieCred("xunlei_token")
            CloudPanProvider.GUANGYA ->
                findInStorage(storage, listOf("access_token", "token", "auth_token", "refresh_token"))
                    ?.let { mapOf("guangya_cookie" to cleanToken(it)) }
                    ?: cookieCred("guangya_cookie")
            CloudPanProvider.ALIST ->
                findInStorage(storage, listOf("token", "access_token", "auth_token"))
                    ?.let { mapOf("alist_token" to cleanToken(it)) }
            else -> provider.credentialKeys.firstOrNull()?.let { cookieCred(it) }
        }?.filterValues { it.isNotBlank() && '\n' !in it && '\r' !in it }
            ?.takeIf { it.isNotEmpty() }
    }
}
