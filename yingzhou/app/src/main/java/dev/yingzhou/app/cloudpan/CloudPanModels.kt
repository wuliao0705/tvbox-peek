package dev.yingzhou.app.cloudpan

/**
 * 网盘一键配置与分享链接模型。
 *
 * 设计参考（只借鉴思路与公开协议，不复制代码）：
 * - AList / OpenList 的「驱动 + 统一文件接口」模式：一个服务挂多家网盘，
 *   客户端只对接 /api/fs/list、/api/fs/get 两个公开接口。
 * - FongMi/TV、CatVod 生态的配置习惯：网盘凭据以 JSON 键值形式随配置分发
 *   （如 aliyun_refresh_token、quark_cookie），一键粘贴导入即完成配置。
 * - Legado 的登录信息隔离：凭据只存本机、按站点隔离、不进日志。
 *
 * 边界：只处理用户自己粘贴的公开分享链接与用户自己配置的账号/服务；
 * 不绕付费墙、不破解会员限速、不内置任何第三方凭据。
 */
enum class CloudPanProvider(
    val label: String,
    /** 分享链接常见域名（小写，含子域匹配）。 */
    val hosts: List<String>,
    /** 该网盘直连所需的凭据字段（key 与一键配置 JSON 键名一致）。 */
    val credentialKeys: List<String>,
    /** 凭据获取引导（展示给用户）。 */
    val credentialHint: String,
) {
    ALIYUN(
        "阿里云盘",
        listOf("aliyundrive.com", "alipan.com"),
        listOf("aliyun_refresh_token"),
        "在阿里云盘网页版登录后，从浏览器本地存储取 refresh_token 填入；或改用 AList 挂载后走 AList 服务播放。",
    ),
    QUARK(
        "夸克网盘",
        listOf("pan.quark.cn", "drive.quark.cn"),
        listOf("quark_cookie"),
        "在夸克网盘网页版登录后复制 Cookie 填入；或改用 AList 挂载后走 AList 服务播放。",
    ),
    PAN115(
        "115 网盘",
        listOf("115.com", "115cdn.com", "anxia.com"),
        listOf("pan115_cookie"),
        "在 115 网页版登录后复制 Cookie 填入；或改用 AList 挂载后走 AList 服务播放。",
    ),
    TIANYI(
        "天翼云盘",
        listOf("cloud.189.cn", "189.cn"),
        listOf("tianyi_cookie"),
        "在天翼云盘网页版登录后复制 Cookie 填入；或改用 AList 挂载后走 AList 服务播放。",
    ),
    BAIDU(
        "百度网盘",
        listOf("pan.baidu.com", "yun.baidu.com"),
        listOf("baidu_cookie"),
        "在百度网盘网页版登录后复制 Cookie 填入；已登录时分享会转存到自己网盘「映舟转存」后取直链播放。",
    ),
    UC(
        "UC 网盘",
        listOf("drive.uc.cn", "fast.uc.cn"),
        listOf("uc_cookie"),
        "在 UC 网盘网页版登录后复制 Cookie 填入；或改用 AList 挂载后走 AList 服务播放。",
    ),
    PAN123(
        "123 云盘",
        listOf("123pan.com", "123684.com", "123865.com", "123912.com", "123pan.cn"),
        listOf("pan123_token"),
        "在 123 云盘网页版登录后取 Authorization 填入；或改用 AList 挂载后走 AList 服务播放。",
    ),
    XUNLEI(
        "迅雷云盘",
        listOf("pan.xunlei.com"),
        listOf("xunlei_token"),
        "在迅雷云盘网页版登录后取 Token 填入；或改用 AList 挂载后走 AList 服务播放。",
    ),
    MOBILE139(
        "移动云盘",
        listOf("yun.139.com", "caiyun.139.com"),
        listOf("mobile139_cookie"),
        "在移动云盘网页版登录后复制 Cookie 填入；或改用 AList 挂载后走 AList 服务播放。",
    ),
    GUANGYA(
        "光鸭云盘",
        listOf("guangyapan.com"),
        listOf("guangya_cookie"),
        "在光鸭云盘网页版登录后复制 Cookie 填入；或改用 AList 挂载后走 AList 服务播放。",
    ),
    ALIST(
        "AList 服务",
        emptyList(),
        listOf("alist_server", "alist_token"),
        "填你自己部署的 AList/OpenList 服务地址与令牌（管理后台「设置-其他」可查看令牌），挂载的各家网盘即可统一播放。",
    ),
    WEBDAV(
        "WebDAV",
        emptyList(),
        listOf("webdav_server", "webdav_username", "webdav_password"),
        "填 WebDAV 服务地址与账号密码（AList、坚果云、NAS 均可），粘贴文件路径即可播放。",
    ),
    UNKNOWN("未知网盘", emptyList(), emptyList(), "");

    companion object {
        fun fromHost(host: String): CloudPanProvider {
            val h = host.lowercase().substringBefore(':').trimEnd('.')
            return entries.firstOrNull { p -> p.hosts.any { h == it || h.endsWith(".$it") } } ?: UNKNOWN
        }

        /** 一键配置 JSON 键名 -> 供应商（兼容 TVBox/CatVod 生态常见键名）。 */
        val credentialKeyToProvider: Map<String, CloudPanProvider> = buildMap {
            CloudPanProvider.entries.forEach { p -> p.credentialKeys.forEach { put(it, p) } }
            // 生态别名
            put("aliyun_token", ALIYUN); put("ali_token", ALIYUN); put("refresh_token", ALIYUN)
            put("quark_token", QUARK); put("115_cookie", PAN115); put("cookie_115", PAN115)
            put("189_cookie", TIANYI); put("cloud189_cookie", TIANYI)
            put("uc_token", UC); put("123_token", PAN123); put("123pan_token", PAN123)
            put("guangya_token", GUANGYA); put("xunlei_cookie", XUNLEI); put("baidu_token", BAIDU)
            put("mobile_cookie", MOBILE139); put("139_cookie", MOBILE139)
            put("alist_url", ALIST); put("alist_host", ALIST)
            put("webdav_url", WEBDAV); put("webdav_user", WEBDAV); put("webdav_pass", WEBDAV)
        }

        /** 别名键归一到标准键。 */
        fun canonicalCredentialKey(key: String): String = when (key.lowercase()) {
            "aliyun_token", "ali_token", "refresh_token" -> "aliyun_refresh_token"
            "quark_token" -> "quark_cookie"
            "115_cookie", "cookie_115" -> "pan115_cookie"
            "189_cookie", "cloud189_cookie" -> "tianyi_cookie"
            "uc_token" -> "uc_cookie"
            "123_token", "123pan_token" -> "pan123_token"
            "guangya_token" -> "guangya_cookie"
            "xunlei_cookie" -> "xunlei_token"
            "baidu_token" -> "baidu_cookie"
            "mobile_cookie", "139_cookie" -> "mobile139_cookie"
            "alist_url", "alist_host" -> "alist_server"
            "webdav_url" -> "webdav_server"
            "webdav_user" -> "webdav_username"
            "webdav_pass" -> "webdav_password"
            else -> key.lowercase()
        }
    }
}

