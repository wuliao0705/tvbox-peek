package dev.yingzhou.app.push

import kotlinx.coroutines.*
import java.io.*
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.BitSet
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.Inflater

/**
 * eDonkey2000 边下边播会话（自研最小客户端，机制学习 jed2k/FluxDown 不并代码）。
 *
 * 路径：并行登录多台 eD2K 服务器 OP_GETSOURCES 找源（链接 s= 来源优先）→
 * 多 peer 并行连接（HELLO/SETREQFILEID/FILESTATUS/HASHSET/STARTUPLOADREQ）→
 * 180KiB 块请求，优先序=播放头块→首块→尾块→顺序（seek 重排）→
 * 稀疏文件+块位图落盘（断点续播）→ 分块齐后 MD4 校验（哈希集/链接 p=）→
 * 本地 Range 服务喂播放器，未下字节等待不暴露零填充。
 * LowID 来源需服务器回调，本机无监听端口时跳过并计数如实报告。
 * Kad DHT 找源未实现：服务器找源是当前可行路径，报告中如实标注。
 */
class Ed2kLease private constructor(
    val info: Ed2kInfo, private val directory: File,
) : AutoCloseable {
    @Volatile var closed = false; private set
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dataFile = File(directory, "data.part")
    private val bitmapFile = File(directory, "blocks.bitmap")
    private val blockCount = ((info.size + Ed2kLink.BLOCK_SIZE - 1) / Ed2kLink.BLOCK_SIZE).toInt()
    private val have = BitSet(blockCount)
    private val inFlight = ConcurrentHashMap<Int, Long>()
    private val partHashes = ConcurrentHashMap<Int, String>()
    @Volatile private var playhead = 0L
    @Volatile var peerCount = 0; private set
    @Volatile var sourceCount = 0; private set
    @Volatile var lowIdSkipped = 0; private set
    private val downloaded = AtomicLong(0)
    private val startedAt = System.currentTimeMillis()
    private var server: Ed2kRangeServer? = null
    val file: TorrentMedia get() = TorrentMedia(0, info.name, info.size, 0)

    init {
        directory.mkdirs()
        RandomAccessFile(dataFile, "rw").use { if (it.length() != info.size) it.setLength(info.size) }
        if (bitmapFile.isFile) runCatching {
            val bits = BitSet.valueOf(bitmapFile.readBytes())
            have.or(bits)
            downloaded.set(have.cardinality().toLong() * Ed2kLink.BLOCK_SIZE)
        }
        info.partHashes.forEachIndexed { i, h -> partHashes[i] = h }
    }

    fun progressText(): String {
        val done = have.cardinality().toLong() * Ed2kLink.BLOCK_SIZE
        val pct = if (info.size > 0) done * 100 / info.size else 0
        val secs = maxOf(1, (System.currentTimeMillis() - startedAt) / 1000)
        val rate = downloaded.get() / secs
        return "电驴下载 $pct% · ${TorrentCacheManager.formatBytes(rate)}/s · $peerCount 个连接/$sourceCount 个来源"
    }

    fun select(): String {
        check(!closed)
        playhead = 0
        return (server ?: Ed2kRangeServer(this).also { server = it }).url
    }

    /** 等待 [offset] 起至少一个块齐备；seek 时更新播放头重排优先序。 */
    fun awaitBytes(offset: Long, timeoutMs: Long = 60_000) {
        playhead = offset
        val end = System.nanoTime() + timeoutMs * 1_000_000
        while (!closed && System.nanoTime() < end) {
            if (blockHave(offset)) return
            Thread.sleep(80)
        }
        check(!closed) { "电驴会话已停止" }
        error("等待电驴下载片段超时，来源可能无可用做种者")
    }

    fun blockHave(offset: Long): Boolean =
        offset >= info.size || synchronized(have) { have.get((offset / Ed2kLink.BLOCK_SIZE).toInt()) }

    /** 从 offset 起连续已下字节数（Range 服务分段喂流）。 */
    fun contiguousFrom(offset: Long): Long {
        var pos = offset
        synchronized(have) {
            while (pos < info.size && have.get((pos / Ed2kLink.BLOCK_SIZE).toInt()))
                pos = minOf(info.size, (pos / Ed2kLink.BLOCK_SIZE + 1) * Ed2kLink.BLOCK_SIZE)
        }
        return pos - offset
    }

    fun readAt(offset: Long, buffer: ByteArray, count: Int) {
        RandomAccessFile(dataFile, "r").use { it.seek(offset); it.readFully(buffer, 0, count) }
    }

    private fun storeBlock(start: Long, bytes: ByteArray, length: Int) {
        if (length <= 0 || start < 0 || start >= info.size) return
        synchronized(have) {
            RandomAccessFile(dataFile, "rw").use { it.seek(start); it.write(bytes, 0, length) }
            // 块齐判定：按 180KiB 对齐块逐个标记，跨块写入逐块核对覆盖。
            var pos = start
            while (pos < start + length) {
                val block = (pos / Ed2kLink.BLOCK_SIZE).toInt()
                val blockStart = block * Ed2kLink.BLOCK_SIZE
                val blockEnd = minOf(blockStart + Ed2kLink.BLOCK_SIZE, info.size)
                if (start <= blockStart && start + length >= blockEnd && !have.get(block)) {
                    have.set(block); downloaded.addAndGet(blockEnd - blockStart)
                }
                pos = blockEnd
            }
            runCatching { bitmapFile.writeBytes(have.toByteArray()) }
        }
        verifyCompletedParts()
    }

    /** 分块齐后 MD4 校验；不符清掉该分块全部块重下，绝不喂坏数据。 */
    private fun verifyCompletedParts() {
        for ((part, expected) in partHashes) {
            val start = part * Ed2kLink.PART_SIZE
            val end = minOf(start + Ed2kLink.PART_SIZE, info.size)
            val firstBlock = (start / Ed2kLink.BLOCK_SIZE).toInt()
            val lastBlock = ((end - 1) / Ed2kLink.BLOCK_SIZE).toInt()
            val complete = synchronized(have) { (firstBlock..lastBlock).all { have.get(it) } }
            if (!complete) continue
            val bytes = ByteArray((end - start).toInt())
            runCatching { readAt(start, bytes, bytes.size) }.getOrNull() ?: continue
            if (!Md4.hex(bytes).equals(expected, true)) {
                synchronized(have) {
                    (firstBlock..lastBlock).forEach { have.clear(it) }
                    runCatching { bitmapFile.writeBytes(have.toByteArray()) }
                }
            }
        }
    }

    /** 下一个待下块：优先序分块内顺序找缺口，跳过在途块。 */
    private fun nextBlock(): Int? {
        val now = System.currentTimeMillis()
        inFlight.entries.removeIf { now - it.value > 120_000 }
        synchronized(have) {
            for (part in Ed2kLink.partPriority(info.size, playhead)) {
                val start = part * Ed2kLink.PART_SIZE
                val end = minOf(start + Ed2kLink.PART_SIZE, info.size)
                var pos = start
                while (pos < end) {
                    val block = (pos / Ed2kLink.BLOCK_SIZE).toInt()
                    if (!have.get(block) && !inFlight.containsKey(block)) {
                        inFlight[block] = now; return block
                    }
                    pos += Ed2kLink.BLOCK_SIZE
                }
            }
        }
        return null
    }

    private fun releaseBlock(block: Int) { inFlight.remove(block) }

    private fun startPeers(sources: List<Pair<String, Int>>) {
        val unique = sources.distinct().take(60)
        sourceCount = unique.size
        unique.forEach { (host, port) ->
            scope.launch { runCatching { peerSession(host, port) } }
        }
    }

    private suspend fun peerSession(host: String, port: Int) {
        val socket = Socket()
        try {
            withContext(Dispatchers.IO) {
                socket.connect(InetSocketAddress(host, port), 12_000)
                socket.soTimeout = 90_000
                val out = socket.getOutputStream(); val input = socket.getInputStream()
                // HELLO
                val hello = ByteArrayOutputStream().apply {
                    write(16); write(userHash); writeIntLE(0); writeShortLE(4662)
                    writeIntLE(2); writeTagString(0x01, "Yingzhou"); writeTagInt(0x11, 0x3C)
                    writeIntLE(0); writeShortLE(0)
                }.toByteArray()
                writePacket(out, 0xE3, 0x01, hello)
                var accepted = false; var queuedSince = 0L
                peerCount++
                try {
                    while (!closed) {
                        val packet = readPacket(input) ?: break
                        when (packet.opcode) {
                            0x4C -> { // HELLOANSWER → 请求文件名+设文件+哈希集+排队上传
                                writePacket(out, 0xE3, 0x58, info.hashBytes)
                                writePacket(out, 0xE3, 0x4F, info.hashBytes)
                                if (info.partCount > 1 && partHashes.isEmpty())
                                    writePacket(out, 0xE3, 0x51, info.hashBytes)
                                writePacket(out, 0xE3, 0x54, info.hashBytes)
                                queuedSince = System.currentTimeMillis()
                            }
                            0x52 -> parseHashSet(packet.payload)
                            0x55 -> { accepted = true; requestNext(out) }
                            0x5C, 0x60 -> { // 排队中：定期重申上传请求
                                if (System.currentTimeMillis() - queuedSince > 60_000) {
                                    writePacket(out, 0xE3, 0x54, info.hashBytes)
                                    queuedSince = System.currentTimeMillis()
                                }
                            }
                            0x46, 0xA2 -> { // SENDINGPART(_I64)
                                val i64 = packet.opcode == 0xA2
                                val p = packet.payload
                                if (p.size > 16 + if (i64) 16 else 8) {
                                    val start = if (i64) p.longLE(16) else p.intLE(16).toLong() and 0xFFFFFFFFL
                                    val head = 16 + if (i64) 16 else 8
                                    storeBlock(start, p.copyOfRange(head, p.size), p.size - head)
                                }
                                if (accepted) requestNext(out)
                            }
                            0x40, 0xA1 -> { // COMPRESSEDPART(_I64)：zlib 整块
                                val i64 = packet.opcode == 0xA1
                                val p = packet.payload
                                val head = 16 + if (i64) 16 else 8
                                if (p.size > head) {
                                    val start = if (i64) p.longLE(16) else p.intLE(16).toLong() and 0xFFFFFFFFL
                                    runCatching {
                                        val inflater = Inflater()
                                        inflater.setInput(p, head, p.size - head)
                                        val buf = ByteArray(Ed2kLink.BLOCK_SIZE.toInt())
                                        val n = inflater.inflate(buf); inflater.end()
                                        if (n > 0) storeBlock(start, buf, n)
                                    }
                                }
                                if (accepted) requestNext(out)
                            }
                            0x48, 0x57 -> break // 无此文件/无可下分块
                            0x49 -> break // ENDOFDOWNLOAD
                        }
                    }
                } finally { peerCount-- }
            }
        } finally { runCatching { socket.close() } }
    }

    private fun requestNext(out: OutputStream) {
        val blocks = mutableListOf<Int>()
        repeat(3) { nextBlock()?.let { blocks += it } }
        if (blocks.isEmpty()) return
        val i64 = info.size > 0xFFFFFFFFL
        val payload = ByteArrayOutputStream().apply {
            write(info.hashBytes)
            blocks.forEach { val s = it * Ed2kLink.BLOCK_SIZE; if (i64) writeLongLE(s) else writeIntLE(s.toInt()) }
            repeat(3 - blocks.size) { if (i64) writeLongLE(0) else writeIntLE(0) }
            blocks.forEach {
                val e = minOf((it + 1) * Ed2kLink.BLOCK_SIZE, info.size)
                if (i64) writeLongLE(e) else writeIntLE(e.toInt())
            }
            repeat(3 - blocks.size) { if (i64) writeLongLE(0) else writeIntLE(0) }
        }.toByteArray()
        runCatching { writePacket(out, if (i64) 0xC5 else 0xE3, if (i64) 0xA3 else 0x47, payload) }
            .onFailure { blocks.forEach { releaseBlock(it) } }
    }

    private fun parseHashSet(payload: ByteArray) {
        if (payload.size < 18) return
        val count = payload.shortLE(16)
        if (count != info.partCount) return
        for (i in 0 until count) {
            val at = 18 + i * 16
            if (at + 16 > payload.size) return
            partHashes[i] = payload.copyOfRange(at, at + 16)
                .joinToString("") { "%02x".format(it) }
        }
        verifyCompletedParts()
    }

    @Synchronized override fun close() {
        if (closed) return; closed = true
        scope.cancel(); server?.close(); server = null
    }

    companion object {
        private val userHash = Md4.digest("yingzhou-ed2k-client".toByteArray())
        // 2026-12-22 服务器清单实测在榜（atomurl/gruk），并行查询合并来源。
        val SERVERS = listOf(
            "176.123.5.89" to 4725, "176.125.242.230" to 5555,
            "54.37.74.32" to 4661, "176.116.0.62" to 7555,
            "77.42.68.79" to 4232, "91.208.162.87" to 4232,
            "85.17.116.222" to 6082, "212.95.35.240" to 4232,
        )

        suspend fun open(link: String, root: File, progress: (String) -> Unit): Ed2kLease =
            withContext(Dispatchers.IO) {
                val info = Ed2kLink.parse(link) ?: error(Ed2kLink.errorMessage(link))
                progress("识别为电驴链接：${Ed2kLink.describe(info)}，正在找来源…")
                val dir = File(root, info.cacheKey).apply { mkdirs() }
                val lease = Ed2kLease(info, dir)
                val fromLink = info.sources.mapNotNull {
                    val host = it.substringBeforeLast(':'); val port = it.substringAfterLast(':').toIntOrNull()
                    if (host.isNotBlank() && port != null) host to port else null
                }
                val found = coroutineScope {
                    SERVERS.map { (host, port) ->
                        async { runCatching { queryServer(host, port, info) }.getOrDefault(emptyList()) }
                    }.awaitAll().flatten()
                }
                val all = (fromLink + found).distinct()
                lease.lowIdSkipped = all.count { it.first.startsWith("lowid:") }
                val direct = all.filter { !it.first.startsWith("lowid:") }
                progress("找到 ${direct.size} 个可直连来源" +
                    if (lease.lowIdSkipped > 0) "（另有 ${lease.lowIdSkipped} 个 LowID 来源需回调，已跳过）" else "")
                require(direct.isNotEmpty()) {
                    "电驴服务器未找到可直连来源（共 ${all.size} 个，LowID ${lease.lowIdSkipped} 个），" +
                        "资源可能已无做种者，请换一条链接或稍后重试"
                }
                lease.startPeers(direct)
                lease
            }

        /** 登录一台服务器并 OP_GETSOURCES；返回来源（LowID 以 lowid: 前缀标记）。 */
        private fun queryServer(host: String, port: Int, info: Ed2kInfo): List<Pair<String, Int>> {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), 10_000)
                socket.soTimeout = 20_000
                val out = socket.getOutputStream(); val input = socket.getInputStream()
                val login = ByteArrayOutputStream().apply {
                    write(userHash); writeIntLE(0); writeShortLE(4662)
                    writeIntLE(2); writeTagString(0x01, "Yingzhou"); writeTagInt(0x11, 0x3C)
                }.toByteArray()
                writePacket(out, 0xE3, 0x01, login)
                val deadline = System.currentTimeMillis() + 25_000
                var asked = false
                while (System.currentTimeMillis() < deadline) {
                    val packet = readPacket(input) ?: break
                    when (packet.opcode) {
                        0x40 -> if (!asked) { // IDCHANGE：登录成功，问来源
                            asked = true
                            val payload = ByteArrayOutputStream().apply {
                                write(info.hashBytes)
                                // 大文件 size 字段置 0（协议约定），服务器按哈希找源。
                                writeIntLE(if (info.size > 0xFFFFFFFFL) 0 else info.size.toInt())
                            }.toByteArray()
                            writePacket(out, 0xE3, 0x19, payload)
                        }
                        0x42 -> { // FOUNDSOURCES
                            val p = packet.payload
                            if (p.size < 17) return emptyList()
                            val count = p[16].toInt() and 0xFF
                            val out2 = mutableListOf<Pair<String, Int>>()
                            for (i in 0 until count) {
                                val at = 17 + i * 6
                                if (at + 6 > p.size) break
                                val idBytes = p.copyOfRange(at, at + 4)
                                val id = idBytes.intLE(0).toLong() and 0xFFFFFFFFL
                                val peerPort = p.shortLE(at + 4)
                                if (id < 0x01000000L) out2 += "lowid:$id" to peerPort
                                else out2 += idBytes.joinToString(".") { (it.toInt() and 0xFF).toString() } to peerPort
                            }
                            return out2
                        }
                        0x05 -> return emptyList() // REJECT
                    }
                }
                return emptyList()
            }
        }
    }
}

