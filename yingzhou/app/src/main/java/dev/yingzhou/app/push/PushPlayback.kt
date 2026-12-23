package dev.yingzhou.app.push

import android.content.Context
import dev.yingzhou.app.data.*
import dev.yingzhou.app.player.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import dev.yingzhou.app.data.getStringSafe

/** Push owns source identity and transient leases; PlaybackService remains the only player owner. */
object PushPlayback {
    private val leases = ConcurrentHashMap<String, AutoCloseable>()
    private val restoring = ConcurrentHashMap.newKeySet<String>()
    private val cleanup = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    fun release(key: String): Boolean {
        if (!key.startsWith("push-lease:")) return false
        leases.remove(key)?.let { lease -> cleanup.launch { lease.close() } }
        return true
    }
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("push_history_v1", Context.MODE_PRIVATE)
    suspend fun play(context: Context, payload: PushPayload, token: String, mode: PushMode,
        torrent: AutoCloseable? = null, selected: TorrentMedia? = null, id: String = UUID.randomUUID().toString(),
        resumeMs: Long = 0): PlaybackItem {
        val source = "push:$id"
        val title = payload.title.ifBlank { selected?.name?.substringAfterLast('/') ?: android.net.Uri.parse(payload.url).lastPathSegment?.takeIf { it.isNotBlank() } ?: "推送媒体" }
        val key = if (torrent != null) "push-lease:$id:${UUID.randomUUID()}" else ""
        val group = PlayGroup(mode.label, listOf(Episode(title, token)))
        val vod = Vod(vodId = id, vodName = title, vodRemarks = "推送播放", typeName = "推送", vodPlayFrom = mode.label)
        val item = PlaybackItem(title, title, payload.playerData(), source, id, 0, 0, token, resumeMs, vod,
            listOf(group), "", sourceKey = key, pythonPath = "", sourceKind = "PUSH")
        if (torrent != null) leases[key] = torrent
        var accepted: PlaybackItem = item
        var handedOff = false
        try {
            withContext(Dispatchers.Main.immediate) {
                val connection = PlaybackConnection(context)
                try {
                    connection.bind()
                    val service = withTimeout(8_000) { connection.service.filterNotNull().first() }
                    currentCoroutineContext().ensureActive()
                    check(!service.isStopped) { "播放服务已停止，请重试" }
                    service.accept(item)
                    // 交接确认：活动媒体确实是本次请求才算成功，
                    // 不能 accept 后就假装成功、把后续失败吞掉还写成功历史。
                    val active = service.activeItem()
                        ?: error("播放服务未接受媒体，请重试")
                    check(active.sourceId == source) { "播放服务活动媒体与本次推送不一致，请重试" }
                    accepted = active
                    handedOff = true
                    runCatching { PlaybackNavigation.requestActive() }
                } finally { connection.close() }
            }
        } catch (e: Throwable) {
            // 未确认交接才释放租约；异常一律上抛，不假装已交给播放器。
            if (!handedOff) release(key)
            throw e
        }
        // Persist the decoded payload plus original token, never a short-lived torrent HTTP endpoint.
        withContext(NonCancellable + Dispatchers.IO) {
            val obj = JSONObject().put("id", id).put("token", token).put("mode", mode.name).put("title", title)
                .put("url", if (torrent != null) "" else payload.url).put("format", payload.format)
                .put("subtitle", payload.subtitle)
                // 鉴权头（网盘/WebDAV）不落盘，历史恢复时直链失效会明确报错重新推送。
                .put("headers", JSONObject(payload.headers.filterKeys { !it.equals("Authorization", true) }))
                .put("fileIndex", selected?.index ?: -1)
            val p = prefs(context); val old = p.all.keys.toList()
            val edit = p.edit().putString(source, obj.toString())
            if (old.size > 150) old.take(old.size - 150).forEach { edit.remove(it) }
            edit.commit()
        }
        return accepted
    }
    /** Call this before activating browsing sources on a history card with sourceId=push:*. */
    suspend fun restore(context: Context, sourceId: String, resumeMs: Long = 0): PlaybackItem {
        // 防重入：磁力恢复最长等元数据 120 秒，连点不能开出多个 lease 竞态。
        check(restoring.add(sourceId)) { "正在恢复这条推送记录，请稍候" }
        try {
        val obj = withContext(Dispatchers.IO) {
            val text = prefs(context).getStringSafe(sourceId, null) ?: error("推送记录已不存在，请重新推送")
            runCatching { JSONObject(text) }.getOrElse {
                // 损坏的推送历史记录清掉，避免每次点开都崩/报错
                prefs(context).edit().remove(sourceId).apply()
                error("推送记录已损坏并清理，请重新推送")
            }
        }
        val mode = runCatching { PushMode.valueOf(obj.optString("mode")) }.getOrElse {
            withContext(Dispatchers.IO) { prefs(context).edit().remove(sourceId).apply() }
            error("推送记录已损坏并清理，请重新推送")
        }
        val token = obj.optString("token").takeIf { it.isNotBlank() }
            ?: error("推送记录已损坏并清理，请重新推送")
        var lease: AutoCloseable? = null
        try {
            val file: TorrentMedia?
            var payload: PushPayload
            if (mode == PushMode.MAGNET && Ed2kLink.extract(token) != null) {
                val link = Ed2kLink.extract(token)!!
                val ed2k = Ed2kLease.open(link, java.io.File(context.cacheDir, "push-ed2k")) { }
                lease = ed2k
                file = ed2k.file
                payload = PushPayload(ed2k.select(), obj.optString("title").ifBlank { ed2k.info.name },
                    obj.optString("format").ifBlank { ed2k.info.extension },
                    subtitle = obj.optString("subtitle"))
            } else if (mode == PushMode.MAGNET) {
                // token 或为 magnet 链接，或为 torrent-file:<sha256>.torrent 标记
                // （种子已复制到私有目录，恢复不依赖 SAF 授权）。
                val source = if (token.startsWith("torrent-file:")) {
                    val torrentFile = java.io.File(
                        java.io.File(context.filesDir, "push-torrents"),
                        token.removePrefix("torrent-file:"))
                    require(torrentFile.isFile) { "种子文件已被清理，请重新导入 .torrent" }
                    torrentFile.absolutePath
                } else {
                    // 旧记录 token 可能是整段分享文案或 thunder 壳：恢复时同样抽取/解内层。
                    val raw = token.trim()
                    when {
                        raw.startsWith("thunder://", true) ->
                            MagnetLink.decodeThunder(raw)?.takeIf { MagnetLink.isValid(it) }
                                ?: error("迅雷链接内层不是磁力链接，请重新推送")
                        else -> MagnetLink.extract(raw) ?: error(MagnetLink.errorMessage(raw))
                    }
                }
                val torrentLease = TorrentLease.open(source, java.io.File(context.cacheDir, "push-torrent")) { }
                lease = torrentLease
                file = torrentLease.files.firstOrNull { it.index == obj.optInt("fileIndex", -1) } ?: error("原媒体文件已不存在")
                val subtitle = torrentLease.subtitleUrl(file) ?: obj.optString("subtitle")
                payload = PushPayload(torrentLease.select(file), obj.optString("title"),
                    obj.optString("format"), subtitle = subtitle)
            } else if (mode == PushMode.PARSE || mode == PushMode.INTERFACE || mode == PushMode.CLOUD) {
                // 解析/接口/网盘的存档直链多为过期签名地址：用原 token 重新解析，
                // 不再拿旧直链必 403。网盘文件列表型记录需重新选文件时明确报错。
                file = null
                payload = if (mode == PushMode.CLOUD) {
                    when (val result = dev.yingzhou.app.cloudpan.CloudPanResolver.resolve(
                        token, dev.yingzhou.app.cloudpan.CloudPanStore(context))) {
                        is dev.yingzhou.app.cloudpan.CloudPanResolver.Result.Playable -> result.payload
                        is dev.yingzhou.app.cloudpan.CloudPanResolver.Result.FileList ->
                            error("网盘分享含多个文件，请在推送中重新打开选择")
                    }
                } else PushResolver(context).resolve(token, mode)
                if (payload.subtitle.isBlank() && obj.optString("subtitle").isNotBlank())
                    payload = payload.copy(subtitle = obj.optString("subtitle"))
            } else {
                file = null
                payload = PushPayloadCodec.decode(JSONObject().put("url", obj.optString("url")).put("title", obj.optString("title"))
                    .put("format", obj.optString("format")).put("headers", obj.optJSONObject("headers") ?: JSONObject()).toString())
                    .copy(subtitle = obj.optString("subtitle"))
                if (payload.url.startsWith("content:")) {
                    val uri = android.net.Uri.parse(payload.url)
                    require(context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }) {
                        "本地文件的持久读取授权已失效，请在推送中重新选择文件"
                    }
                    try { PushResolver(context).resolve(payload.url, PushMode.DIRECT) }
                    catch (e: SecurityException) { error("本地文件读取授权已失效，请重新选择文件") }
                }
            }
            val owned = lease; lease = null // play owns cleanup even when binding is cancelled
            return play(context, payload, token, mode, owned, file, obj.optString("id").ifBlank { sourceId }, resumeMs)
        } catch (e: Throwable) { withContext(NonCancellable + Dispatchers.IO) { lease?.close() }; throw e }
        } finally { restoring.remove(sourceId) }
    }
    /** Single-episode PUSH groups never need global repository resolution. */
    suspend fun resolveToken(sourceId: String, token: String): PlayerData {
        val active = PlaybackService.state.value.item
        require(active?.sourceId == sourceId && active.episodeToken == token) { "推送会话已结束，请从推送历史重新打开" }
        return active.data
    }
}