/** 从粘贴文本中识别出的网盘分享链接。 */
data class CloudPanShare(
    val provider: CloudPanProvider,
    /** 清理后的分享链接（已补全提取码参数时保留原链接）。 */
    val url: String,
    /** 分享 ID（能从路径提取时）。 */
    val shareId: String = "",
    /** 提取码/访问码（链接参数或文本中识别）。 */
    val extractCode: String = "",
    /** 粘贴文本里的标题线索（链接前的文字），可能为空。 */
    val titleHint: String = "",
)

/** 网盘文件条目（AList/WebDAV 列表统一形状）。 */
data class CloudPanFile(
    val name: String,
    val path: String,
    val size: Long = 0,
    val isDir: Boolean = false,
    val modified: String = "",
) {
    val isVideo: Boolean get() = !isDir && VIDEO_EXT.any { name.endsWith(it, true) }
    val isAudio: Boolean get() = !isDir && AUDIO_EXT.any { name.endsWith(it, true) }
    val isSubtitle: Boolean get() = !isDir && SUBTITLE_EXT.any { name.endsWith(it, true) }
    val isMedia: Boolean get() = isVideo || isAudio

    companion object {
        val VIDEO_EXT = listOf(".mp4", ".mkv", ".webm", ".mov", ".m4v", ".avi", ".flv", ".ts", ".m2ts", ".wmv", ".rmvb", ".mpg", ".mpeg", ".3gp", ".iso", ".vob", ".rm", ".f4v", ".ogv", ".m2v", ".divx")
        val AUDIO_EXT = listOf(".mp3", ".m4a", ".aac", ".flac", ".ogg", ".wav", ".ape", ".wma", ".opus", ".mka", ".dsf")
        val SUBTITLE_EXT = listOf(".srt", ".ass", ".ssa", ".vtt", ".sub", ".smi", ".sup", ".idx")
    }
}

/** 明确诊断：失败时告诉用户卡在哪一步、下一步怎么做，而不是笼统报错。 */
enum class CloudPanDiagnosis(val title: String, val advice: String) {
    NOT_RECOGNIZED("未识别为网盘链接", "请粘贴完整的网盘分享链接（可带提取码），或 AList/WebDAV 的文件路径。"),
    NEED_EXTRACT_CODE("缺少提取码", "该分享需要提取码，请把提取码一并粘贴（如「提取码: abcd」）。"),
    NEED_CONFIG("尚未配置该网盘", "点「一键配置」填入凭据，或配置 AList 服务后统一播放各家网盘。"),
    CONFIG_INVALID("凭据无效或已过期", "请重新获取凭据后在「一键配置」里更新；Cookie/Token 过期是常见原因。"),
    SHARE_EXPIRED("分享已失效", "链接可能已过期、被取消或文件已被删除，请向分享者索取新链接。"),
    RATE_LIMITED("被网盘限流", "请求过于频繁或触发风控，请稍后再试，或换 AList 服务播放。"),
    NETWORK("网络连接失败", "请检查网络与服务地址是否可达（AList/WebDAV 需与手机同网或有公网地址）。"),
    NO_MEDIA("分享中没有可播放媒体", "该分享/目录下未找到视频或音频文件，请确认链接指向影视文件。"),
    UNSUPPORTED_DIRECT("该网盘暂不支持直连解析", "请先转存到自己账号，再用 AList 挂载后粘贴文件路径播放。"),
    STORAGE_FULL("网盘空间不足", "转存目标网盘容量不够：清理该网盘里旧的转存文件（映舟转存都在「映舟转存」文件夹）或扩容后再播。"),
}

/**
 * 分享隔离键：文件列表/选文件回传只认同一分享（供应商+分享ID+提取码指纹），
 * 禁止把上一个分享的文件列表复用到当前分享（真机串台：选文件弹窗显示
 * 无关影片文件）。提取码只进指纹不进明文键。
 */
fun CloudPanShare.cacheKey(): String =
    provider.name + ":" + shareId.ifBlank { url } + ":" +
        extractCode.hashCode().toString(16)
