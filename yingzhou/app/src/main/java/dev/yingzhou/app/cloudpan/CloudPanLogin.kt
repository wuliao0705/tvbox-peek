package dev.yingzhou.app.cloudpan

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import dev.yingzhou.app.data.getBooleanSafe
import dev.yingzhou.app.data.getLongSafe
import dev.yingzhou.app.data.getStringSafe

/**
 * 网盘一键登录区核心逻辑。
 *
 * 参考同类 App 的「网盘管理」形态（只借鉴功能思路，不抄代码素材）：
 * 每家网盘一个登录卡片，登录状态一目了然；凭据登录后分发给需要该网盘的源；
 * 可一键测试登录是否仍有效，失效时引导重新登录。
 *
 * 登录方式如实分级，不假装：
 * - 网页登录/扫码：App 内 WebView 打开该网盘官方网页版，用户在官方页面
 *   登录（含官方扫码），登录后自动捕获 Cookie/Token 加密保存，不跳外部
 *   浏览器/App。映舟不收集账号密码、不代登录。
 * - 粘贴凭据：Cookie / Token / RefreshToken 直接粘贴，加密存本机不回显。
 * - 服务配置：AList/WebDAV 填服务地址与令牌，可真实连通测试。
 *
 * 测试如实分级：AList 列根目录、WebDAV 发请求为真实连通测试；
 * 各家 Cookie/Token 无公开免登录校验接口，只做格式校验并明确标注
 * 「格式有效，未联网验证」，不冒充已验证登录。
 */
enum class CloudPanLoginMethod(val label: String, val detail: String) {
    WEB("App 内登录", "在映舟内打开官方登录页，登录后自动保存，不跳外部"),
    SCAN("官方页扫码", "在映舟内打开官方登录页；官方页面提供二维码时可用对应 App 扫码，登录后自动保存"),
    PASTE("粘贴凭据", "直接粘贴 Cookie / Token / RefreshToken"),
    SERVICE("服务配置", "填写服务地址与令牌，可真实连通测试"),
}

/** 每家网盘的登录规格。webUrl 为官方网页版入口，空表示仅粘贴凭据。 */
data class CloudPanLoginSpec(
    val provider: CloudPanProvider,
    val webUrl: String,
    val methods: List<CloudPanLoginMethod>,
    /** 主凭据字段的中文名（粘贴框标签）。 */
    val credentialLabel: String,
    /** 一句话说明登录后能做什么。 */
    val benefit: String,
)

object CloudPanLoginSpecs {
    private val cookieMethods = listOf(
        CloudPanLoginMethod.WEB, CloudPanLoginMethod.SCAN, CloudPanLoginMethod.PASTE)
    private val tokenMethods = listOf(CloudPanLoginMethod.WEB, CloudPanLoginMethod.PASTE)

    val all: List<CloudPanLoginSpec> = listOf(
        CloudPanLoginSpec(CloudPanProvider.QUARK, "https://pan.quark.cn", cookieMethods,
            "夸克 Cookie", "夸克源免重复填 Cookie，转存与播放更稳"),
        CloudPanLoginSpec(CloudPanProvider.UC, "https://drive.uc.cn", cookieMethods,
            "UC Cookie", "UC 源免重复填 Cookie"),
        CloudPanLoginSpec(CloudPanProvider.BAIDU, "https://pan.baidu.com", cookieMethods,
            "百度 Cookie", "百度源识别登录态，转存后配合 AList 播放"),
        CloudPanLoginSpec(CloudPanProvider.XUNLEI, "https://pan.xunlei.com", tokenMethods,
            "迅雷 Token", "迅雷源免重复填 Token"),
        CloudPanLoginSpec(CloudPanProvider.MOBILE139, "https://yun.139.com", cookieMethods,
            "移动云盘 Cookie", "移动云盘源免重复填 Cookie"),
        CloudPanLoginSpec(CloudPanProvider.PAN115, "https://115.com", cookieMethods,
            "115 Cookie", "115 源免重复填 Cookie"),
        CloudPanLoginSpec(CloudPanProvider.PAN123, "https://www.123pan.com", tokenMethods,
            "123 Authorization", "123 源免重复填令牌"),
        CloudPanLoginSpec(CloudPanProvider.TIANYI, "https://cloud.189.cn", cookieMethods,
            "天翼 Cookie", "天翼源免重复填 Cookie"),
        CloudPanLoginSpec(CloudPanProvider.ALIYUN, "https://www.alipan.com", tokenMethods,
            "阿里 RefreshToken", "阿里源免重复填 RefreshToken"),
        CloudPanLoginSpec(CloudPanProvider.GUANGYA, "https://www.guangyapan.com", cookieMethods,
            "光鸭 Cookie", "光鸭源免重复填 Cookie"),
        CloudPanLoginSpec(CloudPanProvider.ALIST, "", listOf(CloudPanLoginMethod.SERVICE),
            "AList 服务地址与令牌", "挂载的各家网盘统一列目录、取直链播放"),
        CloudPanLoginSpec(CloudPanProvider.WEBDAV, "", listOf(CloudPanLoginMethod.SERVICE),
            "WebDAV 地址与账号", "NAS/坚果云/AList 文件路径直接播放"),
    )

