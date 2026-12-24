package dev.yingzhou.app.push

import java.io.File
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID

/** Loopback-only unguessable URL, bounded workers, single RFC7233 byte range. */
internal class TorrentRangeServer(private val lease: TorrentLease, private val file: TorrentMedia, private val path: File) : AutoCloseable {
    private val socket = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
    // ExoPlayer 探针/尾部 moov/正文会并发多路 Range，且每路等 piece
    // 最多占线程 15 秒：旧 2-4 线程+队列 8 满了直接 Abort 断连接，
    // 播放器看到的是网络错误而不是缓冲。放宽到 8 线程+队列 32。
    private val workers = java.util.concurrent.ThreadPoolExecutor(4, 8, 30, java.util.concurrent.TimeUnit.SECONDS,
        java.util.concurrent.ArrayBlockingQueue(32), java.util.concurrent.ThreadPoolExecutor.AbortPolicy())
    private val clients = java.util.concurrent.ConcurrentHashMap.newKeySet<Socket>()
    private val token = UUID.randomUUID().toString()
    // URL 带真实扩展名：ExoPlayer 靠它判定字幕/容器格式（.ass/.vtt/.mkv 等）。
    private val extension = file.name.substringAfterLast('.', "").lowercase()
    private val pathSuffix = if (extension.isBlank()) "${file.index}" else "${file.index}.$extension"
    val url = "http://127.0.0.1:${socket.localPort}/$token/$pathSuffix"
    init {
        Thread({
            while (!socket.isClosed) {
                val client = try { socket.accept() } catch (_: Exception) { break }
                try { workers.execute { serve(client) } } catch (_: Exception) { client.close() }
            }
        }, "push-torrent-http").apply { isDaemon = true; start() }
    }
    private fun serve(client: Socket) {
        clients.add(client)
        client.use { connection ->
            try {
                connection.soTimeout = 10_000
                val input = connection.getInputStream().bufferedReader(Charsets.US_ASCII)
                val request = input.readLine()?.split(' ') ?: return
                val method = request.firstOrNull(); val target = request.getOrNull(1)
                val headers = linkedMapOf<String, String>(); var total = 0
                while (true) { val line = input.readLine() ?: break; if (line.isEmpty()) break
                    total += line.length; require(total <= 16_384); val colon = line.indexOf(':')
                    if (colon > 0) headers[line.substring(0, colon).lowercase()] = line.substring(colon + 1).trim() }
                if (target != "/$token/$pathSuffix" || method !in setOf("GET", "HEAD")) { reply(connection, 404, "Not Found", emptyMap()); return }
                val range = headers["range"]
                val bounds = byteRange(range, file.size)
                if (bounds == null) { reply(connection, 416, "Range Not Satisfiable", mapOf("Content-Range" to "bytes */${file.size}")); return }
                val (start, end) = bounds
                if (method != "HEAD") try { lease.awaitPiece(file.offset + start) } catch (_: Exception) {
                    reply(connection, 503, "Piece Unavailable", mapOf("Retry-After" to "2")); return
                }
                val mime = when (extension) {
                    "mp4", "m4v" -> "video/mp4"; "mkv" -> "video/x-matroska"; "webm" -> "video/webm"
                    "mov" -> "video/quicktime"; "ts", "m2ts" -> "video/mp2t"
                    "mp3" -> "audio/mpeg"; "m4a", "aac" -> "audio/mp4"; "flac" -> "audio/flac"
                    "ogg" -> "audio/ogg"; "wav" -> "audio/wav"
                    "srt" -> "application/x-subrip"; "ass", "ssa" -> "text/x-ssa"; "vtt" -> "text/vtt"
                    else -> "application/octet-stream"
                }
                val responseHeaders = linkedMapOf("Accept-Ranges" to "bytes", "Content-Type" to mime, "Content-Length" to "${end - start + 1}")
                if (range != null) responseHeaders["Content-Range"] = "bytes $start-$end/${file.size}"
                reply(connection, if (range == null) 200 else 206, if (range == null) "OK" else "Partial Content", responseHeaders, false)
                if (method == "HEAD") return
                RandomAccessFile(path, "r").use { source ->
                    source.seek(start); var position = start; val buffer = ByteArray(64 * 1024); val out = connection.getOutputStream()
                    while (position <= end && !lease.closed) {
                        lease.awaitPiece(file.offset + position)
                        val count = minOf(buffer.size.toLong(), end - position + 1, lease.bytesUntilPieceEnd(file.offset + position)).toInt()
                        source.readFully(buffer, 0, count); out.write(buffer, 0, count); position += count
                    }
                    out.flush()
                }
            } catch (_: Exception) { /* Connection closes on cancellation, timeout or missing piece. No zero-filled bytes. */ }
            finally { clients.remove(connection) }
        }
    }
    private fun reply(socket: Socket, code: Int, text: String, headers: Map<String, String>, empty: Boolean = true) {
        val map = if (empty) headers + ("Content-Length" to "0") else headers
        socket.getOutputStream().write(("HTTP/1.1 $code $text\r\n" +
            map.entries.joinToString("") { "${it.key}: ${it.value}\r\n" } + "Connection: close\r\n\r\n").toByteArray(Charsets.US_ASCII))
    }
    override fun close() { socket.close(); clients.forEach { runCatching { it.close() } }; workers.shutdownNow() }
    companion object {
        internal fun byteRange(range: String?, size: Long): Pair<Long, Long>? {
            if (size <= 0) return null
            if (range == null) return 0L to size - 1
            // 容忍空格与多段 Range（取第一段）：部分内核/探针会发
            // "bytes=0-99,200-299"，旧正则整串匹配不上直接 416。
            val first = range.trim().substringBefore(',')
            val match = Regex("bytes\\s*=\\s*(\\d*)\\s*-\\s*(\\d*)").matchEntire(first) ?: return null
            val a = match.groupValues[1]; val b = match.groupValues[2]
            if (a.isEmpty()) { val suffix = b.toLongOrNull()?.takeIf { it > 0 } ?: return null; return (size - suffix).coerceAtLeast(0) to size - 1 }
            val start = a.toLongOrNull() ?: return null; val end = if (b.isEmpty()) size - 1 else b.toLongOrNull() ?: return null
            return if (start >= size || end < start) null else start to end.coerceAtMost(size - 1)
        }
    }
}
