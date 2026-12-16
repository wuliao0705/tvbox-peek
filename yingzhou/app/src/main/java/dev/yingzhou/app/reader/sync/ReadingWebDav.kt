package dev.yingzhou.app.reader.sync

import android.content.Context
import dev.yingzhou.app.reader.bookshelf.*
import dev.yingzhou.app.reader.legado.LegadoStore
import dev.yingzhou.app.reader.legado.account.ReadingAccountStore
import dev.yingzhou.app.ui.player.RecommendationSnapshot
import dev.yingzhou.app.ui.player.SourceSearchCatalog
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory

/** Only this reserved account namespace contains WebDAV settings, encrypted by ReadingAccountStore. */
class ReadingDavConfig(val url: String, val username: String, val password: String, val directory: String = "Yingzhou/Reading") {
    override fun toString() = "ReadingDavConfig(redacted)"
    internal fun base(): HttpUrl {
        val parsed = url.trim().toHttpUrlOrNull() ?: throw IllegalArgumentException("请输入有效 HTTPS 地址")
        require(parsed.isHttps && parsed.username.isEmpty() && parsed.password.isEmpty() && parsed.query == null && parsed.fragment == null) { "地址须为 HTTPS，不能包含账号、查询或片段" }
        require(username.isNotBlank() && username.length <= 512 && ':' !in username && password.length <= 4000 && (username + password).none { it == '\r' || it == '\n' }) { "用户名或密码格式无效" }
        val segments = directory.trim('/').split('/')
        require(segments.size in 1..12 && segments.all { it.isNotBlank() && it != "." && it != ".." && it.length <= 160 && it.none { c -> c == '\\' || Character.isISOControl(c) } }) { "备份目录无效" }
        return parsed.newBuilder().apply {
            if (parsed.pathSegments.last() != "") addPathSegment("")
            segments.forEach(::addPathSegment)
            addPathSegment("")
        }.build()
    }
    companion object {
        const val SOURCE_ID = "app:reading:webdav"
        private const val KEY = "config_v1"
        fun load(): ReadingDavConfig? = ReadingAccountStore.get(SOURCE_ID, KEY).takeIf { it.isNotBlank() }?.let {
            val o = JSONObject(it); ReadingDavConfig(o.getString("url"), o.getString("username"), o.getString("password"), o.getString("directory"))
        }
        fun save(config: ReadingDavConfig) {
            config.base()
            ReadingAccountStore.put(SOURCE_ID, KEY, JSONObject().put("url", config.url.trim()).put("username", config.username)
                .put("password", config.password).put("directory", config.directory).toString())
        }
    }
}

data class ReadingRemoteBackup(val name: String, val size: Long, val modified: String)
class ReadingSyncException(message: String) : IOException(message)

/** An injectable transport lets offline tests observe every request without opening any socket. */
fun interface ReadingDavTransport { fun execute(request: Request): Response }

class ReadingWebDav(private val config: ReadingDavConfig, private val transport: ReadingDavTransport = defaultTransport()) {
    private val base = config.base()
    private val authorization = Credentials.basic(config.username, config.password, Charsets.UTF_8)

    /** 配置根地址（构造时已由 base() 校验，这里复用同一错误提示，不裸 !!）。 */
    private fun rootUrl(): HttpUrl = config.url.trim().toHttpUrlOrNull()
        ?: throw IllegalArgumentException("请输入有效 HTTPS 地址")
    @Volatile private var directoryMissing = false
    internal val isDirectoryMissing: Boolean get() = directoryMissing