    fun of(provider: CloudPanProvider): CloudPanLoginSpec? = all.firstOrNull { it.provider == provider }
}

/** 登录状态（由配置与最近测试结果推导）。 */
enum class CloudPanLoginStatus(val label: String) {
    NOT_LOGGED_IN("未登录"),
    LOGGED_IN("已登录"),
    LOGGED_IN_UNVERIFIED("已保存 · 未验证"),
    EXPIRED("可能已失效"),
}

data class CloudPanLoginState(
    val provider: CloudPanProvider,
    val status: CloudPanLoginStatus,
    val lastTestAt: Long = 0,
    val lastTestMessage: String = "",
) {
    /** 距上次测试超过 24 小时视为该每日测试了。 */
    fun testDue(now: Long): Boolean = status != CloudPanLoginStatus.NOT_LOGGED_IN &&
        (lastTestAt <= 0 || now - lastTestAt >= DAY_MS)

    companion object { const val DAY_MS = 24L * 60 * 60 * 1000 }
}

/** 登录元数据（不含凭据本身）：最近测试时间与结果，存普通偏好即可。 */
class CloudPanLoginMetaStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("cloudpan_login_meta", Context.MODE_PRIVATE)

    fun record(provider: CloudPanProvider, ok: Boolean, message: String, at: Long = System.currentTimeMillis()) {
        prefs.edit()
            .putLong("${provider.name}.at", at)
            .putBoolean("${provider.name}.ok", ok)
            .putString("${provider.name}.msg", message.take(160))
            .apply()
    }

    fun clear(provider: CloudPanProvider) {
        prefs.edit().remove("${provider.name}.at").remove("${provider.name}.ok")
            .remove("${provider.name}.msg").apply()
    }

    fun state(provider: CloudPanProvider, store: CloudPanStore): CloudPanLoginState {
        if (!store.isConfigured(provider))
            return CloudPanLoginState(provider, CloudPanLoginStatus.NOT_LOGGED_IN)
        val at = prefs.getLongSafe("${provider.name}.at", 0)
        val ok = prefs.getBooleanSafe("${provider.name}.ok", false)
        val msg = prefs.getStringSafe("${provider.name}.msg", "").orEmpty()
        val status = when {
            at <= 0 -> CloudPanLoginStatus.LOGGED_IN_UNVERIFIED
            ok -> CloudPanLoginStatus.LOGGED_IN
            else -> CloudPanLoginStatus.EXPIRED
        }
        return CloudPanLoginState(provider, status, at, msg)
    }

    fun states(store: CloudPanStore): List<CloudPanLoginState> =
        CloudPanLoginSpecs.all.map { state(it.provider, store) }
}

