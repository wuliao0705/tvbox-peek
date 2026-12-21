package dev.yingzhou.app.reader

import android.content.Context
import io.legado.app.data.appDb
import io.legado.app.data.entities.BookSource
import io.legado.app.utils.GSON
import io.legado.app.utils.fromJsonArray
import io.legado.app.utils.fromJsonObject
import dev.yingzhou.app.data.getBooleanSafe

// 作者：无聊
// 阅读首启空源修复（2026-12-18）：Archive 整套嵌入后首启书源管理为空，
// 发现页无源可出书。默认书源（番茄 v31/爱丽丝/速读谷，用户精选三源）
// 随包资产首启自动导入 Archive 书源库：
// - 幂等：bookSourceUrl 已存在一律跳过，绝不覆盖老用户改过的源/开关/排序；
// - 一次性标记只在导入成功后落盘，失败下次启动重试；
// - 用户删掉默认源后标记仍在，不会复活塞回（尊重删除）。
// 快捷导入的书源 JSON 也走这里直达 Archive，不再复制剪贴板绕旧阅读页。

object ArchiveDefaultSources {

    private const val PREFS = "yingzhou_reader"
    private const val KEY_DONE = "archive_default_sources_v1"
    private const val ASSET = "reader/default-book-sources.json"

    data class ImportResult(val added: Int, val updated: Int, val skipped: Int) {
        val total get() = added + updated + skipped
    }

    /** 纯逻辑：按已有 url→lastUpdateTime 规划导入动作，可单测。 */
    enum class Action { ADD, UPDATE, SKIP }

    fun plan(existing: Map<String, Long>, incomingUrl: String, incomingUpdateTime: Long,
             allowUpdate: Boolean): Action {
        val local = existing[incomingUrl] ?: return Action.ADD
        return if (allowUpdate && incomingUpdateTime > local) Action.UPDATE else Action.SKIP
    }

    @Volatile private var running = false

    /** 首启自动导入（后台线程调用；重复调用安全）。返回本次新增数，失败 -1。 */
    fun ensureImported(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBooleanSafe(KEY_DONE, false)) return 0
        synchronized(this) {
            if (running) return 0
            running = true
        }
        try {
            val json = context.assets.open(ASSET).bufferedReader().use { it.readText() }
            // 默认源永不覆盖已有：allowUpdate=false
            val result = importJson(json, allowUpdate = false)
            if (result.total == 0) return -1
            prefs.edit().putBoolean(KEY_DONE, true).apply()
            return result.added
        } catch (e: Exception) {
            android.util.Log.e("ArchiveDefaultSources", "默认书源导入失败，下次重试", e)
            return -1
        } finally {
            running = false
        }
    }

    /**
     * 书源 JSON（数组或单对象）导入 Archive 书源库。
     * allowUpdate=true（用户主动快捷导入）：已有源仅当导入版 lastUpdateTime
     * 更新才覆盖，与 Archive 自带导入冲突口径一致；同版/旧版跳过不回滚。
     * 须在 IO 线程调用（Room 同步 DAO）。
     */
    fun importJson(json: String, allowUpdate: Boolean): ImportResult {
        val sources = parse(json)
        if (sources.isEmpty()) return ImportResult(0, 0, 0)
        val dao = appDb.bookSourceDao
        var added = 0; var updated = 0; var skipped = 0
        // 新源排到现有源之后，不打乱老用户排序；首启空库则按资产顺序 0..n
        var nextOrder = (runCatching { dao.maxOrder }.getOrDefault(-1)) + 1
        val seen = HashSet<String>()
        for (source in sources) {
            val url = source.bookSourceUrl.trim()
            if (url.isEmpty() || !seen.add(url)) { skipped++; continue }
            val local = dao.getBookSource(url)
            val existing = if (local == null) emptyMap() else mapOf(url to local.lastUpdateTime)
            when (plan(existing, url, source.lastUpdateTime, allowUpdate)) {
                Action.ADD -> {
                    source.customOrder = nextOrder++
                    dao.insert(source); added++
                }
                Action.UPDATE -> {
                    // 保留用户本地开关与排序，只更新源规则本体
                    source.customOrder = local!!.customOrder
                    source.enabled = local.enabled
                    source.enabledExplore = local.enabledExplore
                    dao.insert(source); updated++
                }
                Action.SKIP -> skipped++
            }
        }
        return ImportResult(added, updated, skipped)
    }

    fun parse(json: String): List<BookSource> {
        val text = json.trim()
        return when {
            text.startsWith("[") -> GSON.fromJsonArray<BookSource>(text).getOrDefault(emptyList())
            text.startsWith("{") -> GSON.fromJsonObject<BookSource>(text).getOrNull()
                ?.let { listOf(it) } ?: emptyList()
            else -> emptyList()
        }.filter { it.bookSourceUrl.isNotBlank() && it.bookSourceName.isNotBlank() }
    }
}
