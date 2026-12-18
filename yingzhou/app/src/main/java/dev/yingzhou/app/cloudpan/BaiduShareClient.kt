package dev.yingzhou.app.cloudpan

import dev.yingzhou.app.data.stringBounded
import dev.yingzhou.app.push.PushPayload
import java.io.IOException
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * 百度分享直连播放（用户自己已登录的 Cookie）。
 *
 * 此前百度分享一律抛「暂不支持直连解析需转存」，已登录也播不了。
 * 官方网页版可用路与夸克同构：验提取码（拿 BDCLND）-> 分享页取
 * shareid/uk -> 列分享文件 -> 转存到自己网盘「映舟转存」-> 对转存件
 * 取 dlink 直链。转存件复用同名同大小，不重复堆副本占容量；
 * 容量不足报人话并指明清理位置。未登录由调用方引导登录，不假装能播。
 *
 * 只处理用户点播的公开分享与用户自己的账号，不绕会员限速
 * （直链速度按百度对该账号的官方策略）。
 */
class BaiduShareClient(
    private val cookie: String,
    private val http: OkHttpClient = AListClient.defaultClient(),
) {
    data class ShareFile(
        val fsId: String,
        val name: String,
        val size: Long,
        val isDir: Boolean,
        /** 分享内完整路径，如 /合集/第1集.mkv（目录下钻与回查兄弟列表用）。 */
        val path: String,
        /** 所属分享 ID：选文件回传必须与当前分享一致，防串台。 */
        val shareId: String = "",
    ) {
        val parentDir: String get() = path.substringBeforeLast('/', "").ifBlank { "/" }

        fun toCloudPanFile(): CloudPanFile = CloudPanFile(
            name = name,
            path = encodePath(shareId, fsId, path, isDir),
            size = size,
            isDir = isDir,
        )
    }

    data class OwnFile(
        val fsId: String,
        val name: String,
        val size: Long,
        val isDir: Boolean,
        val path: String,
    )

    /** 一次分享会话：验码后的 BDCLND + shareid/uk + 自己账号 bdstoken。 */
    class Session internal constructor(
        val share: CloudPanShare,
        val shareNumericId: String,
        val uk: String,
        val bdclnd: String,
        val bdstoken: String,
    )

    suspend fun openSession(share: CloudPanShare): Session {
        val bdclnd = if (share.extractCode.isNotBlank()) verifyExtractCode(share) else ""
        val (numericId, uk) = fetchShareIds(share, bdclnd)
        val bdstoken = fetchBdstoken()
        return Session(share, numericId, uk, bdclnd, bdstoken)
    }

    suspend fun list(session: Session, dir: String): List<ShareFile> {
        val query = "uk=${enc(session.uk)}&shareid=${enc(session.shareNumericId)}" +
            "&order=other&desc=1&showempty=0&web=1&page=1&num=1000" +
            "&dir=${enc(dir)}&t=${System.currentTimeMillis()}" + COMMON
        val root = callJson("GET", "/share/list?$query", null, session.bdclnd)
        checkErrno(root, "读取百度分享文件失败")
        return parseShareList(
            root.optJSONArray("list") ?: JSONArray(), session.share.shareId)
    }

    /** 转存一集到「映舟转存」并取 dlink 直链（带 Cookie/百度 UA 请求头）。 */
    suspend fun playFile(session: Session, file: ShareFile): PushPayload {
        ensureTransferDir(session)
        val existing = matchTransferred(listOwn(session), file.name, file.size)
        val fsId = existing?.fsId ?: run {
            transfer(session, file)
            // 转存异步落盘可能慢半拍：短轮询等文件出现在转存夹。
            var found: OwnFile? = null
            for (attempt in 0 until 10) {
                found = matchTransferred(listOwn(session), file.name, file.size)
                if (found != null) break
                delay(1_000)
            }
            found?.fsId ?: throw CloudPanException(
                CloudPanDiagnosis.NETWORK,
                "百度转存已提交但文件未出现在「$TRANSFER_DIR」，稍后重新点播即可复用")
        }
        val url = downloadLink(session, fsId)
        return PushPayload(
            url = url,
            title = file.name,
            format = file.name.substringAfterLast('.', ""),
            headers = mapOf(
                "Cookie" to cookieWith(session.bdclnd),
                "User-Agent" to CLIENT_UA,
                "Referer" to "https://pan.baidu.com/",
            ),
        )
    }

    // ---------- 会话建立 ----------

    private suspend fun verifyExtractCode(share: CloudPanShare): String {
        val surl = surlOf(share.shareId)
        val path = "/share/verify?surl=${enc(surl)}&t=${System.currentTimeMillis()}" +
            COMMON + "&bdstoken=&logid=&clienttype=0"
        val (root, setCookies) = callJsonWithCookies(
            "POST", path,
            mapOf("pwd" to share.extractCode, "vcode" to "", "vcode_str" to ""),
            "",
        )
        val errno = root.optInt("errno", -1)
        if (errno != 0) throw diagnose(errno, root.optString("errmsg"), share)
        // BDCLND 在 Set-Cookie 或响应 randsk 字段，二选一取到即可。
        val fromCookie = setCookies.firstNotNullOfOrNull { header ->
            Regex("""BDCLND=([^;]+)""").find(header)?.groupValues?.get(1)
        }
        return fromCookie ?: root.optString("randsk")
    }

    private suspend fun fetchShareIds(
        share: CloudPanShare, bdclnd: String,
    ): Pair<String, String> {
        val url = "https://pan.baidu.com/s/${share.shareId}" +
            if (share.extractCode.isNotBlank()) "?pwd=${enc(share.extractCode)}" else ""
        val html = callText(url, bdclnd)
        return parseSharePageIds(html) ?: throw CloudPanException(
            if (share.extractCode.isBlank()) CloudPanDiagnosis.NEED_EXTRACT_CODE
            else CloudPanDiagnosis.SHARE_EXPIRED,
            "百度分享页未返回文件信息，链接可能已失效、提取码不对或需要验证码；" +
                "可在浏览器打开链接确认后再点播",
        )
    }

    private suspend fun fetchBdstoken(): String {
        val fields = enc("""["bdstoken","token","uk","isdocuser","servertime"]""")
        val root = callJson(
            "GET",
            "/api/gettemplatevariable?fields=$fields&channel=chunlei&web=1" +
                "&app_id=250528&clienttype=0",
            null, "",
        )
        val token = root.optJSONObject("result")?.optString("bdstoken").orEmpty()
        if (token.isBlank()) throw CloudPanException(
            CloudPanDiagnosis.CONFIG_INVALID,
            "百度登录已过期，请在网盘登录里重新登录百度网盘")
        return token
    }

    // ---------- 转存与取链 ----------

    private suspend fun ensureTransferDir(session: Session) {
        val path = "/api/create?a=commit$COMMON&bdstoken=${enc(session.bdstoken)}" +
            "&logid=&clienttype=0"
        val root = callJson(
            "POST", path,
            mapOf(
                "path" to "/$TRANSFER_DIR", "isdir" to "1",
                "block_list" to "[]",
            ),
            session.bdclnd,
        )
        // errno -8 = 已存在，属正常；其它错误不挡后续（转存时再报真因）。
        val errno = root.optInt("errno", -1)
        if (errno == -6) throw diagnose(errno, "", session.share)
    }

    private suspend fun listOwn(session: Session): List<OwnFile> {
        val query = "dir=${enc("/$TRANSFER_DIR")}&order=time&desc=1&showempty=0" +
            "&web=1&page=1&num=1000$COMMON&bdstoken=${enc(session.bdstoken)}" +
            "&logid=&clienttype=0"
        val root = callJson("GET", "/api/list?$query", null, session.bdclnd)
        if (root.optInt("errno", -1) != 0) return emptyList()
        return parseOwnList(root.optJSONArray("list") ?: JSONArray())
    }

    private suspend fun transfer(session: Session, file: ShareFile) {
        val path = "/share/transfer?shareid=${enc(session.shareNumericId)}" +
            "&from=${enc(session.uk)}&ondup=newcopy&async=1$COMMON" +
            "&bdstoken=${enc(session.bdstoken)}&logid=&clienttype=0"
        val root = callJson(
            "POST", path,
            mapOf("fsidlist" to "[${file.fsId}]", "path" to "/$TRANSFER_DIR"),
            session.bdclnd,
        )
        checkErrno(root, "百度转存失败", session.share, file)
        val taskId = root.optString("task_id")
            .ifBlank { root.optJSONObject("extra")?.optString("task_id").orEmpty() }
        if (taskId.isNotBlank()) awaitTransferTask(session, taskId, file)
    }

    private suspend fun awaitTransferTask(session: Session, taskId: String, file: ShareFile) {
        repeat(30) {
            val path = "/share/taskquery?taskid=${enc(taskId)}$COMMON" +
                "&bdstoken=${enc(session.bdstoken)}&logid=&clienttype=0"
            val root = callJson("GET", path, null, session.bdclnd)
            when (root.optString("status")) {
                "success" -> return
                "failed" -> throw diagnose(
                    root.optInt("errno", -1), root.optString("errmsg"), session.share, file)
            }
            delay(1_000)
        }
        // 超时不判死：playFile 随后轮询转存夹，文件落盘即可播。
    }

    private suspend fun downloadLink(session: Session, fsId: String): String {
        val query = "fidlist=${enc("[$fsId]")}&type=dlink$COMMON" +
            "&bdstoken=${enc(session.bdstoken)}&logid=&clienttype=0"
        val root = callJson("GET", "/api/download?$query", null, session.bdclnd)
        checkErrno(root, "百度取下载直链失败", session.share)
        return parseDlink(root) ?: throw CloudPanException(
            CloudPanDiagnosis.NO_MEDIA,
            "百度未返回下载直链，可能触发限流或文件过大需会员，稍后再试")
    }

    private fun checkErrno(
        root: JSONObject, what: String,
        share: CloudPanShare? = null, file: ShareFile? = null,
    ) {
        val errno = root.optInt("errno", -1)
        if (errno != 0) throw diagnose(errno, root.optString("errmsg"), share, file, what)
    }

    // ---------- HTTP ----------

    private fun cookieWith(bdclnd: String): String =
        if (bdclnd.isBlank() || "BDCLND=" in cookie) cookie
        else "$cookie; BDCLND=$bdclnd"

    private suspend fun callText(url: String, bdclnd: String): String =
        withContext(Dispatchers.IO) {
            val request = Request.Builder().url(url)
                .header("Cookie", cookieWith(bdclnd))
                .header("User-Agent", WEB_UA)
                .header("Referer", "https://pan.baidu.com/")
                .build()
            try {
                http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw CloudPanException(
                        CloudPanDiagnosis.NETWORK, "百度返回 HTTP ${response.code}")
                    response.body.stringBounded(4 * 1024 * 1024)
                }
            } catch (e: IOException) {
                throw CloudPanException(
                    CloudPanDiagnosis.NETWORK, e.message.orEmpty().take(80))
            }
        }

    private suspend fun callJson(
        method: String, path: String, form: Map<String, String>?, bdclnd: String,
    ): JSONObject = callJsonWithCookies(method, path, form, bdclnd).first

    private suspend fun callJsonWithCookies(
        method: String, path: String, form: Map<String, String>?, bdclnd: String,
    ): Pair<JSONObject, List<String>> = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url("https://pan.baidu.com$path")
            .header("Cookie", cookieWith(bdclnd))
            .header("User-Agent", WEB_UA)
            .header("Referer", "https://pan.baidu.com/")
            .header("Accept", "application/json, text/plain, */*")
        if (method == "POST") {
            val body = FormBody.Builder()
            (form ?: emptyMap()).forEach { (k, v) -> body.add(k, v) }
            builder.post(body.build())
        }
        val (text, setCookies) = try {
            http.newCall(builder.build()).execute().use { response ->
                if (response.code == 401 || response.code == 403) throw CloudPanException(
                    CloudPanDiagnosis.CONFIG_INVALID,
                    "百度登录已过期，请在网盘登录里重新登录百度网盘")
                if (response.code == 429) throw CloudPanException(
                    CloudPanDiagnosis.RATE_LIMITED, "百度限流，稍后再试")
                if (!response.isSuccessful) throw CloudPanException(
                    CloudPanDiagnosis.NETWORK, "百度返回 HTTP ${response.code}")
                response.body.stringBounded(4 * 1024 * 1024) to
                    response.headers("Set-Cookie")
            }
        } catch (e: IOException) {
            throw CloudPanException(CloudPanDiagnosis.NETWORK, e.message.orEmpty().take(80))
        }
        val root = runCatching { JSONObject(text) }.getOrNull()
            ?: throw CloudPanException(CloudPanDiagnosis.NETWORK, "百度响应不是 JSON")
        root to setCookies
    }

    companion object {
        private const val COMMON = "&channel=chunlei&web=1&app_id=250528"

        /** 专用转存夹名（与夸克一致口径）。 */
        const val TRANSFER_DIR = "映舟转存"

        private const val WEB_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

        /** dlink 按 UA 分档：须带百度客户端标识，否则直链被拒/限速更狠。 */
        const val CLIENT_UA = "pan.baidu.com"

        /** /s/1AbCd 的 surl 是去掉首位 1 的 AbCd；verify 接口认 surl。 */
        fun surlOf(shareId: String): String =
            if (shareId.length > 1 && shareId.startsWith("1")) shareId.substring(1)
            else shareId

        /**
         * 分享页 HTML 里取 shareid/uk（yunData 内嵌 JSON，字段写法多版本并存）。
         * 取不到回 null，调用方报失效/提取码，不猜。
         */
        fun parseSharePageIds(html: String): Pair<String, String>? {
            fun pick(vararg patterns: String): String? =
                patterns.firstNotNullOfOrNull { pattern ->
                    Regex(pattern).find(html)?.groupValues?.get(1)
                        ?.takeIf { it.isNotBlank() && it != "0" }
                }
            val shareId = pick(
                """"shareid"\s*:\s*"?(\d+)"?""",
                """"share_id"\s*:\s*"?(\d+)"?""",
                """shareid=(\d+)""",
            ) ?: return null
            val uk = pick(
                """"uk"\s*:\s*"?(\d+)"?""",
                """"share_uk"\s*:\s*"?(\d+)"?""",
                """[?&]uk=(\d+)""",
            ) ?: return null
            return shareId to uk
        }

        fun parseShareList(list: JSONArray, shareId: String): List<ShareFile> =
            (0 until list.length()).mapNotNull { i ->
                val item = list.optJSONObject(i) ?: return@mapNotNull null
                val fsId = item.optString("fs_id")
                    .ifBlank { item.optLong("fs_id").takeIf { it > 0 }?.toString().orEmpty() }
                val name = item.optString("server_filename")
                if (fsId.isBlank() || name.isBlank()) return@mapNotNull null
                ShareFile(
                    fsId = fsId,
                    name = name,
                    size = item.optLong("size"),
                    isDir = item.optInt("isdir") == 1,
                    path = item.optString("path").ifBlank { "/$name" },
                    shareId = shareId,
                )
            }

        fun parseOwnList(list: JSONArray): List<OwnFile> =
            (0 until list.length()).mapNotNull { i ->
                val item = list.optJSONObject(i) ?: return@mapNotNull null
                val fsId = item.optString("fs_id")
                    .ifBlank { item.optLong("fs_id").takeIf { it > 0 }?.toString().orEmpty() }
                val name = item.optString("server_filename")
                if (fsId.isBlank() || name.isBlank()) return@mapNotNull null
                OwnFile(
                    fsId = fsId,
                    name = name,
                    size = item.optLong("size"),
                    isDir = item.optInt("isdir") == 1,
                    path = item.optString("path"),
                )
            }

        /** /api/download 响应形状多版本：dlink 数组 / list 数组 / 顶层 dlink 字符串。 */
        fun parseDlink(root: JSONObject): String? {
            root.optString("dlink").takeIf { it.startsWith("http") }?.let { return it }
            for (key in listOf("dlink", "list")) {
                val arr = root.optJSONArray(key) ?: continue
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val link = item.optString("dlink")
                    if (link.startsWith("http")) return link
                }
            }
            return null
        }

        /**
         * 转存夹里找已转存件：同名同大小优先；ondup=newcopy 改名成
         * 「名(1).ext」时按去序号名+大小匹配。找不到回 null 走真转存。
         */
        fun matchTransferred(own: List<OwnFile>, name: String, size: Long): OwnFile? {
            val files = own.filter { !it.isDir }
            files.firstOrNull { it.name == name && (size <= 0 || it.size == size) }
                ?.let { return it }
            if (size <= 0) return null
            val base = name.substringBeforeLast('.', name)
            val ext = name.substringAfterLast('.', "")
            return files.firstOrNull { candidate ->
                if (candidate.size != size) return@firstOrNull false
                val candBase = candidate.name.substringBeforeLast('.', candidate.name)
                val candExt = candidate.name.substringAfterLast('.', "")
                candExt.equals(ext, true) &&
                    Regex("""^${Regex.escape(base)} \(\d+\)$|^${Regex.escape(base)}\(\d+\)$""")
                        .matches(candBase)
            }
        }

        fun encodePath(shareId: String, fsId: String, path: String, isDir: Boolean): String =
            "baidu:" + listOf(shareId, fsId, path, if (isDir) "d" else "f")
                .joinToString("|") { enc(it) }

        /** 解码选文件回传路径；非百度路径返回 null。shareId 为空=无绑定，调用方拒绝。 */
        fun decodePath(path: String): ShareFile? {
            if (!path.startsWith("baidu:")) return null
            val parts = path.removePrefix("baidu:").split('|')
            if (parts.size != 4) return null
            fun dec(s: String) = runCatching {
                java.net.URLDecoder.decode(s, "UTF-8")
            }.getOrDefault(s)
            val fullPath = dec(parts[2])
            return ShareFile(
                fsId = dec(parts[1]),
                name = fullPath.substringAfterLast('/'),
                size = 0,
                isDir = parts[3] == "d",
                path = fullPath,
                shareId = dec(parts[0]),
            )
        }

        fun diagnose(
            errno: Int, message: String,
            share: CloudPanShare? = null, file: ShareFile? = null, what: String = "",
        ): CloudPanException {
            val m = message.lowercase()
            val clean = message.replace(Regex("""\[\{\d+}]|\{\d+}"""), "").trim()
            return when {
                errno == -10 || "容量" in m || "空间不足" in m || "capacity" in m ->
                    CloudPanException(
                        CloudPanDiagnosis.STORAGE_FULL,
                        "百度网盘空间不足，转存装不下" +
                            (file?.let { "「${it.name}」" } ?: "") +
                            "。请清理百度网盘（旧转存在「$TRANSFER_DIR」文件夹）后重试",
                    )
                errno == -6 || "未登录" in m || "登录" in m && "过期" in m ->
                    CloudPanException(
                        CloudPanDiagnosis.CONFIG_INVALID,
                        "百度登录已过期，请在网盘登录里重新登录百度网盘")
                errno == -9 || "提取码" in m || "密码" in m && "错误" in m ->
                    CloudPanException(
                        CloudPanDiagnosis.NEED_EXTRACT_CODE,
                        if (share?.extractCode.isNullOrBlank())
                            "该百度分享需要提取码，请把提取码一并粘贴"
                        else "百度提取码不对，请核对后重试")
                errno == 105 || "验证码" in m ->
                    CloudPanException(
                        CloudPanDiagnosis.RATE_LIMITED,
                        "百度要求验证码校验，请先在浏览器打开分享链接完成验证后再点播")
                "失效" in m || "不存在" in m || "已取消" in m || "被删除" in m ->
                    CloudPanException(CloudPanDiagnosis.SHARE_EXPIRED, clean.take(120))
                "频繁" in m || "限流" in m ->
                    CloudPanException(CloudPanDiagnosis.RATE_LIMITED, clean.take(120))
                else -> CloudPanException(
                    CloudPanDiagnosis.NETWORK,
                    (what.ifBlank { "百度请求失败" }) +
                        "（errno=$errno" +
                        (if (clean.isNotBlank()) "，${clean.take(80)}" else "") + "）",
                )
            }
        }

        private fun enc(value: String): String =
            URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    }
}
