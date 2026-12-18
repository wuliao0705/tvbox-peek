package dev.yingzhou.app.cloudpan

import dev.yingzhou.app.push.PushPayload

/**
 * 网盘播放解析入口（推送播放「网盘」模式）。
 *
 * 首期真可用路径：
 * 1. AList/OpenList：粘贴挂载文件路径或 AList 链接 -> 列目录选文件 -> 直链+请求头播放，
 *    同目录字幕自动匹配。AList 里挂的阿里/夸克/115/天翼/百度/UC/123 全部由此统一观看。
 * 2. WebDAV：粘贴目录路径列文件选播，文件路径带鉴权头直链播放，同目录字幕自动匹配。
 * 3. 各家分享链接：夸克/百度已登录时直连（列文件->转存「映舟转存」->取链），
 *    未登录明确引导登录（NEED_CONFIG，调用方打开登录界面），不假装能播；
 *    其余网盘识别 + 转存引导。不接破解限速/共享账号类服务。
 */
object CloudPanResolver {

    sealed interface Result {
        data class Playable(val payload: PushPayload) : Result

        /**
         * 文件列表带 shareKey（分享隔离键）：UI 只认与当前请求同一
         * shareKey 的列表，旧分享的迟到结果不得串台覆盖新分享。
         */
        data class FileList(
            val files: List<CloudPanFile>,
            val parentPath: String,
            val shareKey: String = "",
        ) : Result
    }

    /** 分享链接路由（纯判定，可单测）：直连/引导登录/转存引导三选一。 */
    enum class ShareRoute { QUARK_DIRECT, BAIDU_DIRECT, NEED_LOGIN, GUIDE }

    fun shareRoute(
        share: CloudPanShare, quarkConfigured: Boolean, baiduConfigured: Boolean,
    ): ShareRoute = when (share.provider) {
        CloudPanProvider.QUARK ->
            if (quarkConfigured) ShareRoute.QUARK_DIRECT else ShareRoute.NEED_LOGIN
        CloudPanProvider.BAIDU ->
            if (baiduConfigured) ShareRoute.BAIDU_DIRECT else ShareRoute.NEED_LOGIN
        else -> ShareRoute.GUIDE
    }

    suspend fun resolve(
        input: String,
        store: CloudPanStore,
        selectedPath: String = "",
        progress: (String) -> Unit = {},
        // 页面/调用方明示的服务（fm.pan.play type=webdav/alist）：双配置时
        // 按明示路由，不再固定 AList 优先把 WebDAV 路径喂给 AList。
        prefer: CloudPanProvider? = null,
    ): Result {
        val text = input.trim()
        require(text.isNotEmpty()) { "请粘贴网盘分享链接，或 AList/WebDAV 文件路径" }

        // 1) 各家分享链接：夸克/百度已登录时直连（列文件->转存->取链），
        // 未登录引导登录（此前百度已登录也一律「暂不支持直连需转存」，
        // 夸克未登录则被 AList 配置掩盖成转存引导，用户无从下手）。
        CloudPanLinkParser.parse(text)?.let { share ->
            when (shareRoute(
                share,
                store.isConfigured(CloudPanProvider.QUARK),
                store.isConfigured(CloudPanProvider.BAIDU),
            )) {
                ShareRoute.QUARK_DIRECT ->
                    return resolveQuarkShare(share, store, selectedPath, progress)
                ShareRoute.BAIDU_DIRECT ->
                    return resolveBaiduShare(share, store, selectedPath, progress)
                ShareRoute.NEED_LOGIN -> throw CloudPanException(
                    CloudPanDiagnosis.NEED_CONFIG,
                    "未登录${share.provider.label}：先登录${share.provider.label}" +
                        "，分享会自动转存到自己网盘「映舟转存」后播放",
                )
                ShareRoute.GUIDE -> if (selectedPath.isBlank() ||
                    selectedPath.startsWith("quark:") || selectedPath.startsWith("baidu:"))
                    throw shareDiagnosis(share, store)
            }
        }
        // 选文件回传的 opaque 路径没有对应分享链接（列表已过期/串台）：
        // 绝不拿去喂 AList/WebDAV 猜路径。
        if (selectedPath.startsWith("quark:") || selectedPath.startsWith("baidu:")) {
            throw CloudPanException(
                CloudPanDiagnosis.SHARE_EXPIRED,
                "文件列表已过期，请重新打开分享再选文件")
        }

        // 2) 明示 WebDAV 且已配置：优先 WebDAV（双配置路由，Chatflows 审计 F01/F02）。
        if (prefer == CloudPanProvider.WEBDAV &&
            store.isConfigured(CloudPanProvider.WEBDAV)) {
            return resolveWebDav(store, selectedPath.ifBlank { text }, progress)
        }

        // 3) AList 路径/链接
        if (store.isConfigured(CloudPanProvider.ALIST)) {
            val client = AListClient(store.get("alist_server"), store.get("alist_token"))
            val path = AListClient.normalizePath(selectedPath.ifBlank { text })
            progress("正在读取 AList 文件…")
            return resolveAList(client, path, progress)
        }

        // 4) WebDAV：目录列文件选播（PROPFIND），文件带鉴权头直链+同目录字幕。
        if (store.isConfigured(CloudPanProvider.WEBDAV)) {
            val path = selectedPath.ifBlank { text }
            return resolveWebDav(store, path, progress)
        }

        throw CloudPanException(
            CloudPanDiagnosis.NEED_CONFIG,
            "先点「一键配置」填 AList 服务或 WebDAV，挂载的各家网盘即可统一播放",
        )
    }