    /** True means the endpoint responded but the configured backup collection is not created yet. */
    suspend fun verify(): Boolean = withContext(Dispatchers.IO) { listBlocking(); directoryMissing }
    suspend fun list(): List<ReadingRemoteBackup> = withContext(Dispatchers.IO) { listBlocking() }
    suspend fun upload(bytes: ByteArray): String = withContext(Dispatchers.IO) {
        require(bytes.size <= ReadingBackupCodec.MAX_BYTES) { "备份超过16 MiB上限" }
        ReadingBackupCodec.preview(bytes)
        // Create only the explicitly configured directory chain, after the Upload click.
        val root = rootUrl()
        var parent = root.newBuilder().apply { if (root.pathSegments.last() != "") addPathSegment("") }.build()
        config.directory.trim('/').split('/').forEach { segment ->
            parent = parent.newBuilder().addPathSegment(segment).addPathSegment("").build()
            request("MKCOL", parent, ByteArray(0), "application/octet-stream", 0).also {
                if (it.code !in setOf(201, 204, 405)) fail(it.code)
            }
        }
        val name = "reading-${System.currentTimeMillis()}-${UUID.randomUUID()}.json"
        val result = request("PUT", file(name), bytes, "application/json; charset=utf-8", 0, mapOf("If-None-Match" to "*"))
        if (result.code !in setOf(200, 201, 204)) fail(result.code)
        name
    }
    suspend fun download(backup: ReadingRemoteBackup): ByteArray = withContext(Dispatchers.IO) {
        require(backup.size <= ReadingBackupCodec.MAX_BYTES) { "备份超过16 MiB上限" }
        val result = request("GET", file(backup.name), limit = ReadingBackupCodec.MAX_BYTES)
        if (result.code != 200) fail(result.code)
        ReadingBackupCodec.preview(result.bytes)
        result.bytes
    }
    private fun file(name: String): HttpUrl {
        require(NAME.matches(name)) { "备份文件名无效" }
        return base.newBuilder().addPathSegment(name).build()
    }
    private fun listBlocking(): List<ReadingRemoteBackup> {
        directoryMissing = false
        val xml = "<?xml version=\"1.0\"?><d:propfind xmlns:d=\"DAV:\"><d:prop><d:resourcetype/><d:getcontentlength/><d:getlastmodified/></d:prop></d:propfind>"
        val result = request("PROPFIND", base, xml.toByteArray(), "application/xml; charset=utf-8", 1024 * 1024, mapOf("Depth" to "1"))
        // A missing configured collection is a valid first-connection state. Do not attempt
        // MKCOL during Verify/List; creation remains an explicit side effect of Upload only.
        if (result.code in setOf(404, 409)) {
            val root = rootUrl().newBuilder().apply {
                if (rootUrl().pathSegments.last() != "") addPathSegment("")
            }.build()
            val probe = request("PROPFIND", root, xml.toByteArray(), "application/xml; charset=utf-8", 1024 * 1024, mapOf("Depth" to "0"))
            if (probe.code != 207) fail(probe.code)
            // Parse even a probe: an HTML login page with HTTP 207 is not a DAV success.
            parseListing(probe.bytes, probe.url)
            directoryMissing = true
            return emptyList()
        }
        if (result.code != 207) fail(result.code)
        return parseListing(result.bytes, result.url)
    }
    internal fun parseListing(bytes: ByteArray, effectiveBase: HttpUrl = base): List<ReadingRemoteBackup> {
        require(bytes.size <= 1024 * 1024)
        // Reject entity declarations before parsing; Android and JVM parsers differ in feature support.
        val text = bytes.toString(Charsets.UTF_8)
        require(!text.contains("<!DOCTYPE", true) && !text.contains("<!ENTITY", true)) { "WebDAV列表包含不支持的XML声明" }
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true; isExpandEntityReferences = false }
        val builder = factory.newDocumentBuilder().apply { setEntityResolver { _, _ -> throw ReadingSyncException("不允许外部XML实体") } }
        val doc = builder.parse(bytes.inputStream())
        require(doc.documentElement.namespaceURI == "DAV:" && doc.documentElement.localName == "multistatus") { "服务器未返回WebDAV目录列表" }
        val rows = doc.getElementsByTagNameNS("DAV:", "response")
        require(rows.length <= 2001) { "备份目录文件过多，请使用专用目录" }
        val out = mutableListOf<ReadingRemoteBackup>()
        for (i in 0 until rows.length) {
            val row = rows.item(i) as? org.w3c.dom.Element ?: continue
            fun org.w3c.dom.Element.value(tag: String) = getElementsByTagNameNS("DAV:", tag).item(0)?.textContent.orEmpty()
            val target = effectiveBase.resolve(row.value("href")) ?: continue
            if (!sameOrigin(base, target) || target.query != null || target.fragment != null || target.username.isNotEmpty() || target.password.isNotEmpty()) continue
            if (target.encodedPath.substringBeforeLast('/') + "/" != effectiveBase.encodedPath) continue
            val name = target.pathSegments.lastOrNull().orEmpty()
            if (!NAME.matches(name)) continue
            val props = row.getElementsByTagNameNS("DAV:", "propstat")
            for (p in 0 until props.length) {
                val prop = props.item(p) as? org.w3c.dom.Element ?: continue
                if (!Regex("HTTP/[^ ]+ 200(?: .*|$)").matches(prop.value("status").trim())) continue
                if (prop.getElementsByTagNameNS("DAV:", "collection").length > 0) continue
                val size = prop.value("getcontentlength").trim().toLongOrNull() ?: -1L
                if (size < -1) continue
                out += ReadingRemoteBackup(name, size, prop.value("getlastmodified").take(100)); break
            }
        }
        return out.distinctBy { it.name }.sortedByDescending { it.name }
    }
    private data class Reply(val code: Int, val bytes: ByteArray, val url: HttpUrl)
    private fun request(method: String, target: HttpUrl, bytes: ByteArray? = null, type: String = "application/octet-stream", limit: Int, headers: Map<String, String> = emptyMap()): Reply {
        var url = target
        repeat(4) { hop ->
            require(sameOrigin(base, url) && url.username.isEmpty() && url.password.isEmpty()) { "已阻止跨站请求" }
            val req = Request.Builder().url(url).method(method, bytes?.toRequestBody(type.toMediaType()))
                .header("Authorization", authorization).header("Accept-Encoding", "identity")
                .apply { headers.forEach { (k, v) -> header(k, v) } }.build()
            transport.execute(req).use { response ->
                if (response.code in setOf(301, 302, 303, 307, 308)) {
                    require(hop < 3 && response.code != 303 && (method in setOf("GET", "PROPFIND") || response.code in setOf(307, 308))) { "WebDAV重定向不支持此操作" }
                    val next = response.header("Location")?.let(url::resolve) ?: throw ReadingSyncException("WebDAV重定向地址无效")
                    require(sameOrigin(base, next) && next.username.isEmpty() && next.password.isEmpty() && next.query == null && next.fragment == null) { "已阻止跨站或不安全重定向" }
                    url = next
                } else {
                    require(response.code != 206 && response.header("Content-Range") == null) { "不接受分段备份响应" }
                    val encoding = response.header("Content-Encoding").orEmpty()
                    require(encoding.isBlank() || encoding.equals("identity", true)) { "服务器未遵守未压缩传输要求" }
                    val body = response.body
                    require(body == null || body.contentLength() <= maxOf(limit, 4096)) { "服务器响应过大" }
                    val payload = if (limit > 0 && response.isSuccessful) body?.byteStream()?.use { bounded(it, limit) } ?: ByteArray(0) else ByteArray(0)
                    return Reply(response.code, payload, url)
                }
            }
        }
        throw ReadingSyncException("WebDAV重定向次数过多")
    }
    private fun fail(code: Int): Nothing = throw ReadingSyncException(when (code) {
        401, 403 -> "WebDAV认证失败，请检查账号及目录权限"
        404, 409 -> "WebDAV目录不存在，请检查地址；上传会创建备份子目录"
        412 -> "远端已有同名备份，未覆盖，请重试"
        else -> "WebDAV操作失败（HTTP $code），本地记录未清除"
    })
    companion object {
        private val NAME = Regex("reading-[0-9]{1,19}-[0-9a-fA-F-]{36}\\.json")
        internal fun sameOrigin(a: HttpUrl, b: HttpUrl) = a.scheme == b.scheme && a.host == b.host && a.port == b.port
        private fun defaultTransport(): ReadingDavTransport {
            val client = dev.yingzhou.app.net.SharedHttp.builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS)
                .writeTimeout(25, TimeUnit.SECONDS).callTimeout(45, TimeUnit.SECONDS).followRedirects(false)
                .followSslRedirects(false).retryOnConnectionFailure(false).cookieJar(CookieJar.NO_COOKIES).build()
            return ReadingDavTransport { client.newCall(it).execute() }
        }
        private fun bounded(input: java.io.InputStream, limit: Int): ByteArray {
            val out = ByteArrayOutputStream(); val buffer = ByteArray(8192)
            while (true) { val n = input.read(buffer); if (n < 0) break; require(out.size().toLong() + n <= limit) { "服务器响应过大" }; out.write(buffer, 0, n) }
            return out.toByteArray()
        }
    }
}

