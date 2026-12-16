package dev.yingzhou.app.reader.legado

import dev.yingzhou.app.data.PlayerData
import dev.yingzhou.app.data.YingzhouException
import dev.yingzhou.app.reader.legado.account.ReadingAccountStore
import dev.yingzhou.app.reader.legado.runtime.LegadoRuntime
import dev.yingzhou.app.reader.legado.runtime.ReadingRuntimeState
import dev.yingzhou.app.reader.legado.runtime.ReadingHttpTransport
import dev.yingzhou.app.reader.legado.runtime.RuntimeHttp
import dev.yingzhou.app.reader.legado.runtime.RuntimeState
import dev.yingzhou.app.subscription.TvBoxJson
import kotlinx.coroutines.*
import org.json.JSONObject

/** Rules are read privately for each request. The shelf stores only a stable origin, never the JS library. */
object BookRules {
    /** Injectable for offline tests. Production uses the encrypted source account boundary. */
    @Volatile var runtimeState: RuntimeState = ReadingRuntimeState
    @Volatile var runtimeTransport: RuntimeHttp.Transport = ReadingHttpTransport

    private fun runtime(sourceId: String, raw: String): LegadoRuntime {
        if (runtimeState === ReadingRuntimeState)
            ReadingAccountStore.register(sourceId, JSONObject(raw).optString("bookSourceUrl"))
        return LegadoRuntime(sourceId, raw, runtimeState, runtimeTransport)
    }

    private suspend fun definition(sourceId: String): String = try { LegadoStore.read(sourceId) }
    catch (e: CancellationException) { throw e }
    catch (_: Exception) { throw YingzhouException("原书源已移除或不可读，请在书源管理中重新导入") }

    suspend fun explore(sourceId: String, action: String = "", selection: Map<String, String> = emptyMap()): JSONObject = withContext(Dispatchers.IO) {
        val raw = definition(sourceId)
        ensureActive()
        try { runInterruptible(Dispatchers.IO) { runtime(sourceId, raw).explore(action, selection) } }
        catch (e: CancellationException) { throw e }
        catch (e: LegadoRuntime.Failure) { throw YingzhouException(e.message.orEmpty(), "${e.stage}/${e.code}") }
        catch (e: Exception) { throw YingzhouException(runtimeMessage(e)) }
    }

    suspend fun action(sourceId: String, script: String, context: Map<String, Any?> = emptyMap()): JSONObject = withContext(Dispatchers.IO) {
        val raw = definition(sourceId)
        ensureActive()
        try { runInterruptible(Dispatchers.IO) { runtime(sourceId, raw).action(script, context) } }
        catch (e: CancellationException) { throw e }
        catch (e: LegadoRuntime.Failure) { throw YingzhouException(e.message.orEmpty(), "${e.stage}/${e.code}") }
        catch (e: Exception) { throw YingzhouException(runtimeMessage(e)) }
    }

    private fun runtimeMessage(error: Exception): String = when (error) {
        is IllegalArgumentException -> error.message?.takeIf { !it.contains("http", true) && it.length <= 220 }
        else -> null
    } ?: "书源规则执行失败，请检查规则或登录状态"

    suspend fun call(sourceId: String, op: String, id: String = "", page: Int = 1,
                     filters: Map<String, String> = emptyMap(), keyword: String = "", bookId: String = "", nextChapterToken: String = ""): JSONObject = withContext(Dispatchers.IO) {
        val raw = definition(sourceId)
        ensureActive()
        try { runInterruptible(Dispatchers.IO) { runtime(sourceId, raw).call(op, id, page, filters, keyword, bookId, nextChapterToken) } }
        catch (e: CancellationException) { throw e }
        catch (e: LegadoRuntime.Failure) { throw YingzhouException(e.message.orEmpty(), "${e.stage}/${e.code}") }
        catch (e: Exception) { throw YingzhouException(runtimeMessage(e)) }
    }
    suspend fun chapter(sourceId: String, bookId: String, token: String, nextChapterToken: String = ""): PlayerData {
        // Alice exclusive line: rendered site prose instead of the source content rule.
        // open() returns non-null PlayerData or throws, so no Elvis fallback is needed.
        if (sourceId == dev.yingzhou.app.reader.legado.account.AliceSite.SOURCE) {
            val raw = definition(sourceId)
            if (dev.yingzhou.app.reader.legado.account.AliceSite.available(JSONObject(raw)))
                return dev.yingzhou.app.reader.legado.account.AliceSite.open(bookId, token)
        }
        val data = TvBoxJson.player(call(sourceId, "content", token, bookId = bookId, nextChapterToken = nextChapterToken))
        return ReadingMediaTypes.validateChapter(data)
    }
}