    /**
     * 夸克分享直连：根目录单媒体直接播；多文件/目录交原生选文件，
     * 选中目录下钻、选中媒体转存取链。selectedPath 为
     * QuarkShareClient.encodePath 的 opaque 路径。
     */
    private suspend fun resolveQuarkShare(
        share: CloudPanShare,
        store: CloudPanStore,
        selectedPath: String,
        progress: (String) -> Unit,
    ): Result {
        val client = QuarkShareClient(store.get("quark_cookie"))
        progress("正在读取夸克分享…")
        val stoken = client.stoken(share)
        val picked = QuarkShareClient.decodePath(selectedPath)
        if (picked != null && picked.shareId != share.shareId) throw CloudPanException(
            CloudPanDiagnosis.SHARE_EXPIRED,
            "所选文件属于另一个分享，文件列表已过期，请重新打开当前分享选文件")
        if (picked != null && !picked.isDir) {
            // 选文件回传只带 fid/token，文件名从父目录列表补回。
            val siblings = client.list(share, stoken, picked.pdirFid)
            val file = siblings.firstOrNull { it.fid == picked.fid }
                ?: throw CloudPanException(
                    CloudPanDiagnosis.SHARE_EXPIRED, "所选文件已不在分享中，请重新打开分享")
            progress("正在转存并取播放直链…")
            return Result.Playable(client.playFile(share, stoken, file))
        }
        val pdir = picked?.fid ?: "0"
        val files = client.list(share, stoken, pdir)
        val media = files.filter {
            it.isDir || CloudPanFile(it.name, it.fid).isMedia
        }
        if (media.isEmpty()) throw CloudPanException(
            CloudPanDiagnosis.NO_MEDIA, "夸克分享里没有可播放的视频/音频")
        if (media.size == 1 && !media.first().isDir) {
            progress("正在转存并取播放直链…")
            return Result.Playable(client.playFile(share, stoken, media.first()))
        }
        // 根目录只有一个文件夹：直接下钻，不让用户多点一层。
        if (picked == null && media.size == 1 && media.first().isDir) {
            return resolveQuarkShare(
                share, store, media.first().toCloudPanFile().path, progress)
        }
        return Result.FileList(
            media.map { it.toCloudPanFile() },
            if (pdir == "0") share.titleHint.ifBlank { "夸克分享" } else "夸克分享",
            share.cacheKey(),
        )
    }

    /**
     * 百度分享直连：与夸克同构——根目录单媒体直接转存播；多文件/目录
     * 交原生选文件，选中目录下钻、选中媒体转存取 dlink。
     * selectedPath 为 BaiduShareClient.encodePath 的 opaque 路径，
     * 且必须绑定当前分享，旧分享列表不得串台复用。
     */
    private suspend fun resolveBaiduShare(
        share: CloudPanShare,
        store: CloudPanStore,
        selectedPath: String,
        progress: (String) -> Unit,
    ): Result {
        val client = BaiduShareClient(store.get("baidu_cookie"))
        progress("正在读取百度分享…")
        val session = client.openSession(share)
        val picked = BaiduShareClient.decodePath(selectedPath)
        if (picked != null && picked.shareId != share.shareId) throw CloudPanException(
            CloudPanDiagnosis.SHARE_EXPIRED,
            "所选文件属于另一个分享，文件列表已过期，请重新打开当前分享选文件")
        if (picked != null && !picked.isDir) {
            // 回传只带 fsId/路径，文件名与大小从父目录列表补回并核对仍在分享中。
            val siblings = client.list(session, picked.parentDir)
            val file = siblings.firstOrNull { it.fsId == picked.fsId }
                ?: throw CloudPanException(
                    CloudPanDiagnosis.SHARE_EXPIRED, "所选文件已不在分享中，请重新打开分享")
            progress("正在转存并取播放直链…")
            return Result.Playable(client.playFile(session, file))
        }
        val dir = picked?.path ?: "/"
        val files = client.list(session, dir)
        val media = files.filter {
            it.isDir || CloudPanFile(it.name, it.fsId).isMedia
        }
        if (media.isEmpty()) throw CloudPanException(
            CloudPanDiagnosis.NO_MEDIA, "百度分享里没有可播放的视频/音频")
        if (media.size == 1 && !media.first().isDir) {
            progress("正在转存并取播放直链…")
            return Result.Playable(client.playFile(session, media.first()))
        }
        if (picked == null && media.size == 1 && media.first().isDir) {
            return resolveBaiduShare(
                share, store, media.first().toCloudPanFile().path, progress)
        }
        return Result.FileList(
            media.map { it.toCloudPanFile() },
            if (dir == "/") share.titleHint.ifBlank { "百度分享" } else "百度分享",
            share.cacheKey(),
        )
    }

