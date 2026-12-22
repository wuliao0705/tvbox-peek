package dev.yingzhou.app.reader

/**
 * 本地容器导入预检纯逻辑：漫画压缩包/PDF/图片/视频进入阅读流程前的安全准入。
 * 思路参考 Zo-Live/ZViewer（本地多格式统一浏览）与 GlassPlayer 本地媒体库，
 * 只借鉴口径，不复制代码。不解压、不排页序（页序归 ComicPageIndexer）。
 */
object LocalContainerPreflight {

    enum class Kind { COMIC_ARCHIVE, PDF, IMAGE, VIDEO, UNKNOWN }
    enum class RejectReason {
        TYPE_CONFLICT, UNKNOWN_TYPE, ENCRYPTED, SCAN_FAILED, TOO_MANY_ENTRIES,
        TOO_LARGE, RATIO_TOO_HIGH, UNSAFE_PATH, DUPLICATE_PATH,
    }

    data class Entry(val path: String, val sizeBytes: Long)
    data class Limits(
        val maxEntries: Int = 5_000,
        val maxTotalBytes: Long = 2L * 1024 * 1024 * 1024,
        val maxRatio: Double = 100.0,
    )

    sealed interface Result {
        data class Accept(val kind: Kind, val entries: List<Entry>) : Result
        data class Reject(val reason: RejectReason) : Result
        data class Uncertain(val reason: RejectReason) : Result
    }

    private fun byExtension(name: String): Kind = when (name.substringAfterLast('.', "").lowercase()) {
        "cbz", "zip", "cbr", "rar", "cb7", "7z", "epub" -> Kind.COMIC_ARCHIVE
        "pdf" -> Kind.PDF
        "jpg", "jpeg", "png", "webp", "gif", "avif" -> Kind.IMAGE
        "mp4", "mkv", "webm", "mov", "avi" -> Kind.VIDEO
        else -> Kind.UNKNOWN
    }

    private fun byMime(mime: String?): Kind = when {
        mime == null -> Kind.UNKNOWN
        mime == "application/pdf" -> Kind.PDF
        mime.startsWith("image/") -> Kind.IMAGE
        mime.startsWith("video/") -> Kind.VIDEO
        mime.contains("zip") || mime.contains("rar") || mime.contains("7z") ||
            mime.contains("epub") || mime.contains("comic") -> Kind.COMIC_ARCHIVE
        else -> Kind.UNKNOWN
    }

    private fun bySignature(sig: String?): Kind = when (sig?.uppercase()) {
        "PK", "RAR", "7Z" -> Kind.COMIC_ARCHIVE
        "PDF" -> Kind.PDF
        "JPEG", "PNG", "WEBP", "GIF" -> Kind.IMAGE
        "MP4", "MKV", "WEBM" -> Kind.VIDEO
        else -> Kind.UNKNOWN
    }

    /**
     * 规则：类型判定签名 > MIME > 扩展名，强线索冲突返回 Uncertain 不盲信扩展名；
     * 加密/扫描失败各自拒绝（无法检查不等于安全）；条目数/总量/压缩比超限拒绝，
     * 溢出按拒绝；绝对路径、穿越、NUL、规范化重复路径拒绝。
     */
    fun check(
        fileName: String,
        mime: String? = null,
        signature: String? = null,
        entries: List<Entry> = emptyList(),
        compressedBytes: Long = 0L,
        encrypted: Boolean = false,
        scanFailed: Boolean = false,
        limits: Limits = Limits(),
    ): Result {
        if (encrypted) return Result.Reject(RejectReason.ENCRYPTED)
        if (scanFailed) return Result.Reject(RejectReason.SCAN_FAILED)
        val sigKind = bySignature(signature)
        val mimeKind = byMime(mime)
        val extKind = byExtension(fileName)
        if (sigKind != Kind.UNKNOWN && mimeKind != Kind.UNKNOWN && sigKind != mimeKind) {
            return Result.Uncertain(RejectReason.TYPE_CONFLICT)
        }
        val kind = listOf(sigKind, mimeKind, extKind).firstOrNull { it != Kind.UNKNOWN } ?: Kind.UNKNOWN
        if (kind == Kind.UNKNOWN) return Result.Reject(RejectReason.UNKNOWN_TYPE)
        if (sigKind == Kind.UNKNOWN && mimeKind == Kind.UNKNOWN && extKind != Kind.UNKNOWN &&
            entries.isEmpty() && kind == Kind.COMIC_ARCHIVE
        ) {
            // 只有扩展名线索的压缩包且无条目元数据：无法预检，不当安全
            return Result.Uncertain(RejectReason.SCAN_FAILED)
        }
        if (entries.size > limits.maxEntries.coerceAtLeast(1)) {
            return Result.Reject(RejectReason.TOO_MANY_ENTRIES)
        }
        val seen = HashSet<String>()
        var total = 0L
        for (e in entries) {
            val p = e.path.replace('\\', '/')
            if (p.contains('\u0000') || p.startsWith("/") || p.matches(Regex("^[A-Za-z]:.*")) ||
                p.split('/').any { it == ".." }
            ) return Result.Reject(RejectReason.UNSAFE_PATH)
            val normalized = p.split('/').filter { it.isNotEmpty() && it != "." }.joinToString("/").lowercase()
            if (normalized.isEmpty() || !seen.add(normalized)) {
                return Result.Reject(RejectReason.DUPLICATE_PATH)
            }
            if (e.sizeBytes < 0 || total > Long.MAX_VALUE - e.sizeBytes) {
                return Result.Reject(RejectReason.TOO_LARGE)
            }
            total += e.sizeBytes
        }
        if (total > limits.maxTotalBytes) return Result.Reject(RejectReason.TOO_LARGE)
        if (compressedBytes > 0 && total > 0 &&
            total.toDouble() / compressedBytes.toDouble() > limits.maxRatio
        ) return Result.Reject(RejectReason.RATIO_TOO_HIGH)
        return Result.Accept(kind, entries)
    }
}
