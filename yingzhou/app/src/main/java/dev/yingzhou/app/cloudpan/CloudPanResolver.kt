package dev.yingzhou.app.cloudpan

import dev.yingzhou.app.push.PushPayload

/**
 * 网盘播放解析入口（推送播放「网盘」模式）。
 *
 * 首期真可用路径：
 * 1. AList/OpenList：粘贴挂载文件路径或 AList 链接 -> 列目录选文件 -> 直链+请求头播放，
 *    同目录字幕自动匹配。AList 里挂的阿里/夸克/115/天翼/百度/UC/123 全部由此统一观看。
 * 2. WebDAV：粘贴文件路径 -> 带鉴权头直链播放。
 * 3. 各家分享链接：自动识别网盘/提取码/标题；已一键配置凭据时给出转存引导，
 *    未配置时明确提示先配置。直连分享解析（转存->取链）为分期工程，
 *    见交付报告，不假装支持、不接破解限速/共享账号类服务。
 */
object CloudPanResolver {

    sealed interface Result {
        data class Playable(val payload: PushPayload) : Result
        data class FileList(val files: List<CloudPanFile>, val parentPath: String) : Result
    }

    suspend fun resolve(
        input: String,
        store: CloudPanStore,
        selectedPath: String = "",
        progress: (String) -> Unit = {},
    ): Result {
        val text = input.trim()
        require(text.isNotEmpty()) { "请粘贴网盘分享链接，或 AList/WebDAV 文件路径" }

        // 1) 各家分享链接：识别 + 诊断引导
        CloudPanLinkParser.parse(text)?.let { share ->
            throw shareDiagnosis(share, store)
        }

        // 2) AList 路径/链接
        if (store.isConfigured(CloudPanProvider.ALIST)) {
            val client = AListClient(store.get("alist_server"), store.get("alist_token"))
            val path = AListClient.normalizePath(selectedPath.ifBlank { text })
            progress("正在读取 AList 文件…")
            return resolveAList(client, path, progress)
        }

        // 3) WebDAV 路径
        if (store.isConfigured(CloudPanProvider.WEBDAV)) {
            val path = selectedPath.ifBlank { text }
            val (url, headers) = WebDavLink.build(
                store.get("webdav_server"), store.get("webdav_username"),
                store.get("webdav_password"), path,
            )
            val name = path.substringAfterLast('/')
            return Result.Playable(PushPayload(url, name, name.substringAfterLast('.', ""), headers))
        }

        throw CloudPanException(
            CloudPanDiagnosis.NEED_CONFIG,
            "先点「一键配置」填 AList 服务或 WebDAV，挂载的各家网盘即可统一播放",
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
