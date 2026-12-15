package dev.yingzhou.app.subscription

import dev.yingzhou.app.data.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** One load per site at a time. Never hold the LRU lock over a download or parse. */
internal class LivePlaylistCache(private val download: (SubscriptionSite) -> SubscriptionDownload) {
    private class Slot {
        val mutex = Mutex()
        var snapshot: Snapshot? = null
        var users = 0 // Includes waiters; an in-flight slot cannot be evicted.
    }
    private class Snapshot(val site: SubscriptionSite, val text: String?, val list: LivePlaylist) {
        val loaded = System.nanoTime()
    }
    private val slots = LinkedHashMap<String, Slot>(4, 0.75f, true)
    private fun trim() {
        val iterator = slots.entries.iterator()
        while (slots.size > 3 && iterator.hasNext()) {
            if (iterator.next().value.users == 0) iterator.remove()
        }
    }

    suspend fun get(site: SubscriptionSite): LivePlaylist {
        val slot = synchronized(slots) {
            slots.getOrPut(site.id) { Slot() }.also { it.users++; trim() }
        }
        try { return slot.mutex.withLock {
            val text = (site.raw.opt("yzPlaylistText") as? String)?.takeIf { it.isNotBlank() }
            slot.snapshot?.let { cached ->
                val old = cached.site
                // Imported sites get new raw objects on refresh. LocalSourceStore rebuilds them on every read.
                if (old.api == site.api && old.headers == site.headers && cached.text == text &&
                    (text != null || ((old.raw === site.raw || site.groupId == "local") &&
                        System.nanoTime() - cached.loaded < 300_000_000_000L))) return@withLock cached.list
            }
            val list = if (text != null) LivePlaylist.parse(site.api, text) else {
                if (site.api.toHttpUrlOrNull() == null) throw YingzhouException("直播列表需要 HTTP(S) 地址或导入文本")
                val response = download(site)
                LivePlaylist.parse(response.url, response.text())
            }
            slot.snapshot = Snapshot(site, text, list)
            list
        } } finally {
            synchronized(slots) { slot.users--; trim() }
        }
    }
}

private const val LIMIT = 60
private const val DEFAULT_GROUP = "直播"
private data class Channel(val name: String, val url: String, val group: String, val logo: String) {
    fun vod(): Vod {
        // PlayUrlParser treats # and $$$ as separators. Keep the display title intact.
        val label = name.replace('#', '＃').replace('$', '＄')
        val link = url.replace("$$$", "%24%24%24")
        return Vod(vodId = url, vodName = name, vodPic = logo, typeName = group,
            vodPlayFrom = DEFAULT_GROUP, vodPlayUrl = "$label\$$link")
    }
}

internal class LivePlaylist private constructor(private val byUrl: Map<String, Channel>) {
    private val groups = byUrl.values.groupBy { it.group }
    private val classes = groups.keys.map { VodClass(it, it) }
    fun home() = HomeData(classes, byUrl.values.take(LIMIT).map { it.vod() })
    fun detail(id: String) = byUrl[id]?.vod()
    fun category(group: String, page: Int) = groups[group].orEmpty().page(page)
    fun search(key: String, page: Int) = byUrl.values.filter { it.name.contains(key, true) }.page(page)

    private fun List<Channel>.page(requested: Int): PageData {
        val page = requested.coerceAtLeast(1)
        val start = ((page - 1L) * LIMIT).coerceAtMost(size.toLong()).toInt()
        val items = subList(start, minOf(start + LIMIT, size)).map { it.vod() }
        return PageData(items, page, (size + LIMIT - 1) / LIMIT, size, LIMIT)
    }

    companion object {
        suspend fun parse(origin: String, text: String): LivePlaylist {
            val base = origin.toHttpUrlOrNull()
            val out = linkedMapOf<String, Channel>()
            var group = DEFAULT_GROUP
            var info: Info? = null
            var m3u = false
            val context = currentCoroutineContext()
            for ((index, raw) in text.lineSequence().withIndex()) {
                if (index % 256 == 0) context.ensureActive()
                val line = raw.trim().removePrefix("\uFEFF").trimStart()
                when {
                    line.isEmpty() -> continue
                    line.startsWith("#EXTM3U", true) -> m3u = true
                    line.startsWith("#EXTINF:", true) -> {
                        m3u = true
                        info = metadata(line)
                    }
                    line.startsWith("#EXTGRP:", true) -> {
                        val current = info ?: Info()
                        if (current.group.isBlank()) info = current.copy(group = line.substringAfter(':').trim())
                    }
                    line.startsWith('#') -> continue // No options, headers, includes or scripts.
                    else -> {
                        val pending = info
                        info = null // Even a malformed URL consumes its EXTINF.
                        val comma = line.indexOfAny(charArrayOf(',', '，'))
                        val txt = pending == null && comma >= 0 && !line.startsWith("http://", true) &&
                            !line.startsWith("https://", true) && !line.startsWith("//")
                        val value = if (txt) line.substring(comma + 1).trim() else line
                        val title = if (txt) line.take(comma).trim() else pending?.name.orEmpty()
                        if (txt && value.equals("#genre#", true)) {
                            group = title.ifBlank { DEFAULT_GROUP }
                            continue
                        }
                        if (!txt && !m3u && !line.startsWith('/') && !line.startsWith('.') &&
                            !line.contains("://") && !line.endsWith(".m3u8", true)) continue
                        val url = resolve(base, value) ?: continue
                        if (url in out) continue
                        out[url] = Channel(title.ifBlank { "频道${out.size + 1}" }, url,
                            pending?.group.orEmpty().ifBlank { group }, resolve(base, pending?.logo.orEmpty()).orEmpty())
                        if (out.size == 20_000) break
                    }
                }
            }
            return LivePlaylist(out)
        }
    }
}

private data class Info(val name: String = "", val group: String = "", val logo: String = "")

// Consume whole attribute values so commas in quoted names or logos are not title delimiters.
private val token = Regex("""\b([\w-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s,]+))|,""")
private fun metadata(line: String): Info {
    var name = ""
    var group = ""
    var logo = ""
    for (match in token.findAll(line)) {
        if (match.value == ",") {
            name = line.substring(match.range.last + 1).trim().ifBlank { name }
            break
        }
        val value = (match.groups[2] ?: match.groups[3] ?: match.groups[4])?.value?.trim().orEmpty()
        when (match.groupValues[1].lowercase()) {
            "tvg-name" -> name = value
            "group-title" -> group = value
            "tvg-logo" -> logo = value
        }
    }
    return Info(name, group, logo)
}

private fun resolve(base: HttpUrl?, value: String): String? {
    // Fragments are not part of the HTTP request. Never apply inline player/header options.
    val path = value.substringBefore('#').substringBefore('|').trim()
    if (path.isEmpty() || path.any { it.isISOControl() || it == '\\' }) return null
    val url = when {
        path.startsWith("http://", true) || path.startsWith("https://", true) -> path.toHttpUrlOrNull()
        ':' in path.substringBefore('/').substringBefore('?') -> null
        else -> base?.resolve(path)
    }
    return url?.toString()
}