    private suspend fun resolveAList(
        client: AListClient,
        path: String,
        progress: (String) -> Unit,
    ): Result {
        // 先按文件取直链；是目录或取链失败时退回列目录。
        val link = runCatching { client.link(path) }.getOrNull()
        val name = path.substringAfterLast('/')
        val probe = CloudPanFile(name, path)
        if (link != null && (probe.isMedia || '.' in name)) {
            val subtitle = matchSubtitle(client, path, name)
            return Result.Playable(
                PushPayload(link.first, name, name.substringAfterLast('.', ""), link.second,
                    subtitle = subtitle)
            )
        }
        progress("正在列出目录文件…")
        val files = client.list(path)
        val media = files.filter { it.isMedia || it.isDir }
        if (media.isEmpty()) throw CloudPanException(CloudPanDiagnosis.NO_MEDIA, path)
        if (media.size == 1 && media.first().isMedia) {
            return resolveAList(client, media.first().path, progress)
        }
        return Result.FileList(media, path)
    }

    private suspend fun resolveWebDav(
        store: CloudPanStore,
        rawPath: String,
        progress: (String) -> Unit,
    ): Result {
        val server = store.get("webdav_server")
        val user = store.get("webdav_username")
        val pass = store.get("webdav_password")
        val path = AListClient.normalizePath(rawPath)
        val name = path.trimEnd('/').substringAfterLast('/')
        val probe = CloudPanFile(name, path)
        // 明确是媒体文件：直接播，不先 PROPFIND（部分服务不支持浏览也不能挡播放）；
        // 字幕匹配尽力而为，列父目录失败不挡正片。
        if (probe.isMedia) {
            val (url, headers) = WebDavLink.build(server, user, pass, path)
            val subtitle = runCatching {
                val parent = path.substringBeforeLast('/', "/").ifBlank { "/" }
                val siblings = WebDavClient(server, user, pass).list(parent)
                SubtitleMatcher.match(name, siblings)?.let { sub ->
                    WebDavLink.build(server, user, pass, sub.path).first
                }.orEmpty()
            }.getOrDefault("")
            return Result.Playable(
                PushPayload(url, name, name.substringAfterLast('.', ""), headers,
                    subtitle = subtitle))
        }
        progress("正在读取 WebDAV 目录…")
        val files = WebDavClient(server, user, pass).list(path)
        val media = files.filter { it.isMedia || it.isDir }
        if (media.isEmpty()) throw CloudPanException(CloudPanDiagnosis.NO_MEDIA, path)
        if (media.size == 1 && media.first().isMedia)
            return resolveWebDav(store, media.first().path, progress)
        return Result.FileList(media, path)
    }

    private suspend fun matchSubtitle(client: AListClient, path: String, videoName: String): String {
        val parent = path.substringBeforeLast('/', "/").ifBlank { "/" }
        val siblings = runCatching { client.list(parent) }.getOrNull() ?: return ""
        val subtitle = SubtitleMatcher.match(videoName, siblings) ?: return ""
        return runCatching { client.link(subtitle.path).first }.getOrDefault("")
    }

    /** 分享链接诊断：按配置状态给转存引导步骤（不假装免登录直连）。 */
    fun shareDiagnosis(share: CloudPanShare, store: CloudPanStore): CloudPanException {
        val configured = store.isConfigured(share.provider)
        val alistConfigured = store.isConfigured(CloudPanProvider.ALIST)
        val steps = CloudPanTransferGuide.steps(share, configured, alistConfigured)
            .joinToString("\n")
        return CloudPanException(
            if (!configured && !alistConfigured) CloudPanDiagnosis.NEED_CONFIG
            else CloudPanDiagnosis.UNSUPPORTED_DIRECT,
            steps,
        )
    }

}