/** No source IDs/definitions, original chapter tokens, cover URLs, headers or accounts are exported. */
data class ReadingBackupPreview(val createdAt: Long, val books: Int, val groups: Int, val positions: Int, val preferences: Int)
data class ReadingRestoreResult(val added: Int, val updated: Int, val skippedSources: Int, val positions: Int, val preferences: Int)
internal data class PortableBook(val key: String, val source: String, val id: String, val title: String, val author: String,
    val sourceName: String, val group: String, val pinned: Boolean, val createdAt: Long, val updatedAt: Long,
    val lastReadAt: Long, val groupIndex: Int, val chapterIndex: Int, val chapterName: String)
internal data class PortableShelf(val books: List<PortableBook>, val groups: List<String>)
internal data class BackupData(val createdAt: Long, val shelf: PortableShelf, val progress: Map<String, Any>, val ui: Map<String, Any>)

object ReadingBackupCodec {
    const val MAX_BYTES = 16 * 1024 * 1024
    private val HASH = Regex("[0-9a-f]{64}")
    private val POSITION = Regex("(?:p|text|rich)_[0-9a-f]{64}")
    internal fun sourceHash(id: String): String = MessageDigest.getInstance("SHA-256").digest(id.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }
    internal fun shelf(state: ShelfState): ByteArray {
        val books = JSONArray()
        state.books.forEach { b ->
            // Authenticated book URLs cannot be safely reconstructed. Redact these IDs entirely.
            val id = safeBookId(b.vod.vodId)
            books.put(JSONObject().put("key", b.key).put("source", sourceHash(b.origin.sourceId)).put("id", id)
                .put("title", b.vod.vodName.take(500)).put("author", b.vod.author.take(500))
                .put("sourceName", b.sourceName.take(200)).put("group", b.group).put("pinned", b.pinned)
                .put("createdAt", b.createdAt).put("updatedAt", b.updatedAt).put("lastReadAt", b.lastReadAt)
                .put("groupIndex", b.groupIndex).put("chapterIndex", b.chapterIndex).put("chapterName", b.chapterName.take(500)))
        }
        return JSONObject().put("version", 1).put("groups", JSONArray(state.groups)).put("books", books).toString().toByteArray(Charsets.UTF_8)
            .also { require(it.size <= MAX_BYTES) { "书架备份过大" }; decodeShelf(it) }
    }
    private fun safeBookId(id: String): String {
        if (id.length > 4096 || id.any { Character.isISOControl(it) } || id.startsWith("//")) return ""
        val url = id.toHttpUrlOrNull()
        if (url != null && (url.username.isNotEmpty() || url.password.isNotEmpty() || url.query != null || url.fragment != null)) return ""
        if (url == null && (id.contains('?') || id.contains('#') || id.contains('@') || id.contains('=') || id.contains("://"))) return ""
        return id
    }
    internal fun decodeShelf(bytes: ByteArray): PortableShelf = parseShelf(json(bytes))
    private fun parseShelf(o: JSONObject): PortableShelf {
        keys(o, setOf("version", "groups", "books")); require(number(o, "version") == 1L)
        val ga = o.getJSONArray("groups"); require(ga.length() in 1..5001)
        val groups = (0 until ga.length()).map { ga.get(it).let { n -> require(n is String && ReadingShelfRules.groupName(n) == n); n } }
        require(groups.first() == ReadingShelfRules.DEFAULT_GROUP && groups.distinct().size == groups.size)
        val ba = o.getJSONArray("books"); require(ba.length() <= ReadingShelfRules.MAX_BOOKS)
        val books = (0 until ba.length()).map { i ->
            val b = ba.getJSONObject(i)
            keys(b, setOf("key", "source", "id", "title", "author", "sourceName", "group", "pinned", "createdAt", "updatedAt", "lastReadAt", "groupIndex", "chapterIndex", "chapterName"))
            val book = PortableBook(text(b, "key", 64), text(b, "source", 64), text(b, "id", 4096), text(b, "title", 500), text(b, "author", 500), text(b, "sourceName", 200), text(b, "group", 80),
                b.get("pinned").let { require(it is Boolean); it }, number(b, "createdAt"), number(b, "updatedAt"), number(b, "lastReadAt"), index(b, "groupIndex"), index(b, "chapterIndex"), text(b, "chapterName", 500))
            require(HASH.matches(book.key) && HASH.matches(book.source) && book.group in groups)
            require(book.id == safeBookId(book.id) && book.createdAt <= book.updatedAt && book.lastReadAt <= book.updatedAt)
            book
        }
        require(books.distinctBy { it.key }.size == books.size)
        return PortableShelf(books, groups)
    }
    internal fun assemble(shelf: ByteArray, progress: Map<String, *>, ui: Map<String, *>, now: Long): ByteArray {
        decodeShelf(shelf)
        fun selected(values: Map<String, *>, store: String): JSONObject = JSONObject().apply {
            values.forEach { (key, value) -> if (allowed(store, key, value)) put(key, value) }
        }
        return JSONObject().put("format", "yingzhou-reading").put("version", 1).put("createdAt", now)
            .put("shelf", json(shelf)).put("reader_progress_v1", selected(progress, "reader_progress_v1"))
            .put("reader_ui_v2", selected(ui, "reader_ui_v2")).toString().toByteArray(Charsets.UTF_8)
            .also { decode(it) }
    }
    fun preview(bytes: ByteArray): ReadingBackupPreview = decode(bytes).let { data ->
        val all = data.progress + data.ui
        ReadingBackupPreview(data.createdAt, data.shelf.books.size, data.shelf.groups.size,
            all.keys.count { POSITION.matches(it) }, all.keys.count { !POSITION.matches(it) && !it.startsWith("time_") })
    }
    internal fun decode(bytes: ByteArray): BackupData {
        val o = json(bytes)
        keys(o, setOf("format", "version", "createdAt", "shelf", "reader_progress_v1", "reader_ui_v2"))
        require(o.get("format") == "yingzhou-reading" && number(o, "version") == 1L) { "不支持的阅读备份格式" }
        val createdAt = number(o, "createdAt")
        require(createdAt <= System.currentTimeMillis() + 24 * 60 * 60 * 1000L) { "备份日期无效" }
        fun values(store: String): Map<String, Any> {
            val p = o.getJSONObject(store); require(p.length() <= 4000)
            return p.keys().asSequence().associateWith { key -> p.get(key).also { require(allowed(store, key, it)) { "备份含不允许的阅读设置" } } }
                .also { v -> v.keys.filter { it.startsWith("time_") }.forEach { require(v.containsKey(it.removePrefix("time_"))) } }
        }
        return BackupData(createdAt, parseShelf(o.getJSONObject("shelf")), values("reader_progress_v1"), values("reader_ui_v2"))
    }
    private fun allowed(store: String, key: String, value: Any?): Boolean {
        fun intIn(min: Int, max: Int) = (value is Int || value is Long) && (value as Number).toLong() in min.toLong()..max.toLong()
        if (key.startsWith("time_")) {
            val target = key.removePrefix("time_")
            return POSITION.matches(target) && (if (store == "reader_progress_v1") target.startsWith("p_") else !target.startsWith("p_")) &&
                (value is Long || value is Int) && (value as Number).toLong() in 0..(System.currentTimeMillis() + 86400000L)
        }
        if (POSITION.matches(key)) return if (store == "reader_progress_v1") key.startsWith("p_") && value is String && value.matches(Regex("[0-9]{1,10},[0-9]{1,10}")) && value.split(',').all { it.toIntOrNull() != null }
            else !key.startsWith("p_") && intIn(0, Int.MAX_VALUE)
        return if (store == "reader_progress_v1") when (key) {
            "font" -> value is Number && value.toDouble().isFinite() && value.toDouble() in 14.0..34.0
            "line" -> value is Number && value.toDouble().isFinite() && value.toDouble() in 1.2..2.5
            "theme" -> intIn(0, 7)
            "serif", "horizontal" -> value is Boolean
            else -> false
        } else when (key) {
            "use_app_wallpaper", "text_paged" -> value is Boolean
            "daylight" -> intIn(0, 7)
            "scroll_dp" -> intIn(12, 72)
            "zones" -> value is String && value.split(',').let { z -> z.size == 9 && "MENU" in z && z.all { it in setOf("PREV", "MENU", "NEXT", "DIRECTORY", "PREV_CHAPTER", "NEXT_CHAPTER", "NIGHT", "TYPE") } }
            else -> false
        }
    }
    internal fun mergeValues(local: Map<String, *>, incoming: Map<String, Any>): Map<String, Any> = buildMap {
        incoming.filterKeys { !it.startsWith("time_") }.forEach { (key, value) ->
            val time = "time_$key"
            val remoteTime = (incoming[time] as? Number)?.toLong() ?: 0L
            val localTime = (local[time] as? Number)?.toLong()
            // Untimestamped settings/old offsets are fill-only. Equal timestamps always keep local.
            if (!local.containsKey(key) || (POSITION.matches(key) && localTime != null && remoteTime > localTime)) {
                put(key, value); incoming[time]?.let { put(time, it) }
            }
        }
    }
    internal fun json(bytes: ByteArray): JSONObject {
        require(bytes.size in 1..MAX_BYTES) { "阅读备份为空或超过16 MiB" }
        val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        val parser = JSONTokener(text); val root = parser.nextValue() as? JSONObject ?: error("备份根节点无效")
        require(parser.nextClean() == '\u0000') { "备份包含多余内容" }; return root
    }
    private fun keys(o: JSONObject, expected: Set<String>) { require(o.keys().asSequence().toSet() == expected) { "备份字段无效" } }
    private fun text(o: JSONObject, key: String, max: Int): String = o.get(key).let { require(it is String && it.length <= max && it.none { c -> Character.isISOControl(c) }); it }
    private fun number(o: JSONObject, key: String): Long = o.get(key).let { require(it is Long || it is Int); (it as Number).toLong().also { n -> require(n >= 0 && n <= System.currentTimeMillis() + 86400000L) } }
    private fun index(o: JSONObject, key: String) = number(o, key).also { require(it <= Int.MAX_VALUE) }.toInt()
}