/** 凭据格式校验（纯逻辑）。返回 null 表示格式可接受，否则为给用户看的原因。 */
object CloudPanCredentialCheck {
    fun check(provider: CloudPanProvider, values: Map<String, String>): String? {
        if (provider.credentialKeys.isEmpty())
            return "该网盘暂不支持一键配置，请改用 AList 服务统一播放"
        for (key in provider.credentialKeys) {
            val value = values[key]?.trim().orEmpty()
            if (value.isEmpty() && key != "webdav_password")
                return "请填写${fieldLabel(key)}"
            if (value.length > 16384) return "${fieldLabel(key)}过长，请确认粘贴完整且未混入其他内容"
            if ('\n' in value || '\r' in value) return "${fieldLabel(key)}不应包含换行"
        }
        return when (provider) {
            CloudPanProvider.ALIST, CloudPanProvider.WEBDAV -> {
                val server = values[provider.credentialKeys.first()]?.trim().orEmpty()
                if (!server.startsWith("http://") && !server.startsWith("https://"))
                    "服务地址须以 http:// 或 https:// 开头" else null
            }
            CloudPanProvider.ALIYUN ->
                if (values["aliyun_refresh_token"]?.trim()?.length ?: 0 < 16)
                    "RefreshToken 太短，请确认复制完整" else null
            else -> {
                val main = values[provider.credentialKeys.first()]?.trim().orEmpty()
                when {
                    main.length < 16 -> "凭据太短，请确认复制完整"
                    provider.credentialKeys.first().endsWith("_cookie") &&
                        provider != CloudPanProvider.GUANGYA && '=' !in main ->
                        "Cookie 应包含键值对（如 key=value; …），请重新复制"
                    else -> null
                }
            }
        }
    }

    fun fieldLabel(key: String): String = when (key) {
        "alist_server" -> "AList 服务地址"; "alist_token" -> "AList 令牌"
        "webdav_server" -> "WebDAV 地址"; "webdav_username" -> "WebDAV 账号"
        "webdav_password" -> "WebDAV 密码"; "aliyun_refresh_token" -> "阿里 RefreshToken"
        else -> key
    }
}

/**
 * 凭据分发：把已登录网盘的凭据合并进源的 extend 参数，
 * 需要该网盘的源（py/drpy 等以 extend JSON 读 quark_cookie 等键）免重复填写。
 * 已有 extend 里的同名键不覆盖（源级配置优先），非 JSON extend 原样返回。
 */
object CloudPanCredentialDistributor {
    /** 源名/地址里出现这些词时，认为该源需要对应网盘凭据。 */
    private val sourceHints: List<Pair<CloudPanProvider, List<String>>> = listOf(
        CloudPanProvider.QUARK to listOf("夸克", "quark"),
        CloudPanProvider.UC to listOf("uc网盘", "uc 网盘", "drive.uc"),
        CloudPanProvider.BAIDU to listOf("百度", "baidu"),
        CloudPanProvider.XUNLEI to listOf("迅雷", "xunlei"),
        CloudPanProvider.MOBILE139 to listOf("移动云盘", "139", "caiyun"),
        CloudPanProvider.PAN115 to listOf("115"),
        CloudPanProvider.PAN123 to listOf("123云盘", "123 云盘", "123pan"),
        CloudPanProvider.TIANYI to listOf("天翼", "189", "cloud189"),
        CloudPanProvider.ALIYUN to listOf("阿里", "aliyun", "alipan"),
        CloudPanProvider.GUANGYA to listOf("光鸭", "guangya"),
    )

    fun providersForSource(sourceName: String): List<CloudPanProvider> {
        val name = sourceName.lowercase()
        return sourceHints.filter { (_, hints) -> hints.any { it in name } }.map { it.first }
    }

    /**
     * jar/py 统一入口：按站名/api/extend 命中判定；extend 里已带网盘键名
     * 或站名含配置中心/网盘字样时，按已登录供应商全量合并（Guard 一站
     * 多网盘线，单站名判定覆盖不了）。
     */
    fun distributeForSite(siteName: String, api: String, extend: String,
        store: CloudPanStore): String {
        var needed = providersForSource("$siteName $api ${extend.take(500)}")
        val panSite = listOf("配置中心", "网盘", "Guard", "PanConfig", "MyDrive")
            .any { it in siteName || it in api } ||
            CloudPanProvider.entries.any { p ->
                p.credentialKeys.any { it in extend } }
        if (needed.isEmpty() && panSite) needed = store.configuredProviders()
        if (needed.isEmpty()) return extend
        return distribute(extend, store, needed)
    }