internal class Ed2kPacket(val opcode: Int, val payload: ByteArray)

internal fun writePacket(out: OutputStream, proto: Int, opcode: Int, payload: ByteArray) {
    val head = ByteArray(6)
    head[0] = proto.toByte()
    val size = payload.size + 1
    for (i in 0 until 4) head[1 + i] = (size shr (8 * i)).toByte()
    head[5] = opcode.toByte()
    synchronized(out) { out.write(head); out.write(payload); out.flush() }
}

internal fun readPacket(input: InputStream): Ed2kPacket? {
    val head = ByteArray(6)
    if (!readFully(input, head)) return null
    val size = head.intLE(1)
    if (size < 1 || size > 16 * 1024 * 1024) return null
    val payload = ByteArray(size - 1)
    if (payload.isNotEmpty() && !readFully(input, payload)) return null
    return if (head[0] == 0xD4.toByte()) { // packed：zlib 压缩载荷
        runCatching {
            val inflater = Inflater(); inflater.setInput(payload)
            val buf = ByteArray(1024 * 1024); val n = inflater.inflate(buf); inflater.end()
            Ed2kPacket(head[5].toInt() and 0xFF, buf.copyOf(n))
        }.getOrNull()
    } else Ed2kPacket(head[5].toInt() and 0xFF, payload)
}

