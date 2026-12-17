package dev.yingzhou.app.reader.bookshelf

import android.content.Context
import android.util.AtomicFile
import dev.yingzhou.app.data.ContentKind
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.reader.ReaderProtocol
import dev.yingzhou.app.reader.ReadingResumeRules
import dev.yingzhou.app.ui.player.RecommendationSnapshot
import dev.yingzhou.app.ui.player.SourceSearchResult
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import java.io.File
import java.io.FileOutputStream
import java.util.Collections

/** Private, source-isolated shelf. No settings, library, body cache or reader offsets are touched.
 * Failed operations throw a safe ReadingShelfException AND set state.error. Callers may retry a
 * failed write; a failed initial read blocks writes until the original file is restored/reopened.
 */
class ReadingShelfStore internal constructor(
    file: File,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, "reading_shelf/shelf_v1.json"))

    private val disk = AtomicFile(file)
    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var current = ShelfState()
    private var readable = false
    private val mutableState = MutableStateFlow(current)
    val state: StateFlow<ShelfState> = mutableState.asStateFlow()

    init { scope.launch { load() } }
    suspend fun awaitLoaded() { state.first { it.loaded } }

    fun find(sourceId: String, vodId: String): ShelfBook? = synchronized(lock) {
        current.books.firstOrNull { it.origin.sourceId == sourceId && it.vod.vodId == vodId }?.detached()
    }

    suspend fun add(result: SourceSearchResult, sourceName: String = ""): ShelfBook = change { before ->
        val key = ReadingShelfRules.key(result.origin.sourceId, result.vod.vodId)
        val old = before.books.firstOrNull { it.key == key }
        checkCapacity(before, old)
        val now = stamp(old)
        val book = if (old == null) ShelfBook(key, result.vod, SnapshotCodec.copy(result.origin),
            displaySource(sourceName, result.origin), createdAt = now, updatedAt = now,
            knownChapters = ShelfUpdateRules.chapterCount(result.vod))
        else old.copy(vod = merge(old.vod, result.vod), origin = SnapshotCodec.copy(result.origin),
            sourceName = displaySource(sourceName, result.origin, old.sourceName), updatedAt = now,
            // 重新打开/入架即视为已看到最新章节，清更新标记并刷新基线。
            knownChapters = maxOf(old.knownChapters, ShelfUpdateRules.chapterCount(result.vod)),
            hasUpdate = false)
        before.copy(books = upsert(before.books, book)) to book.detached()
    }

    suspend fun recordReading(item: PlaybackItem, sourceName: String = "") {
        // Check membership inside the same transaction as the update, including after a removal.
        change { before ->
            val kind = ReaderProtocol.kind(item)
            if (kind == ContentKind.VIDEO) return@change before to Unit
            val key = ReadingShelfRules.key(item.sourceId, item.vodId)
            val old = before.books.firstOrNull { it.key == key }
            if (!ReadingResumeRules.shouldRecordShelfProgress(kind, old != null)) return@change before to Unit
            require(item.groupIndex >= 0 && item.episodeIndex >= 0) { "章节位置无效" }
            require(item.episodeToken.isNotBlank()) { "章节标识为空" }
            require(item.vod.vodId.isBlank() || item.vod.vodId == item.vodId) { "书籍标识不一致" }
            val origin = RecommendationSnapshot.from(item)
            checkCapacity(before, old)
            val now = stamp(old)
            val metadata = item.vod.copy(vodId = item.vodId,
                vodName = item.vod.vodName.ifBlank { old?.vod?.vodName.orEmpty().ifBlank { item.title } })
            val base = old ?: ShelfBook(key, metadata, SnapshotCodec.copy(origin),
                displaySource(sourceName, origin), createdAt = now, updatedAt = now)
            val book = base.copy(vod = merge(base.vod, metadata), origin = SnapshotCodec.copy(origin),
                sourceName = displaySource(sourceName, origin, old?.sourceName.orEmpty()),
                updatedAt = now, lastReadAt = now, groupIndex = item.groupIndex,
                chapterIndex = item.episodeIndex, chapterToken = item.episodeToken, chapterName = item.episodeName,
                knownChapters = maxOf(base.knownChapters, ShelfUpdateRules.chapterCount(metadata)),
                hasUpdate = false)
            before.copy(books = upsert(before.books, book)) to Unit
        }
    }

    /** 详情页「编辑信息」：只改在架记录的书名/作者/简介，标识与进度不动。 */
    suspend fun updateInfo(key: String, name: String, author: String, intro: String) {
        val edited = dev.yingzhou.app.reader.DetailMoreMenuRules.editedInfo(name, author, intro)
            ?: throw ReadingShelfException("书名不能为空")
        change { before ->
            val old = before.books.firstOrNull { it.key == key }
                ?: throw ReadingShelfException("书籍不在书架")
            val book = old.copy(
                vod = old.vod.copy(vodName = edited.first, author = edited.second,
                    vodContent = edited.third),
                updatedAt = stamp(old))
            before.copy(books = upsert(before.books, book)) to Unit
        }
    }

    /**
     * 批量落更新检测结论：[fresh] 为 key→详情新数据。判定走
     * ShelfUpdateRules（首检建基线不误报）；不 bump updatedAt，
     * 免得检查一遍书架排序全乱。返回有更新的册数。
     */
    suspend fun applyUpdateCheck(fresh: Map<String, Vod>): Int = change { before ->
        val now = maxOf(0L, clock())
        var updated = 0
        val books = before.books.map { book ->
            val vod = fresh[book.key] ?: return@map book
            val verdict = ShelfUpdateRules.judge(book.knownChapters, book.vod.latest, vod)
            if (verdict.hasUpdate) updated++
            book.copy(
                vod = book.vod.copy(
                    latest = verdict.latest,
                    updateTime = vod.updateTime.ifBlank { book.vod.updateTime },
                    vodPic = vod.vodPic.ifBlank { book.vod.vodPic },
                    vodPicHeaders = if (vod.vodPic.isBlank()) book.vod.vodPicHeaders
                        else vod.vodPicHeaders.ifBlank { book.vod.vodPicHeaders }),
                knownChapters = verdict.knownChapters,
                hasUpdate = verdict.hasUpdate,
                lastCheckedAt = now)
        }
        before.copy(books = books) to updated
    }

    suspend fun remove(keys: Set<String>) {
        val requested = keys.toSet()
        change { before -> before.copy(books = before.books.filterNot { it.key in requested }) to Unit }
    }

    suspend fun move(keys: Set<String>, group: String) {
        val requested = keys.toSet()
        change { before ->
            val target = ReadingShelfRules.groupName(group)
            require(target in before.groups) { "分组不存在，请先创建" }
            before.copy(books = before.books.map {
                if (it.key in requested && it.group != target) it.copy(group = target, updatedAt = stamp(it)) else it
            }) to Unit
        }
    }

    suspend fun setPinned(keys: Set<String>, pinned: Boolean) {
        val requested = keys.toSet()
        change { before -> before.copy(books = before.books.map {
            if (it.key in requested && it.pinned != pinned) it.copy(pinned = pinned, updatedAt = stamp(it)) else it
        }) to Unit }
    }

    suspend fun createGroup(name: String) {
        change { before ->
            val target = ReadingShelfRules.groupName(name)
            require(target !in before.groups) { "分组已存在" }
            before.copy(groups = before.groups + target) to Unit
        }
    }

    suspend fun deleteGroup(name: String) {
        change { before ->
            val target = ReadingShelfRules.groupName(name)
            require(target != ReadingShelfRules.DEFAULT_GROUP) { "默认分组不能删除" }
            before.copy(groups = before.groups.filterNot { it == target }, books = before.books.map {
                if (it.group == target) it.copy(group = ReadingShelfRules.DEFAULT_GROUP, updatedAt = stamp(it)) else it
            }) to Unit
        }
    }

    suspend fun renameGroup(old: String, name: String) {
        change { before ->
            val from = ReadingShelfRules.groupName(old)
            val target = ReadingShelfRules.groupName(name)
            require(from != ReadingShelfRules.DEFAULT_GROUP) { "默认分组不能重命名" }
            require(from in before.groups) { "分组不存在" }
            require(target == from || target !in before.groups) { "分组已存在" }
            before.copy(groups = before.groups.map { if (it == from) target else it }, books = before.books.map {
                if (it.group == from && target != from) it.copy(group = target, updatedAt = stamp(it)) else it
            }) to Unit
        }
    }

    /** Sanitized, portable shelf only; never serialize SnapshotCodec to a cloud backup. */
    suspend fun exportBackup(): ByteArray = withContext(Dispatchers.IO) {
        awaitLoaded()
        synchronized(lock) {
            if (!readable) throw ReadingShelfException(current.error)
            dev.yingzhou.app.reader.sync.ReadingBackupCodec.shelf(current)
        }
    }

    /** Strictly decode before change(); a single AtomicFile commit publishes the entire merge.
     * Sources are rebound from the local catalog. Missing sources/authenticated IDs are skipped,
     * never replaced with remote scripts. Existing original tokens always stay on this device.
     */
    suspend fun mergeBackup(bytes: ByteArray): dev.yingzhou.app.reader.sync.ReadingRestoreResult {
        val codec = dev.yingzhou.app.reader.sync.ReadingBackupCodec
        val incoming = codec.decodeShelf(bytes)
        val empty = RecommendationSnapshot("", "", "", "", null)
        val sources = (dev.yingzhou.app.ui.player.SourceSearchCatalog.capture(empty) +
            dev.yingzhou.app.reader.legado.LegadoStore.entries().values).map { it.snapshot }
            .filter { it.sourceId.isNotBlank() }.associateBy { codec.sourceHash(it.sourceId) }
        return change { before ->
            val merged = before.books.associateBy { it.key }.toMutableMap()
            var added = 0; var updated = 0; var skipped = 0
            incoming.books.forEach { remote ->
                val old = merged[remote.key]
                if (old != null) {
                    require(codec.sourceHash(old.origin.sourceId) == remote.source)
                    val meta = if (remote.updatedAt > old.updatedAt) old.copy(group = remote.group,
                        pinned = remote.pinned, updatedAt = remote.updatedAt) else old
                    val next = if (remote.lastReadAt > old.lastReadAt) meta.copy(lastReadAt = remote.lastReadAt,
                        updatedAt = maxOf(meta.updatedAt, remote.lastReadAt), groupIndex = remote.groupIndex,
                        chapterIndex = remote.chapterIndex, chapterName = remote.chapterName,
                        // Remote tokens are intentionally absent; reopen the local chapter catalog.
                        chapterToken = "") else meta
                    if (next != old) { merged[old.key] = next; updated++ }
                } else {
                    val origin = sources[remote.source]
                    if (origin == null || remote.id.isBlank()) skipped++ else {
                        require(remote.key == ReadingShelfRules.key(origin.sourceId, remote.id))
                        val vod = Vod(vodId = remote.id, vodName = remote.title, author = remote.author, contentType = "text")
                        merged[remote.key] = ShelfBook(remote.key, vod, SnapshotCodec.copy(origin), remote.sourceName,
                            remote.group, remote.pinned, remote.createdAt, remote.updatedAt, remote.lastReadAt,
                            remote.groupIndex, remote.chapterIndex, "", remote.chapterName)
                        added++
                    }
                }
            }
            require(merged.size <= ReadingShelfRules.MAX_BOOKS) { "合并后书架超过5000本，未修改本地" }
            val groups = (before.groups + incoming.groups).distinct()
            before.copy(books = merged.values.toList(), groups = groups) to
                dev.yingzhou.app.reader.sync.ReadingRestoreResult(added, updated, skipped, 0, 0)
        }
    }

    private suspend fun <T> change(block: (ShelfState) -> Pair<ShelfState, T>): T = withContext(Dispatchers.IO) {
        awaitLoaded()
        val jobContext = currentCoroutineContext()
        synchronized(lock) {
            jobContext.ensureActive()
            if (!readable) throw ReadingShelfException(current.error)
            try {
                val (next, result) = block(current)
                if (next != current) commit(next.copy(error = ""))
                else if (current.error.isNotEmpty()) publish(current.copy(error = ""))
                result
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                val message = when (e) {
                    is ReadingShelfException -> e.message.orEmpty()
                    is IllegalArgumentException -> e.message ?: "书架操作参数无效"
                    else -> "书架保存失败，原记录已保留，请重试"
                }
                publish(current.copy(error = message))
                throw ReadingShelfException(message)
            }
        }
    }

    private fun load() = synchronized(lock) {
        try {
            val exists = disk.baseFile.exists() || File(disk.baseFile.path + ".bak").exists() ||
                File(disk.baseFile.path + ".new").exists()
            val restored = if (exists) disk.openRead().use { input ->
                val bytes = input.readBytesLimited(ShelfDiskCodec.MAX_BYTES)
                ShelfDiskCodec.decode(bytes)
            } else ShelfState(loaded = true)
            publish(restored)
            readable = true
        } catch (_: Exception) {
            readable = false
            publish(ShelfState(loaded = true, error = "书架读取失败，原文件已保留；请恢复备份后重新打开"))
        }
    }

    private fun commit(next: ShelfState) {
        val bytes = ShelfDiskCodec.encode(next)
        val parent = disk.baseFile.parentFile
        check(parent == null || parent.isDirectory || parent.mkdirs())
        var output: FileOutputStream? = null
        try {
            output = disk.startWrite()
            output.write(bytes)
            output.flush()
            output.fd.sync()
            disk.finishWrite(output)
            // Android AtomicFile may log a failed rename instead of throwing. Do not publish
            // a transaction while its .new file is still pending or the base is incomplete.
            check(!File(disk.baseFile.path + ".new").exists() &&
                disk.baseFile.isFile && disk.baseFile.length() == bytes.size.toLong())
        } catch (e: Exception) {
            try { disk.failWrite(output) } catch (_: Exception) { /* Keep original safe error. */ }
            throw e
        }
        publish(next)
    }

    private fun publish(next: ShelfState) {
        // Error-only transitions must retain the exact prior book list. JSONObject uses
        // reference equality, so re-cloning here would look like books changed after failure.
        val sameBooks = next.books === current.books
        val exposedBooks = if (sameBooks) mutableState.value.books
            else Collections.unmodifiableList(next.books.map { it.detached() })
        val stableBooks = if (sameBooks) current.books else Collections.unmodifiableList(next.books.toList())
        current = next.copy(books = stableBooks,
            groups = Collections.unmodifiableList(next.groups.toList()))
        mutableState.value = current.copy(books = exposedBooks)
    }
    private fun ShelfBook.detached(): ShelfBook = copy(origin = SnapshotCodec.copy(origin))
    private fun stamp(old: ShelfBook? = null): Long = maxOf(0L, clock(), old?.updatedAt ?: 0L)
    private fun checkCapacity(before: ShelfState, old: ShelfBook?) {
        require(old != null || before.books.size < ReadingShelfRules.MAX_BOOKS) { "书架已达5000本上限，请先移除部分书籍" }
    }
    private fun upsert(books: List<ShelfBook>, book: ShelfBook): List<ShelfBook> =
        if (books.any { it.key == book.key }) books.map { if (it.key == book.key) book else it } else books + book

    private fun displaySource(requested: String, origin: RecommendationSnapshot, previous: String = ""): String =
        requested.trim().ifBlank { previous }.ifBlank { origin.site?.name.orEmpty().trim() }
            .ifBlank {
                // Source IDs may contain authenticated URLs; never use them as display names.
                origin.pythonPath.substringAfterLast('/').substringBefore('?').substringBefore('#')
                    .takeIf { it.isNotBlank() && !it.contains("://") }.orEmpty()
            }.ifBlank { origin.kind.ifBlank { "书源" } }

    private fun merge(old: Vod, fresh: Vod): Vod = fresh.copy(
        author = fresh.author.ifBlank { old.author }, latest = fresh.latest.ifBlank { old.latest },
        wordCount = fresh.wordCount.ifBlank { old.wordCount },
        updateTime = fresh.updateTime.ifBlank { old.updateTime },
        vodName = fresh.vodName.ifBlank { old.vodName }, vodPic = fresh.vodPic.ifBlank { old.vodPic },
        vodPicHeaders = if (fresh.vodPic.isBlank()) old.vodPicHeaders else fresh.vodPicHeaders.ifBlank { old.vodPicHeaders },
        vodRemarks = fresh.vodRemarks.ifBlank { old.vodRemarks }, vodYear = fresh.vodYear.ifBlank { old.vodYear },
        vodArea = fresh.vodArea.ifBlank { old.vodArea }, typeName = fresh.typeName.ifBlank { old.typeName },
        vodContent = fresh.vodContent.ifBlank { old.vodContent }, vodPlayFrom = fresh.vodPlayFrom.ifBlank { old.vodPlayFrom },
        vodPlayUrl = fresh.vodPlayUrl.ifBlank { old.vodPlayUrl }, contentType = fresh.contentType.ifBlank { old.contentType },
    )

    companion object {
        @Volatile private var instance: ReadingShelfStore? = null
        fun get(context: Context): ReadingShelfStore = instance ?: synchronized(this) {
            instance ?: ReadingShelfStore(context.applicationContext).also { instance = it }
        }
    }
}

private fun java.io.InputStream.readBytesLimited(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        require(out.size().toLong() + count <= limit)
        out.write(buffer, 0, count)
    }
    return out.toByteArray()
}