    /**
     * 合并凭据到 extend。onlyProviders 为空 = 未授权，不分发任何凭据
     * （漏参绝不能把全部网盘令牌写进源 extend）；AList/WebDAV 是服务
     * 配置而非源凭据，永不分发。返回合并后的 extend 字符串。
     */
    fun distribute(extend: String, store: CloudPanStore,
        onlyProviders: List<CloudPanProvider> = emptyList()): String {
        if (onlyProviders.isEmpty()) return extend
        val providers = CloudPanLoginSpecs.all.map { it.provider }
            .filter { it in onlyProviders }
            .filter { it != CloudPanProvider.ALIST && it != CloudPanProvider.WEBDAV &&
                it != CloudPanProvider.UNKNOWN }
            .filter { store.isConfigured(it) }
        if (providers.isEmpty()) return extend
        val base = extend.trim()
        val obj = when {
            base.isEmpty() -> JSONObject()
            base.startsWith("{") -> runCatching { JSONObject(base) }.getOrNull() ?: return extend
            else -> return extend
        }
        var changed = false
        providers.forEach { provider ->
            provider.credentialKeys.forEach { key ->
                if (!obj.has(key)) {
                    val value = store.get(key)
                    if (value.isNotBlank()) { obj.put(key, value); changed = true }
                }
            }
        }
        return if (changed) obj.toString() else extend
    }
}

/** 登录测试结果。verified=true 表示真实联网验证通过；false 为仅格式校验。 */
data class CloudPanTestResult(val ok: Boolean, val verified: Boolean, val message: String)

object CloudPanLoginTester {
    suspend fun test(provider: CloudPanProvider, store: CloudPanStore): CloudPanTestResult {
        if (!store.isConfigured(provider))
            return CloudPanTestResult(false, false, "尚未登录")
        val values = provider.credentialKeys.associateWith { store.get(it) }
        CloudPanCredentialCheck.check(provider, values)?.let {
            return CloudPanTestResult(false, false, it)
        }
        return when (provider) {
            CloudPanProvider.ALIST -> runCatching {
                val files = AListClient(store.get("alist_server"), store.get("alist_token")).list("/")
                CloudPanTestResult(true, true, "连通正常 · 根目录 ${files.size} 项")
            }.getOrElse { e ->
                CloudPanTestResult(false, true,
                    (e as? CloudPanException)?.message ?: "连接失败，请检查服务地址与令牌")
            }
            CloudPanProvider.WEBDAV -> testWebDav(store)
            else -> CloudPanTestResult(true, false,
                "凭据格式有效 · 该网盘无公开校验接口，未联网验证；失效时源会报错，回来重新登录即可")
        }
    }

    private suspend fun testWebDav(store: CloudPanStore): CloudPanTestResult = withContext(Dispatchers.IO) {
        runCatching {
            val (url, headers) = WebDavLink.build(
                store.get("webdav_server"), store.get("webdav_username"),
                store.get("webdav_password"), "/")
            val client = dev.yingzhou.app.net.SharedHttp.builder()
                .connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
            val request = Request.Builder().url(url).head().apply {
                headers.forEach { (k, v) -> header(k, v) }
            }.build()
            client.newCall(request).execute().use { response ->
                when {
                    response.code == 401 || response.code == 403 ->
                        CloudPanTestResult(false, true, "账号或密码被拒绝（HTTP ${response.code}）")
                    response.isSuccessful || response.code == 405 || response.code == 207 ->
                        CloudPanTestResult(true, true, "连通正常（HTTP ${response.code}）")
                    else -> CloudPanTestResult(false, true, "服务返回 HTTP ${response.code}，请检查地址")
                }
            }
        }.getOrElse { e ->
            CloudPanTestResult(false, true, "连接失败：${e.message.orEmpty().take(80)}")
        }
    }
}