private fun readFully(input: InputStream, buf: ByteArray): Boolean {
    var got = 0
    while (got < buf.size) {
        val n = input.read(buf, got, buf.size - got)
        if (n < 0) return false
        got += n
    }
    return true
}

internal fun ByteArray.intLE(at: Int): Int =
    (this[at].toInt() and 0xFF) or ((this[at + 1].toInt() and 0xFF) shl 8) or
        ((this[at + 2].toInt() and 0xFF) shl 16) or ((this[at + 3].toInt() and 0xFF) shl 24)

internal fun ByteArray.longLE(at: Int): Long =
    (intLE(at).toLong() and 0xFFFFFFFFL) or (intLE(at + 4).toLong() shl 32)

internal fun ByteArray.shortLE(at: Int): Int =
    (this[at].toInt() and 0xFF) or ((this[at + 1].toInt() and 0xFF) shl 8)

internal fun ByteArrayOutputStream.writeIntLE(v: Int) { for (i in 0 until 4) write(v shr (8 * i)) }
internal fun ByteArrayOutputStream.writeLongLE(v: Long) { for (i in 0 until 8) write((v shr (8 * i)).toInt()) }
internal fun ByteArrayOutputStream.writeShortLE(v: Int) { write(v); write(v shr 8) }
internal fun ByteArrayOutputStream.writeTagString(id: Int, value: String) {
    write(0x02); writeShortLE(1); write(id)
    val bytes = value.toByteArray(Charsets.UTF_8); writeShortLE(bytes.size); write(bytes)
}
internal fun ByteArrayOutputStream.writeTagInt(id: Int, value: Int) {
    write(0x03); writeShortLE(1); write(id); writeIntLE(value)
}