/** All network methods live on ReadingWebDav; constructing this local backup service is offline. */
class ReadingBackupService(context: Context, private val shelf: ReadingShelfStore = ReadingShelfStore.get(context)) {
    private val app = context.applicationContext
    private fun prefs(name: String) = app.getSharedPreferences(name, Context.MODE_PRIVATE)
    suspend fun exportBackup(): ByteArray = withContext(Dispatchers.IO) {
        ReadingBackupCodec.assemble(shelf.exportBackup(), prefs("reader_progress_v1").all, prefs("reader_ui_v2").all, System.currentTimeMillis())
    }
    /** The downloaded bytes shown in preview are the exact bytes restored; no second network read. */
    suspend fun restore(bytes: ByteArray): ReadingRestoreResult = withContext(Dispatchers.IO) {
        val data = ReadingBackupCodec.decode(bytes) // Validate everything before the first mutation.
        restoreGate.lock()
        try {
            // Complete or roll back this short local transaction even if the dialog disappears.
            withContext(NonCancellable) {
                val mutations = mutableListOf<PreferenceChange>()
                try {
                    for ((name, incoming) in listOf("reader_progress_v1" to data.progress, "reader_ui_v2" to data.ui)) {
                        val store = prefs(name)
                        val previous = store.all.toMap()
                        val changes = ReadingBackupCodec.mergeValues(previous, incoming)
                        if (changes.isNotEmpty()) {
                            mutations += PreferenceChange(name, previous, changes)
                            check(store.edit().apply { changes.forEach { (k, v) -> putValue(this, k, v) } }.commit())
                        }
                    }
                    val result = shelf.mergeBackup(ReadingBackupCodec.json(bytes).getJSONObject("shelf").toString().toByteArray(Charsets.UTF_8))
                    val keys = mutations.flatMap { it.changes.keys }
                    val positionKey = Regex("(?:p|text|rich)_[0-9a-f]{64}")
                    result.copy(positions = keys.count { positionKey.matches(it) },
                        preferences = keys.count { !it.startsWith("time_") && !positionKey.matches(it) })
                } catch (e: Exception) {
                    var rollbackOk = true
                    mutations.asReversed().forEach { mutation ->
                        val store = prefs(mutation.name)
                        val present = store.all
                        val edit = store.edit()
                        mutation.changes.forEach { (key, value) ->
                            // Do not roll back a fresh position saved concurrently by the reader.
                            val normalized = normalize(key, value)
                            if (present[key] == normalized) {
                                val old = mutation.previous[key]
                                if (old == null) edit.remove(key) else putValue(edit, key, old)
                            }
                        }
                        if (!edit.commit()) rollbackOk = false
                    }
                    throw ReadingSyncException(if (rollbackOk) "恢复未完成，原书架和阅读设置已保留" else "恢复未完成，书架未清除；部分设置回退失败，请检查存储空间")
                }
            }
        } finally { restoreGate.unlock() }
    }
    private data class PreferenceChange(val name: String, val previous: Map<String, *>, val changes: Map<String, Any>)
    private fun normalize(key: String, value: Any): Any = if (key in setOf("font", "line")) (value as Number).toFloat()
        else if (key.startsWith("time_")) (value as Number).toLong() else if (value is Number) value.toInt() else value
    private fun putValue(edit: android.content.SharedPreferences.Editor, key: String, value: Any) {
        when (val v = normalize(key, value)) {
            is String -> edit.putString(key, v)
            is Boolean -> edit.putBoolean(key, v)
            is Float -> edit.putFloat(key, v)
            is Long -> edit.putLong(key, v)
            is Int -> edit.putInt(key, v)
            else -> error("不支持的阅读偏好")
        }
    }
    companion object { private val restoreGate = kotlinx.coroutines.sync.Mutex() }
}
