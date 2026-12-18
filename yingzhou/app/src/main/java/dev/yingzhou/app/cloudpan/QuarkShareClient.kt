package dev.yingzhou.app.cloudpan

import dev.yingzhou.app.data.stringBounded
import dev.yingzhou.app.push.PushPayload
import java.io.IOException
import java.net.URLEncoder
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
 * -> 对转存件取下载直链。
 *
 * 转存目录策略（真机 capacity limit 修复）：此前每次点播都转存一份到
 * 网盘根目录且从不清理，重复点播不断堆副本，最终服务端回
 * `capacity limit[{0}]`（占位符未格式化），且被误诊成「网络连接失败」。
 * 现在统一转存到专用文件夹「映舟转存」：同名同大小已转存过直接复用
 * 不再重复占空间；转存遇容量不足时只清理该专用夹里最旧的转存件后
 * 重试一次；仍不够则报人话「网盘空间不足」并指明清理位置。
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
        /** 所属分享 ID：选文件回传必须与当前分享一致，防文件列表串台。 */
        val shareId: String = "",
    ) {
        /** 选文件回传路径：分享ID/fid/token/父目录编码进 opaque path。 */
        fun toCloudPanFile(): CloudPanFile = CloudPanFile(
            name = name,
            path = encodePath(shareId, pdirFid, fid, shareFidToken, isDir),
            size = size,
            isDir = isDir,
        )
    }

    /** 自己网盘里的条目（转存夹复用/清理用）。 */
    data class OwnFile(
        val fid: String,
        val name: String,
        val size: Long,
        val isDir: Boolean,
        val updatedAt: Long,
    )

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
            files += parseShareList(list, pdirFid, share.shareId)
            val total = data.optJSONObject("metadata")?.optInt("_total", files.size)
                ?: files.size
            if (list.length() == 0 || files.size >= total) break
            page++
        }
        return files
    }

    /** 转存一集到「映舟转存」并取下载直链（带 Cookie/客户端 UA 的请求头）。 */
    suspend fun playFile(
        share: CloudPanShare, stoken: String, file: ShareFile,
    ): PushPayload {
        val dirFid = ensureTransferDir()
        // 已转存过同名同大小：直接复用，不再堆副本占容量。
        val existing = listOwn(dirFid).firstOrNull {
            !it.isDir && it.name == file.name && (file.size <= 0 || it.size == file.size)
        }
        val savedFid = existing?.fid ?: saveWithCapacityRetry(share, stoken, file, dirFid)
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

    private suspend fun saveWithCapacityRetry(
        share: CloudPanShare, stoken: String, file: ShareFile, dirFid: String,
    ): String {
        // 容量预检（尽力而为，接口字段对不上就跳过、不挡播放）：
        // 明确不够时先清专用夹旧转存，清完仍不够直接人话报错，
        // 不再把服务端 capacity limit[{0}] 原样抛给用户。
        capacityFreeBytes()?.let { free ->
            if (file.size > 0 && free < file.size) {
                pruneOldTransfers(dirFid, file.size - free, keepName = file.name)
                val after = capacityFreeBytes()
                if (after != null && after < file.size) throw storageFull(file)
            }
        }
        return try {
            saveOnce(share, stoken, file, dirFid)
        } catch (e: CloudPanException) {
            if (e.diagnosis != CloudPanDiagnosis.STORAGE_FULL) throw e
            // 服务端报容量不足：清专用夹最旧转存（至少腾出本文件大小）后重试一次。
            val freed = pruneOldTransfers(dirFid, file.size.coerceAtLeast(1), keepName = file.name)
            if (freed <= 0) throw storageFull(file)
            try {
                saveOnce(share, stoken, file, dirFid)
            } catch (retry: CloudPanException) {
                if (retry.diagnosis == CloudPanDiagnosis.STORAGE_FULL) throw storageFull(file)
                throw retry
            }
        }
    }

    private fun storageFull(file: ShareFile): CloudPanException = CloudPanException(
        CloudPanDiagnosis.STORAGE_FULL,
        "夸克网盘剩余空间装不下「${file.name}」" +
            (if (file.size > 0) "（${formatBytes(file.size)}）" else "") +
            "。请到夸克网盘清理「$TRANSFER_DIR」里的旧转存或其它文件后重试",
    )

    private suspend fun saveOnce(
        share: CloudPanShare, stoken: String, file: ShareFile, dirFid: String,
    ): String {
        val save = call(
            "POST", "/1/clouddrive/share/sharepage/save",
            JSONObject()
                .put("fid_list", JSONArray().put(file.fid))
                .put("fid_token_list", JSONArray().put(file.shareFidToken))
                .put("to_pdir_fid", dirFid)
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
        return savedFid
    }

    /** 找或建专用转存夹；建夹失败退回根目录不挡播放（旧行为兜底）。 */
    private suspend fun ensureTransferDir(): String {
        val root = runCatching { listOwn("0") }.getOrNull() ?: return "0"
        root.firstOrNull { it.isDir && it.name == TRANSFER_DIR }?.let { return it.fid }
        val created = runCatching {
            call(
                "POST", "/1/clouddrive/file",
                JSONObject()
                    .put("pdir_fid", "0")
                    .put("file_name", TRANSFER_DIR)
                    .put("dir_path", "")
                    .put("dir_init_lock", false),
            )
        }.getOrNull()
        val fid = created?.optString("fid").orEmpty()
        if (fid.isNotBlank()) return fid
        // 并发/已存在时再列一次根目录确认。
        return runCatching { listOwn("0") }.getOrNull()
            ?.firstOrNull { it.isDir && it.name == TRANSFER_DIR }?.fid ?: "0"
    }

    private suspend fun listOwn(pdirFid: String): List<OwnFile> {
        val files = mutableListOf<OwnFile>()
        var page = 1
        while (page <= MAX_PAGES) {
            val query = "pdir_fid=${enc(pdirFid)}&_page=$page&_size=100" +
                "&_fetch_total=1&_fetch_sub_dirs=0&_sort=file_type:asc,file_name:asc"
            val data = call("GET", "/1/clouddrive/file/sort?$query", null)
            val list = data.optJSONArray("list") ?: JSONArray()
            files += parseOwnList(list)
            val total = data.optJSONObject("metadata")?.optInt("_total", files.size)
                ?: files.size
            if (list.length() == 0 || files.size >= total) break
            page++
        }
        return files
    }

    /**
     * 只清专用转存夹里最旧的媒体转存件，腾够 needBytes 为止（上限 20 个）。
     * 不碰根目录与用户其它文件；keepName 的同名件不删（可能是正在播的）。
     * 返回实际删除的总字节数（删除失败的件不计）。
     */
    private suspend fun pruneOldTransfers(
        dirFid: String, needBytes: Long, keepName: String,
    ): Long {
        if (dirFid == "0") return 0 // 退回根目录时绝不自动删用户文件
        val candidates = runCatching { listOwn(dirFid) }.getOrNull()
            ?.filter { !it.isDir && it.name != keepName }
            ?.sortedBy { it.updatedAt }
            ?: return 0
        var freed = 0L
        var removed = 0
        for (candidate in candidates) {
            if (freed >= needBytes || removed >= 20) break
            val ok = runCatching {
                call(
                    "POST", "/1/clouddrive/file/delete",
                    JSONObject()
                        .put("action_type", 2)
                        .put("filelist", JSONArray().put(candidate.fid))
                        .put("exclude_fids", JSONArray()),
                )
            }.isSuccess
            if (ok) {
                freed += candidate.size.coerceAtLeast(0)
                removed++
            }
        }
        return freed
    }

    /** 剩余容量（字节）；接口/字段对不上回 null，调用方跳过预检。 */
    private suspend fun capacityFreeBytes(): Long? {
        val data = runCatching {
            call("GET", "/1/clouddrive/member", null)
        }.getOrNull() ?: return null
        return parseCapacityFree(data)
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

        /** 专用转存夹名：复用/清理都只在这个夹里，根目录不再堆副本。 */
        const val TRANSFER_DIR = "映舟转存"

        /** 大文件下载按 UA 分档：浏览器 UA 会被限大小，须用夸克客户端 UA。 */
        const val CLIENT_UA =
            "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/112.0.0.0 Safari/537.36 " +
                "quark-cloud-drive/2.5.20 Electron/18.3.5.4 Channel/pckk_other_ch"

        fun parseShareList(
            list: JSONArray, pdirFid: String, shareId: String = "",
        ): List<ShareFile> =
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
                    shareId = shareId,
                )
            }

        fun parseOwnList(list: JSONArray): List<OwnFile> =
            (0 until list.length()).mapNotNull { i ->
                val item = list.optJSONObject(i) ?: return@mapNotNull null
                val fid = item.optString("fid")
                val name = item.optString("file_name")
                if (fid.isBlank() || name.isBlank()) return@mapNotNull null
                OwnFile(
                    fid = fid,
                    name = name,
                    size = item.optLong("size"),
                    isDir = item.optBoolean("dir"),
                    updatedAt = item.optLong("updated_at")
                        .takeIf { it > 0 } ?: item.optLong("created_at"),
                )
            }

        /**
         * member 接口容量字段各版本不一，容错解析：总容量-已用=剩余；
         * 任一字段缺失回 null（跳过预检，靠转存报错再处理）。
         */
        fun parseCapacityFree(data: JSONObject): Long? {
            fun pick(vararg keys: String): Long? =
                keys.firstNotNullOfOrNull { key ->
                    data.optLong(key, -1).takeIf { it >= 0 }
                        ?: data.optJSONObject("capacity")?.optLong(key, -1)
                            ?.takeIf { it >= 0 }
                }
            val total = pick("total_capacity", "capacity_total", "totalCapacity")
            val used = pick("use_capacity", "used_capacity", "capacity_used", "useCapacity")
            val free = pick("free_capacity", "capacity_free", "freeCapacity")
            return when {
                free != null -> free
                total != null && used != null -> (total - used).coerceAtLeast(0)
                else -> null
            }
        }

        fun formatBytes(bytes: Long): String = when {
            bytes >= 1_073_741_824L -> "%.2f GB".format(bytes / 1073741824.0)
            bytes >= 1_048_576L -> "%.1f MB".format(bytes / 1048576.0)
            else -> "%.0f KB".format(bytes / 1024.0)
        }

        fun encodePath(
            shareId: String, pdirFid: String, fid: String, token: String, isDir: Boolean,
        ): String =
            "quark:" + listOf(shareId, pdirFid, fid, token, if (isDir) "d" else "f")
                .joinToString("|") { enc(it) }

        /**
         * 解码选文件回传路径；非夸克路径返回 null。
         * 旧版 4 段路径没有分享绑定，shareId 为空——调用方必须拒绝并
         * 让用户重新打开分享，禁止拿上个分享的 fid/token 串台使用。
         */
        fun decodePath(path: String): ShareFile? {
            if (!path.startsWith("quark:")) return null
            val parts = path.removePrefix("quark:").split('|')
            fun dec(s: String) = runCatching {
                java.net.URLDecoder.decode(s, "UTF-8")
            }.getOrDefault(s)
            return when (parts.size) {
                5 -> ShareFile(
                    fid = dec(parts[2]), name = "", size = 0,
                    isDir = parts[4] == "d",
                    shareFidToken = dec(parts[3]), pdirFid = dec(parts[1]),
                    shareId = dec(parts[0]),
                )
                4 -> ShareFile(
                    fid = dec(parts[1]), name = "", size = 0,
                    isDir = parts[3] == "d",
                    shareFidToken = dec(parts[2]), pdirFid = dec(parts[0]),
                    shareId = "",
                )
                else -> null
            }
        }

        fun diagnose(code: Int, message: String): CloudPanException {
            val m = message.lowercase()
            // 服务端占位符未格式化（如 capacity limit[{0}]）绝不原样给用户。
            val clean = message.replace(Regex("""\[\{\d+}]|\{\d+}"""), "").trim()
                .trim('[', ']', ' ')
            return when {
                "capacity" in m || "空间不足" in m || "容量不足" in m ||
                    "存储空间" in m && ("不足" in m || "满" in m) ->
                    CloudPanException(
                        CloudPanDiagnosis.STORAGE_FULL,
                        "夸克网盘空间不足，转存装不下。请清理夸克网盘" +
                            "（旧转存在「$TRANSFER_DIR」文件夹）后重试",
                    )
                code == 31001 || "passcode" in m || "提取码" in m || "密码" in m ->
                    CloudPanException(CloudPanDiagnosis.NEED_EXTRACT_CODE, clean.take(120))
                code == 41006 || code == 41008 || "失效" in m || "过期" in m ||
                    "不存在" in m || "not found" in m ->
                    CloudPanException(CloudPanDiagnosis.SHARE_EXPIRED, clean.take(120))
                "登录" in m || "login" in m || code == 11001 || code == 31003 ->
                    CloudPanException(CloudPanDiagnosis.CONFIG_INVALID, clean.take(120))
                "频繁" in m || "限流" in m || code == 429 ->
                    CloudPanException(CloudPanDiagnosis.RATE_LIMITED, clean.take(120))
                else -> CloudPanException(
                    CloudPanDiagnosis.NETWORK,
                    clean.take(120).ifBlank { "夸克错误码 $code" },
                )
            }
        }

        private fun enc(value: String): String =
            URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    }
}
