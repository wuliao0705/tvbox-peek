package dev.yingzhou.app.push

import kotlinx.coroutines.*
import java.io.File
data class TorrentMedia(val index: Int, val name: String, val size: Long, val offset: Long)

/** Session and HTTP server are transferred to a PlaybackSource lease, never tied to a sheet. */
class TorrentLease private constructor(private val manager: Any, val info: Any, val handle: Any, val directory: File) : AutoCloseable {
    @Volatile var closed = false; private set
    private var server: TorrentRangeServer? = null
    val files: List<TorrentMedia>
    private val pieceLength = (TorrentNative.call(info, "pieceLength") as Number).toLong()
    init {
        val storage = TorrentNative.call(info, "files")!!
        files = (0 until (TorrentNative.call(storage, "numFiles") as Number).toInt()).map { i ->
            TorrentMedia(i, TorrentNative.call(storage, "filePath", i) as String,
                (TorrentNative.call(storage, "fileSize", i) as Number).toLong(), (TorrentNative.call(storage, "fileOffset", i) as Number).toLong())
        }.filter { it.size > 0 && Regex("(?i)\\.(mp4|mkv|m4v|webm|mov|mp3|m4a|aac|flac|ogg|wav)$").containsMatchIn(it.name) }
    }
    fun select(file: TorrentMedia): String {
        check(!closed)
        val count = (TorrentNative.call(info, "numFiles") as Number).toInt()
        val priorityType = TorrentNative.type("Priority")
        val priorities = java.lang.reflect.Array.newInstance(priorityType, count)
        (0 until count).forEach { java.lang.reflect.Array.set(priorities, it, TorrentNative.constant("Priority", if (it == file.index) "DEFAULT" else "IGNORE")) }
        TorrentNative.call(handle, "prioritizeFiles", priorities)
        TorrentNative.call(handle, "setFlags", TorrentNative.constant("TorrentFlags", "SEQUENTIAL_DOWNLOAD"))
        TorrentNative.call(handle, "unsetFlags", TorrentNative.constant("TorrentFlags", "UPLOAD_MODE"))
        TorrentNative.call(handle, "resume")
        val path = File(directory, file.name).canonicalFile
        require(path.path.startsWith(directory.canonicalPath + File.separator)) { "种子文件路径无效" }
        server?.close()
        return TorrentRangeServer(this, file, path).also { server = it }.url
    }
    /** Prioritize the requested piece; never expose unverified sparse bytes. */
    fun awaitPiece(absoluteOffset: Long, timeoutMs: Long = 18_000) {
        val piece = (absoluteOffset / pieceLength).toInt()
        TorrentNative.call(handle, "setPieceDeadline", piece, 0)
        val end = System.nanoTime() + timeoutMs * 1_000_000
        while (!closed && System.nanoTime() < end) {
            if (TorrentNative.call(handle, "havePiece", piece) == true) return
            Thread.sleep(80) // only bounded HTTP worker threads; never Android main thread
        }
        check(!closed) { "磁力会话已停止" }; error("等待下载片段超时，当前资源可能没有可用做种者")
    }
    fun bytesUntilPieceEnd(absoluteOffset: Long): Long = pieceLength - absoluteOffset % pieceLength
    fun progressText(): String {
        val status = TorrentNative.call(handle, "status")!!
        val pct = ((TorrentNative.call(status, "progress") as Number).toFloat() * 100).toInt()
        return "已下载 $pct% · ${(TorrentNative.call(status, "downloadPayloadRate") as Number).toInt() / 1024} KB/s · ${TorrentNative.call(status, "numPeers")} 个连接"
    }
    @Synchronized override fun close() {
        if (closed) return; closed = true; server?.close(); server = null
        try { TorrentNative.call(manager, "stop") } finally { directory.deleteRecursively() }
    }
    suspend fun awaitReady(offset: Long, progress: (String) -> Unit) = withTimeout(18_000) {
        val piece = (offset / pieceLength).toInt()
        TorrentNative.call(handle, "setPieceDeadline", piece, 0)
        while (!closed && TorrentNative.call(handle, "havePiece", piece) != true) {
            ensureActive(); progress(progressText()); delay(250)
        }
        check(!closed) { "磁力会话已停止" }
    }
    companion object {
        suspend fun open(input: String, root: File, progress: (String) -> Unit): TorrentLease = withContext(Dispatchers.IO) {
            var manager: Any? = null
            var ownedDir: File? = null
            try {
                manager = try { TorrentNative.create("SessionManager") } catch (e: Throwable) {
                    throw IllegalStateException("此构建未打包 ARM64 磁力引擎，请安装包含 libtorrent4j 的构建", e)
                }
                TorrentNative.call(manager, "start")
                val dir = File(root, java.util.UUID.randomUUID().toString()).apply { check(mkdirs()) { "无法创建磁力缓存目录" } }
                ownedDir = dir
                val hash: Any
                val info: Any
                if (input.startsWith("magnet:")) {
                    val params = TorrentNative.static("AddTorrentParams", "parseMagnetUri", input)
                    hash = TorrentNative.call(TorrentNative.call(params, "getInfoHashes")!!, "getBest")!!
                    val flags = TorrentNative.call(TorrentNative.constant("TorrentFlags", "SEQUENTIAL_DOWNLOAD"),
                        "or_", TorrentNative.constant("TorrentFlags", "UPLOAD_MODE"))!!
                    TorrentNative.call(manager, "download", input, dir, flags)
                    progress("正在查找做种者与文件列表（最多 60 秒）…")
                    info = withTimeout(60_000) {
                        var found: Any? = null
                        while (found == null) {
                            ensureActive(); val h = TorrentNative.call(manager, "find", hash)
                            if (h != null && TorrentNative.call(h, "isValid") == true) found = TorrentNative.call(h, "torrentFile")
                            if (found == null) delay(200)
                        }; found
                    }
                } else {
                    info = TorrentNative.create("TorrentInfo", File(input))
                    hash = TorrentNative.call(info, "infoHash")!!
                    TorrentNative.call(manager, "download", info, dir)
                }
                val handle = withTimeout(8_000) {
                    var h: Any? = null
                    while (h == null) { ensureActive(); val candidate = TorrentNative.call(manager, "find", hash)
                        if (candidate != null && TorrentNative.call(candidate, "isValid") == true) h = candidate else delay(100) }; h
                }
                TorrentLease(manager, info, handle, dir).also { require(it.files.isNotEmpty()) { "种子中没有可播放的视频或音频文件" } }
            } catch (e: Throwable) {
                if (manager != null) runCatching { TorrentNative.call(manager, "stop") }
                ownedDir?.deleteRecursively(); throw e
            }
        }
    }
}