/** ed2k 本地 Range 服务：未下字节等待，绝不零填充。 */
internal class Ed2kRangeServer(private val lease: Ed2kLease) : AutoCloseable {
    private val socket = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    private val token = UUID.randomUUID().toString()
    private val ext = lease.info.extension.ifBlank { "mp4" }
    val url = "http://127.0.0.1:${socket.localPort}/$token/0.$ext"
    init {
        Thread({
            while (!socket.isClosed) {
                val client = try { socket.accept() } catch (_: Exception) { break }
                Thread { serve(client) }.apply { isDaemon = true; start() }
            }
        }, "push-ed2k-http").apply { isDaemon = true; start() }
    }
    private fun serve(client: Socket) {
        client.use { connection ->
            try {
                connection.soTimeout = 120_000
                val input = connection.getInputStream().bufferedReader(Charsets.US_ASCII)
                val request = input.readLine()?.split(' ') ?: return
                val headers = linkedMapOf<String, String>()
                while (true) { val line = input.readLine() ?: break; if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) headers[line.substring(0, colon).lowercase()] = line.substring(colon + 1).trim() }
                if (request.getOrNull(1) != "/$token/0.$ext" || request.firstOrNull() !in setOf("GET", "HEAD")) {
                    reply(connection, 404, "Not Found", emptyMap()); return
                }
                val bounds = TorrentRangeServer.byteRange(headers["range"], lease.info.size)
                if (bounds == null) {
                    reply(connection, 416, "Range Not Satisfiable",
                        mapOf("Content-Range" to "bytes */${lease.info.size}")); return
                }
                val (start, end) = bounds
                val mime = when (ext) {
                    "mp4", "m4v" -> "video/mp4"; "mkv" -> "video/x-matroska"
                    "webm" -> "video/webm"; "mov" -> "video/quicktime"
                    "ts", "m2ts" -> "video/mp2t"; "mp3" -> "audio/mpeg"
                    "m4a", "aac" -> "audio/mp4"; "flac" -> "audio/flac"
                    else -> "application/octet-stream"
                }
                val responseHeaders = linkedMapOf("Accept-Ranges" to "bytes", "Content-Type" to mime,
                    "Content-Length" to "${end - start + 1}")
                if (headers["range"] != null)
                    responseHeaders["Content-Range"] = "bytes $start-$end/${lease.info.size}"
                reply(connection, if (headers["range"] == null) 200 else 206,
                    if (headers["range"] == null) "OK" else "Partial Content", responseHeaders, false)
                if (request.firstOrNull() == "HEAD") return
                var position = start
                val buffer = ByteArray(64 * 1024); val out = connection.getOutputStream()
                while (position <= end && !lease.closed) {
                    lease.awaitBytes(position)
                    val count = minOf(buffer.size.toLong(), end - position + 1,
                        lease.contiguousFrom(position)).toInt()
                    if (count <= 0) continue
                    lease.readAt(position, buffer, count)
                    out.write(buffer, 0, count); out.flush(); position += count
                }
            } catch (_: Exception) { }
        }
    }
    private fun reply(socket: Socket, code: Int, text: String, headers: Map<String, String>, empty: Boolean = true) {
        val map = if (empty) headers + ("Content-Length" to "0") else headers
        socket.getOutputStream().write(("HTTP/1.1 $code $text\r\n" +
            map.entries.joinToString("") { "${it.key}: ${it.value}\r\n" } +
            "Connection: close\r\n\r\n").toByteArray(Charsets.US_ASCII))
    }
    override fun close() { runCatching { socket.close() } }
}
