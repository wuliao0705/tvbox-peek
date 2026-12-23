package dev.yingzhou.app.push

import dev.yingzhou.app.cloudpan.CloudPanFile
import dev.yingzhou.app.cloudpan.SubtitleMatcher
import kotlinx.coroutines.*
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class TorrentMedia(val index: Int, val name: String, val size: Long, val offset: Long)

/**
 * 磁力/种子会话租约：边下边播的唯一持有者，交给 PlaybackService 生命周期，
 * 不绑推送面板。下载目录按 infohash 命名并在关播后保留为缓存（重开复用 piece、
 * 断点续播），超配额由 [TorrentCacheManager] 淘汰；同资源并发打开时第二路用
 * 临时目录，关播即删，互不干扰。
 */
class TorrentLease private constructor(
    private val manager: Any, val info: Any, val handle: Any, val directory: File,
    private val keepCache: Boolean,
) : AutoCloseable {
    @Volatile var closed = false; private set
    private val servers = mutableListOf<TorrentRangeServer>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var statusJob: Job? = null
    private var deadlineWindow: IntRange = IntRange.EMPTY
    val files: List<TorrentMedia>
    val subtitleFiles: List<TorrentMedia>
    private val pieceLength = (TorrentNative.call(info, "pieceLength") as Number).toLong()
    private val numPieces = runCatching { (TorrentNative.call(info, "numPieces") as Number).toInt() }.getOrDefault(0)

    init {
        val storage = TorrentNative.call(info, "files")!!
        val all = (0 until (TorrentNative.call(storage, "numFiles") as Number).toInt()).map { i ->
            TorrentMedia(i, TorrentNative.call(storage, "filePath", i) as String,
                (TorrentNative.call(storage, "fileSize", i) as Number).toLong(),
                (TorrentNative.call(storage, "fileOffset", i) as Number).toLong())
        }.filter { it.size > 0 }
        files = all.filter { MEDIA_EXT.containsMatchIn(it.name) }
        subtitleFiles = all.filter { SUBTITLE_EXT.containsMatchIn(it.name) }
    }

    /** 同目录字幕匹配：与 AList 共用同一套打分（同名>集数>中文）。 */
    fun matchedSubtitle(file: TorrentMedia): TorrentMedia? {
        val dir = file.name.substringBeforeLast('/', "")
        val siblings = subtitleFiles.filter { it.name.substringBeforeLast('/', "") == dir }
        if (siblings.isEmpty()) return null
        val hit = SubtitleMatcher.match(
            file.name.substringAfterLast('/'),
            siblings.map { CloudPanFile(it.name.substringAfterLast('/'), it.name, it.size) },
        ) ?: return null
        return siblings.firstOrNull { it.name == hit.path }
    }

    fun select(file: TorrentMedia): String {
        check(!closed)
        val subtitle = matchedSubtitle(file)
        val count = (TorrentNative.call(info, "numFiles") as Number).toInt()
        val priorityType = TorrentNative.type("Priority")
        val priorities = java.lang.reflect.Array.newInstance(priorityType, count)
        (0 until count).forEach {
            java.lang.reflect.Array.set(priorities, it, TorrentNative.constant(
                "Priority", if (it == file.index || it == subtitle?.index) "DEFAULT" else "IGNORE"))
        }
        TorrentNative.call(handle, "prioritizeFiles", priorities)
        TorrentNative.call(handle, "setFlags", TorrentNative.constant("TorrentFlags", "SEQUENTIAL_DOWNLOAD"))
        TorrentNative.call(handle, "unsetFlags", TorrentNative.constant("TorrentFlags", "UPLOAD_MODE"))
        TorrentNative.call(handle, "resume")
        // 预取尾部 piece：mp4 的 moov 常在文件尾，ExoPlayer 开播先读尾部索引。
        if (file.size > pieceLength) {
            val tailPiece = ((file.offset + file.size - 1) / pieceLength).toInt()
            runCatching { TorrentNative.call(handle, "setPieceDeadline", tailPiece, 0) }
        }
        runCatching { TorrentNative.call(handle, "forceReannounce") }
        runCatching { TorrentNative.call(handle, "forceDHTAnnounce") }
        val url = serve(file)
        startStatusPolling()
        return url
    }

    /** 已匹配字幕的本地 Range 地址（字幕文件与视频同等优先下载）。 */
    fun subtitleUrl(file: TorrentMedia): String? {
        if (closed) return null
        val subtitle = matchedSubtitle(file) ?: return null
        return runCatching { serve(subtitle) }.getOrNull()
    }

    private fun serve(file: TorrentMedia): String {
        val path = File(directory, file.name).canonicalFile
        require(path.path.startsWith(directory.canonicalPath + File.separator)) { "种子文件路径无效" }
        return TorrentRangeServer(this, file, path).also { servers += it }.url
    }

    /**
     * 优先下载请求位置的 piece 窗口（当前片立即、后续片递增期限），
     * seek 时清掉旧窗口 deadline，避免旧位置继续抢带宽。永不暴露未校验字节。
     */
    fun awaitPiece(absoluteOffset: Long, timeoutMs: Long = 18_000) {
        val piece = (absoluteOffset / pieceLength).toInt()
        prioritizeWindow(piece)
        val end = System.nanoTime() + timeoutMs * 1_000_000
        while (!closed && System.nanoTime() < end) {
            if (TorrentNative.call(handle, "havePiece", piece) == true) return
            Thread.sleep(80) // only bounded HTTP worker threads; never Android main thread
        }
        check(!closed) { "磁力会话已停止" }; error("等待下载片段超时，当前资源可能没有可用做种者")
    }

    @Synchronized
    private fun prioritizeWindow(piece: Int) {
        // 播放头前 ~24MB 时间关键窗（学 streamlet）：deadline 压过 rarest-first，
        // 多 peer 并行填窗；seek 时旧窗 deadline 清除不抢带宽。
        val windowPieces = (24L * 1024 * 1024 / maxOf(1L, pieceLength)).toInt().coerceIn(4, 64)
        val window = piece..minOf(piece + windowPieces - 1, maxOf(piece, numPieces - 1))
        if (window == deadlineWindow) return
        deadlineWindow.filter { it !in window }.forEach {
            runCatching { TorrentNative.call(handle, "resetPieceDeadline", it) }
        }
        window.forEachIndexed { i, p ->
            runCatching { TorrentNative.call(handle, "setPieceDeadline", p, i * 250) }
        }
        deadlineWindow = window
    }

    fun bytesUntilPieceEnd(absoluteOffset: Long): Long = pieceLength - absoluteOffset % pieceLength

    fun status(): TorrentStatus = runCatching {
        val s = TorrentNative.call(handle, "status")!!
        fun num(method: String): Long =
            runCatching { (TorrentNative.call(s, method) as Number).toLong() }.getOrDefault(0)
        TorrentStatus(
            progress = runCatching { (TorrentNative.call(s, "progress") as Number).toFloat() }.getOrDefault(0f),
            downloadRate = num("downloadPayloadRate"),
            peers = num("numPeers").toInt(),
            seeds = num("numSeeds").toInt(),
            finished = runCatching { TorrentNative.call(s, "isFinished") == true }.getOrDefault(false),
        )
    }.getOrDefault(TorrentStatus())

    fun progressText(): String = status().text()

    private fun startStatusPolling() {
        if (statusJob?.isActive == true) return
        statusJob = scope.launch {
            while (!closed) {
                TorrentStatusBus.publish(progressText())
                delay(1_000)
            }
        }
    }

    @Synchronized override fun close() {
        if (closed) return; closed = true
        statusJob?.cancel(); scope.cancel()
        servers.forEach { runCatching { it.close() } }; servers.clear()
        TorrentStatusBus.clear()
        try { TorrentNative.call(manager, "stop") } catch (_: Throwable) { }
        activeDirs.remove(directory.name)
        if (!keepCache) directory.deleteRecursively()
        else runCatching { TorrentCacheManager.evict(directory.parentFile!!, activeDirs.toSet()) }
    }

    suspend fun awaitReady(offset: Long, progress: (String) -> Unit) = withTimeout(18_000) {
        val piece = (offset / pieceLength).toInt()
        prioritizeWindow(piece)
        while (!closed && TorrentNative.call(handle, "havePiece", piece) != true) {
            ensureActive(); progress(progressText()); delay(250)
        }
        check(!closed) { "磁力会话已停止" }
    }

    companion object {
        private val MEDIA_EXT = Regex("(?i)\\.(mp4|mkv|m4v|webm|mov|ts|m2ts|mp3|m4a|aac|flac|ogg|wav)$")
        private val SUBTITLE_EXT = Regex("(?i)\\.(srt|ass|ssa|vtt|sub|smi)$")
        private val activeDirs: MutableSet<String> = ConcurrentHashMap.newKeySet()

        /** 正在播放/下载的缓存目录名（清理与淘汰时跳过）。 */
        fun activeCacheNames(): Set<String> = activeDirs.toSet()

        /**
         * [input] 为合法 magnet 链接，或本地 .torrent 文件路径（导入时已复制到私有目录）。
         * [root] 为磁力缓存根目录（cacheDir/push-torrent）。
         */
        suspend fun open(input: String, root: File, progress: (String) -> Unit): TorrentLease = withContext(Dispatchers.IO) {
            val magnet = if (input.startsWith("magnet:", true)) {
                MagnetLink.parse(input) ?: error(MagnetLink.errorMessage(input))
            } else null
            var manager: Any? = null
            var dir: File? = null
            var keep = false
            try {
                manager = try { TorrentNative.create("SessionManager") } catch (e: Throwable) {
                    throw IllegalStateException("此构建未打包 ARM64 磁力引擎，请安装包含 libtorrent4j 的构建", e)
                }
                startSession(manager)
                check(root.mkdirs() || root.isDirectory) { "无法创建磁力缓存目录" }
                val hash: Any
                val info: Any
                if (magnet != null) {
                    // 无 tr 的磁力只靠 DHT，UDP 被拦就 0 连接：补公共 tracker 双路找 peer。
                    val enriched = MagnetLink.withPublicTrackers(input)
                    val params = TorrentNative.static("AddTorrentParams", "parseMagnetUri", enriched)
                    hash = TorrentNative.call(TorrentNative.call(params, "getInfoHashes")!!, "getBest")!!
                    val claimed = claimDir(root, magnet.cacheKey)
                    dir = claimed.first; keep = claimed.second
                    // 不再带 UPLOAD_MODE：它会让 torrent 不请求数据，元数据交换也受影响。
                    val flags = TorrentNative.constant("TorrentFlags", "SEQUENTIAL_DOWNLOAD")
                    TorrentNative.call(manager, "download", enriched, dir, flags)
                    progress("正在查找做种者与文件列表（tracker+DHT，最多 120 秒）…")
                    info = awaitMetadata(manager, hash, progress)
                } else {
                    val torrentFile = File(input)
                    require(torrentFile.isFile) { "种子文件不存在，请重新导入 .torrent" }
                    info = try { TorrentNative.create("TorrentInfo", torrentFile) } catch (e: Throwable) {
                        throw IllegalArgumentException("种子文件损坏或不是有效的 .torrent", e)
                    }
                    hash = TorrentNative.call(info, "infoHash")!!
                    val claimed = claimDir(root, sanitize(hash.toString()))
                    dir = claimed.first; keep = claimed.second
                    TorrentNative.call(manager, "download", info, dir)
                }
                val handle = withTimeout(8_000) {
                    var h: Any? = null
                    while (h == null) { ensureActive(); val candidate = TorrentNative.call(manager, "find", hash)
                        if (candidate != null && TorrentNative.call(candidate, "isValid") == true) h = candidate else delay(100) }; h
                }
                // .torrent 自带 tracker 可能已失效，补公共 tracker 提高找 peer 成功率。
                if (magnet == null) MagnetLink.PUBLIC_TRACKERS.forEach {
                    runCatching { TorrentNative.call(handle, "addTracker", it) }
                }
                TorrentLease(manager, info, handle, dir!!, keep).also { lease ->
                    require(lease.files.isNotEmpty()) { "种子中没有可播放的视频或音频文件" }
                    // 选文件前全 IGNORE：否则用户还在挑文件时整个种子所有文件
                    // 都在全量下载，吃流量与缓存；select() 再放行选中+字幕。
                    runCatching {
                        val count = (TorrentNative.call(info, "numFiles") as Number).toInt()
                        val priorityType = TorrentNative.type("Priority")
                        val priorities = java.lang.reflect.Array.newInstance(priorityType, count)
                        (0 until count).forEach {
                            java.lang.reflect.Array.set(priorities, it,
                                TorrentNative.constant("Priority", "IGNORE"))
                        }
                        TorrentNative.call(handle, "prioritizeFiles", priorities)
                    }.onFailure {
                        dev.yingzhou.app.diagnostics.AppLog.record("推送", "磁力选文件前暂停全文件失败", "WARN",
                            it.message?.take(160) ?: it.javaClass.simpleName)
                    }
                }
            } catch (e: Throwable) {
                if (manager != null) runCatching { TorrentNative.call(manager, "stop") }
                dir?.let { activeDirs.remove(it.name); if (!keep) it.deleteRecursively() }
                throw e
            }
        }

        /**
         * 启动会话并尽力打开 DHT/LSD/UPnP/NAT-PMP 与 DHT 引导节点。
         * libtorrent4j 各版本 SettingsPack 方法名不一，全部反射 best-effort，
         * 任一失败回退默认 start()，绝不因设置失败挡住磁力。
         */
        private fun startSession(manager: Any) {
            val started = runCatching {
                val pack = TorrentNative.create("SettingsPack")
                listOf("setEnableDht", "enableDht").forEach {
                    runCatching { TorrentNative.call(pack, it, true) }
                }
                listOf("setEnableLsd", "enableLsd", "setEnableUpnp", "enableUpnp",
                    "setEnableNatPmp", "enableNatPmp").forEach {
                    runCatching { TorrentNative.call(pack, it, true) }
                }
                // 多 peer 提速：连接数与活跃下载放宽（best-effort，版本不支持即跳过）。
                listOf("setConnectionsLimit" to 300, "connectionsLimit" to 300,
                    "setActiveDownloads" to 8, "activeDownloads" to 8,
                    "setActiveLimit" to 16, "activeLimit" to 16).forEach { (name, value) ->
                    runCatching { TorrentNative.call(pack, name, value) }
                }
                val bootstrap = "router.bittorrent.com:6881,router.utorrent.com:6881," +
                    "dht.transmissionbt.com:6881,dht.aelitis.com:6881,router.bitcomet.com:6881"
                listOf("setDhtBootstrapNodes", "dhtBootstrapNodes").forEach {
                    runCatching { TorrentNative.call(pack, it, bootstrap) }
                }
                TorrentNative.call(manager, "start", pack)
            }.isSuccess
            if (!started) TorrentNative.call(manager, "start")
            // DHT 引导节点再补一遍（部分版本只有 SessionManager 入口）。
            listOf("router.bittorrent.com" to 6881, "router.utorrent.com" to 6881,
                "dht.transmissionbt.com" to 6881).forEach { (host, port) ->
                runCatching {
                    val pair = TorrentNative.create("Pair", host, port)
                    TorrentNative.call(manager, "addDhtNode", pair)
                }
            }
        }

        /**
         * 等元数据（文件列表）：120 秒，每 15 秒强制 tracker/DHT 重新宣告，
         * 进度带已等秒数与连接数；0 连接超时给明确诊断而不是笼统超时。
         */
        private suspend fun awaitMetadata(
            manager: Any, hash: Any, progress: (String) -> Unit,
        ): Any {
            val deadlineMs = 120_000L
            val start = System.currentTimeMillis()
            var lastAnnounce = 0L
            var peers = 0
            while (true) {
                currentCoroutineContext().ensureActive()
                val elapsed = System.currentTimeMillis() - start
                val h = TorrentNative.call(manager, "find", hash)
                if (h != null && TorrentNative.call(h, "isValid") == true) {
                    TorrentNative.call(h, "torrentFile")?.let { return it }
                    runCatching {
                        val s = TorrentNative.call(h, "status")!!
                        peers = (TorrentNative.call(s, "numPeers") as Number).toInt()
                    }
                    if (elapsed - lastAnnounce >= 15_000) {
                        lastAnnounce = elapsed
                        runCatching { TorrentNative.call(h, "forceReannounce") }
                        runCatching { TorrentNative.call(h, "forceDHTAnnounce") }
                        runCatching { TorrentNative.call(h, "forceDhtAnnounce") }
                    }
                }
                if (elapsed >= deadlineMs) {
                    throw IllegalStateException(
                        if (peers == 0)
                            "120 秒仍 0 连接：tracker/DHT 的 UDP 可能被当前网络拦截，" +
                                "请开代理/VPN 或换 Wi-Fi/流量后重试，也可导入 .torrent 文件"
                        else
                            "已连 $peers 个 peer 但 120 秒未拿到文件列表，" +
                                "资源可能无做种者，请换一条磁力或导入 .torrent 文件")
                }
                val hint = if (peers == 0 && elapsed > 30_000)
                    "（0 连接，UDP 可能被拦，可开代理/VPN）" else ""
                progress("正在获取文件列表 · $peers 个连接 · 已等 ${elapsed / 1000} 秒$hint…")
                delay(500)
            }
        }

        /** 认领缓存目录：未被占用则复用（保留缓存），占用中则用临时目录（关播删）。 */
        private fun claimDir(root: File, cacheKey: String): Pair<File, Boolean> {
            val key = sanitize(cacheKey)
            if (activeDirs.add(key)) {
                val dir = File(root, key)
                check(dir.mkdirs() || dir.isDirectory) { "无法创建磁力缓存目录" }
                dir.setLastModified(System.currentTimeMillis())
                return dir to true
            }
            val tempName = "$key-${java.util.UUID.randomUUID()}"
            activeDirs.add(tempName)
            val dir = File(root, tempName)
            check(dir.mkdirs()) { "无法创建磁力缓存目录" }
            return dir to false
        }

        private fun sanitize(value: String): String =
            value.lowercase().replace(Regex("[^a-z0-9-]"), "").take(80).ifBlank { "torrent" }
    }
}
