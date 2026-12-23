package dev.yingzhou.app.player

/**
 * 连续前缀下载的响应追加校验纯逻辑。
 * 思路参考 rawritude/drydock（分段可续传、HTTPS 优先），只借鉴口径，不复制代码。
 * 只判断「本次响应数据能不能安全追加到已有文件」，不发请求、不写文件、
 * 不做分片调度（仍归 SegmentedDownloadPlanner / DownloadTaskQueue）。
 */
object ResumeAppendGate {

    // 强 ETag：带引号且不以 W/ 开头，只接受保守 ASCII 形式
    private val strongEtag = Regex("\"[!#-~]*\"")

    data class Entity(
        val resourceKey: String,
        val etag: String?,
        val identityEncoded: Boolean,
    )

    data class LocalPrefix(
        val entity: Entity,
        val savedBytes: Long,
        val totalBytes: Long,
    )

    data class ContentRange(
        val first: Long,
        val lastInclusive: Long,
        val total: Long,
    )

    data class ResponsePart(
        val statusCode: Int,
        val entity: Entity,
        val range: ContentRange?,
        val contentLength: Long?,
        val stagedBytes: Long,
    )

    enum class Decision {
        APPEND,
        FRESH_ONLY,
        VERIFY_LOCAL,
        HOLD,
    }

    /**
     * 规则：资源身份不一致禁止追加；只有 206 进追加校验，200 只能全新下载，
     * 416 先核验本地状态；本地前缀必须未完成且为正；强 ETag 必须一致且
     * 表示未编码（弱/缺失 ETag 不授权追加）；Content-Range 起止与总长必须
     * 与本地严格对齐；实际暂存字节数必须等于预期剩余量，声明长度不一致同样拦。
     */
    fun decide(local: LocalPrefix, response: ResponsePart): Decision {
        val original = local.entity
        val received = response.entity
        if (original.resourceKey.isBlank() ||
            original.resourceKey != received.resourceKey
        ) {
            return Decision.HOLD
        }
        when (response.statusCode) {
            200 -> return Decision.FRESH_ONLY
            416 -> return Decision.VERIFY_LOCAL
            206 -> Unit
            else -> return Decision.HOLD
        }
        if (local.savedBytes <= 0L || local.totalBytes <= local.savedBytes) {
            return Decision.HOLD
        }
        if (!original.identityEncoded || !received.identityEncoded ||
            !strongEtag.matches(original.etag.orEmpty()) ||
            original.etag != received.etag
        ) {
            return Decision.FRESH_ONLY
        }
        val range = response.range ?: return Decision.HOLD
        if (range.first != local.savedBytes ||
            range.total != local.totalBytes ||
            range.lastInclusive != local.totalBytes - 1L
        ) {
            return Decision.HOLD
        }
        val expectedBytes = local.totalBytes - local.savedBytes
        if (response.stagedBytes != expectedBytes) return Decision.HOLD
        val declared = response.contentLength
        if (declared != null && declared != expectedBytes) return Decision.HOLD
        return Decision.APPEND
    }
}
