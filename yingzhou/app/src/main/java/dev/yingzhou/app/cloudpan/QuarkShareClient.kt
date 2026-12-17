package dev.yingzhou.app.cloudpan

import dev.yingzhou.app.data.stringBounded
import dev.yingzhou.app.push.PushPayload
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * 夸克分享直连播放（用户自己已登录的 Cookie）。
 *
 * 此前分享链一律抛「转存引导」，用户在 HTML 页登录夸克、选了夸克资源
 * 点播放仍播不了——登录凭据从未被用上。夸克没有匿名/分享直下接口，
 * 官方网页版的可用路是：分享 token -> 列分享文件 -> 转存到自己网盘
 * -> 对转存件取下载直链。转存件留在用户自己网盘根目录（播放中不删，
 * 删了直链会失效），用户可在夸克里自行清理。
 *
 * 只处理用户点播的公开分享与用户自己的账号，不绕会员限速。
 */
class QuarkShareClient(
    private val cookie: String,
    private val http: OkHttpClient = AListClient.defaultClient(),
) {
    data class ShareFile(
        val fid: String,
        val name: String,
        val size: Long,
        val isDir: Boolean,
        val shareFidToken: String,
        val pdirFid: String,
    ) {
        /** 选文件回传路径：把 fid/token/父目录编码进 opaque path。 */
        fun toCloudPanFile(): CloudPanFile = CloudPanFile(
            name = name,
            path = encodePath(pdirFid, fid, shareFidToken, isDir),
            size = size,
            isDir = isDir,
        )
    }

    suspend fun stoken(share: CloudPanShare): String {
        val data = call(
            "POST", "/1/clouddrive/share/sharepage/token",
            JSONObject().put("pwd_id", share.shareId)
                .put("passcode", share.extractCode),
        )
        return data.optString("stoken").takeIf { it.isNotBlank() }
            ?: throw CloudPanException(
                if (share.extractCode.isBlank()) CloudPanDiagnosis.NEED_EXTRACT_CODE
                else CloudPanDiagnosis.SHARE_EXPIRED,
                "夸克未返回分享令牌，链接可能已失效或提取码不对",
            )
    }

    suspend fun list(share: CloudPanShare, stoken: String, pdirFid: String): List<ShareFile> {
        val files = mutableListOf<ShareFile>()
        var page = 1
        while (page <= MAX_PAGES) {
            val query = "pwd_id=${enc(share.shareId)}&stoken=${enc(stoken)}" +
                "&pdir_fid=${enc(pdirFid)}&force=0&_page=$page&_size=100" +
                "&_fetch_banner=0&_fetch_share=0&_fetch_total=1"
            val data = call("GET", "/1/clouddrive/share/sharepage/detail?$query", null)
            val list = data.optJSONArray("list") ?: JSONArray()
            files += parseShareList(list, pdirFid)
            val total = data.optJSONObject("metadata")?.optInt("_total", files.size)
                ?: files.size
            if (list.length() == 0 || files.size >= total) break
            page++
        }
        return files
    }

    /** 转存一集到自己网盘并取下载直链（带 Cookie/客户端 UA 的请求头）。 */
    suspend fun playFile(
        share: CloudPanShare, stoken: String, file: ShareFile,
    ): PushPayload {
        val save = call(
            "POST", "/1/clouddrive/share/sharepage/save",
            JSONObject()
                .put("fid_list", JSONArray().put(file.fid))
                .put("fid_token_list", JSONArray().put(file.shareFidToken))
                .put("to_pdir_fid", "0")
                .put("pwd_id", share.shareId)
                .put("stoken", stoken)
                .put("pdir_fid", file.pdirFid)
                .put("scene", "link"),
        )
        val taskId = save.optString("task_id")
        val savedFid = if (taskId.isNotBlank()) awaitSaveTask(taskId)
            else save.optJSONObject("save_as")
                ?.optJSONArray("save_as_top_fids")?.optString(0).orEmpty()
        if (savedFid.isBlank()) throw CloudPanException(
            CloudPanDiagnosis.NETWORK, "夸克转存未完成，请稍后重试或换一条链接")
        val download = call(
            "POST", "/1/clouddrive/file/download",
            JSONObject().put("fids", JSONArray().put(savedFid)),
        )
        // file/download 的 data 是数组，call() 已归一为 {list:[...]}。
        val first = download.optJSONArray("list")?.optJSONObject(0)
        val url = first?.optString("download_url").orEmpty()
        if (url.isBlank()) throw CloudPanException(
            CloudPanDiagnosis.NO_MEDIA, "夸克未返回下载直链，可能触发限流，稍后再试")
        return PushPayload(
            url = url,
            title = file.name,
            format = file.name.substringAfterLast('.', ""),
            headers = mapOf(
                "Cookie" to cookie,
                "User-Agent" to CLIENT_UA,
                "Referer" to "https://pan.quark.cn/",
            ),
        )
    }

    private suspend fun awaitSaveTask(taskId: String): String {
        repeat(30) { index ->
            val data = call(
                "GET",
                "/1/clouddrive/task?task_id=${enc(taskId)}&retry_index=$index",
                null,
            )
            when (data.optInt("status", -1)) {
                2 -> return data.optJSONObject("save_as")
                    ?.optJSONArray("save_as_top_fids")?.optString(0).orEmpty()
                3, 4 -> throw CloudPanException(
                    CloudPanDiagnosis.NETWORK, "夸克转存失败，请稍后重试")
            }
            delay(1_000)
        }
        throw CloudPanException(CloudPanDiagnosis.RATE_LIMITED, "夸克转存超时，稍后再试")
    }

    private suspend fun call(method: String, path: String, body: JSONObject?): JSONObject =
        withContext(Dispatchers.IO) {
            val sep = if ('?' in path) "&" else "?"
            val url = "$API$path${sep}pr=ucpro&fr=pc&uc_param_str=" +
                "&__dt=${(100..9999).random()}&__t=${System.currentTimeMillis()}"
            val builder = Request.Builder().url(url)
                .header("Cookie", cookie)
                .header("User-Agent", CLIENT_UA)
                .header("Referer", "https://pan.quark.cn/")
                .header("Accept", "application/json, text/plain, */*")
            if (method == "POST") {
                builder.header("Content-Type", "application/json")
                    .post((body ?: JSONObject()).toString()
                        .toRequestBody("application/json".toMediaType()))
            }
            val text = try {
                http.newCall(builder.build()).execute().use { response ->
                    val raw = response.body.stringBounded(4 * 1024 * 1024)
                    if (response.code == 401 || response.code == 403) throw CloudPanException(
                        CloudPanDiagnosis.CONFIG_INVALID,
                        "夸克登录已过期，请在网盘登录里重新登录夸克")
                    if (response.code == 429) throw CloudPanException(
                        CloudPanDiagnosis.RATE_LIMITED, "夸克限流，稍后再试")
                    if (!response.isSuccessful) throw CloudPanException(
                        CloudPanDiagnosis.NETWORK, "夸克返回 HTTP ${response.code}")
                    raw
                }
            } catch (e: IOException) {
                throw CloudPanException(CloudPanDiagnosis.NETWORK, e.message.orEmpty().take(80))
            }
            val root = runCatching { JSONObject(text) }.getOrNull()
                ?: throw CloudPanException(CloudPanDiagnosis.NETWORK, "夸克响应不是 JSON")
            val code = root.optInt("code", 0)
            val status = root.optInt("status", 200)
            if (code != 0 || status != 200) throw diagnose(
                code, root.optString("message").ifBlank { root.optString("msg") })
            when (val data = root.opt("data")) {
                is JSONObject -> data
                is JSONArray -> JSONObject().put("list", data)
                else -> JSONObject()
            }
        }

    companion object {
        private const val API = "https://drive-pc.quark.cn"
        private const val MAX_PAGES = 10

        /** 大文件下载按 UA 分档：浏览器 UA 会被限大小，须用夸克客户端 UA。 */
        const val CLIENT_UA =
            "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/112.0.0.0 Safari/537.36 " +
                "quark-cloud-drive/2.5.20 Electron/18.3.5.4 Channel/pckk_other_ch"

        fun parseShareList(list: JSONArray, pdirFid: String): List<ShareFile> =
            (0 until list.length()).mapNotNull { i ->
                val item = list.optJSONObject(i) ?: return@mapNotNull null
                val fid = item.optString("fid")
                val name = item.optString("file_name")
                if (fid.isBlank() || name.isBlank()) return@mapNotNull null
                ShareFile(
                    fid = fid,
                    name = name,
                    size = item.optLong("size"),
                    isDir = item.optBoolean("dir"),
                    shareFidToken = item.optString("share_fid_token"),
                    pdirFid = pdirFid,
                )
            }

        fun encodePath(pdirFid: String, fid: String, token: String, isDir: Boolean): String =
            "quark:" + listOf(pdirFid, fid, token, if (isDir) "d" else "f")
                .joinToString("|") { enc(it) }

        /** 解码选文件回传路径；非夸克路径返回 null。 */
        fun decodePath(path: String): ShareFile? {
            if (!path.startsWith("quark:")) return null
            val parts = path.removePrefix("quark:").split('|')
            if (parts.size != 4) return null
            fun dec(s: String) = runCatching {
                java.net.URLDecoder.decode(s, "UTF-8")
            }.getOrDefault(s)
            return ShareFile(
                fid = dec(parts[1]), name = "", size = 0,
                isDir = parts[3] == "d",
                shareFidToken = dec(parts[2]), pdirFid = dec(parts[0]),
            )
        }

        fun diagnose(code: Int, message: String): CloudPanException {
            val m = message.lowercase()
            return CloudPanException(when {
                code == 31001 || "passcode" in m || "提取码" in m || "密码" in m ->
                    CloudPanDiagnosis.NEED_EXTRACT_CODE
                code == 41006 || code == 41008 || "失效" in m || "过期" in m ||
                    "不存在" in m || "not found" in m -> CloudPanDiagnosis.SHARE_EXPIRED
                "登录" in m || "login" in m || code == 11001 || code == 31003 ->
                    CloudPanDiagnosis.CONFIG_INVALID
                "频繁" in m || "限流" in m || code == 429 -> CloudPanDiagnosis.RATE_LIMITED
                else -> CloudPanDiagnosis.NETWORK
            }, message.take(120).ifBlank { "夸克错误码 $code" })
        }

        private fun enc(value: String): String =
            URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    }
}
