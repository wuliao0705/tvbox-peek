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

    private fun runtime(sourceId: String, raw: String, uiAwait: Boolean = true): LegadoRuntime {
        if (runtimeState === ReadingRuntimeState)
            ReadingAccountStore.register(sourceId, JSONObject(raw).optString("bookSourceUrl"))
        val runtime = LegadoRuntime(sourceId, raw, runtimeState, runtimeTransport)
        // Interactive calls may block on a verification/browser page and
        // resume (startBrowserAwait). Batch validation passes uiAwait=false
        // so one captcha source cannot stall the whole queue; it fails fast
        // and is reported as needing manual verification.
        if (uiAwait) runtime.setUiAwaitHandler { id, type, url, title, html, webJs, config ->
            dev.yingzhou.app.reader.legado.account.ReadingActions.awaitUi(id, type, url, title, html, webJs, config)
        }
        return runtime
    }

    private suspend fun definition(sourceId: String): String = try { LegadoStore.read(sourceId) }
    catch (e: CancellationException) { throw e }
    catch (_: Exception) { throw YingzhouException("原书源已移除或不可读，请在书源管理中重新导入") }

    suspend fun explore(sourceId: String, action: String = "", selection: Map<String, String> = emptyMap(),
                        uiAwait: Boolean = true): JSONObject = withContext(Dispatchers.IO) {
        val raw = definition(sourceId)
        ensureActive()
        try { runInterruptible(Dispatchers.IO) { runtime(sourceId, raw, uiAwait).explore(action, selection) } }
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
                     filters: Map<String, String> = emptyMap(), keyword: String = "", bookId: String = "", nextChapterToken: String = "",
                     uiAwait: Boolean = true): JSONObject = withContext(Dispatchers.IO) {
        val raw = definition(sourceId)
        ensureActive()
        try { runInterruptible(Dispatchers.IO) { runtime(sourceId, raw, uiAwait).call(op, id, page, filters, keyword, bookId, nextChapterToken) } }
        catch (e: CancellationException) { throw e }
        catch (e: LegadoRuntime.Failure) { throw YingzhouException(e.message.orEmpty(), "${e.stage}/${e.code}") }
        catch (e: Exception) { throw YingzhouException(runtimeMessage(e)) }
    }
    /**
     * 书源校验：用定义里的 checkKeyWord 搜索并判结果（无 checkKeyWord 时
     * 用通用词「我的」，与 Archive 校验口径一致）。无搜索规则的源诚实
     * 返回未通过并说明，不拿发现列表冒充搜索校验。
     */
    suspend fun checkSource(sourceId: String): SourceCapability.SourceCheckVerdict {
        val raw = definition(sourceId)
        // 无声明 checkKeyWord 时用通用词搜索，但判定只看有无结果：
        // 拿「我的」要求书名命中基本必假阴性（番茄 v31 即如此）。
        val declared = SourceCapability.checkKeyWord(raw)
        val keyword = declared.ifBlank { "我的" }
        // ++bookUrl / --tocUrl 直达校验（Archive 约定）：直接跑详情拿目录，
        // 拿 URL 串去搜索必假阴性。目录非空即通过，异常如实报未通过。
        SourceCapability.directCheckSpec(declared)?.let { spec ->
            return try {
                val detail = call(sourceId, "detail", spec, bookId = spec, uiAwait = false)
                val chapters = TvBoxJson.list(detail).firstOrNull()
                    ?.vodPlayUrl?.split('#')?.count { it.isNotBlank() } ?: 0
                if (chapters > 0) SourceCapability.SourceCheckVerdict(true, declared,
                    "直达校验通过：详情目录 $chapters 章")
                else SourceCapability.SourceCheckVerdict(false, declared,
                    "直达校验未通过：详情未返回目录")
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                SourceCapability.SourceCheckVerdict(false, declared,
                    "直达校验未通过：${e.message?.take(120) ?: "详情执行失败"}")
            }
        }
        if (!SourceCapability.parse(raw).search)
            return SourceCapability.SourceCheckVerdict(false, keyword,
                "此源未声明搜索规则，无法用校验关键词「$keyword」校验；可改测发现")
        val books = TvBoxJson.list(call(sourceId, "search", keyword = keyword, uiAwait = false))
        return SourceCapability.checkVerdict(declared,
            books.flatMap { listOf(it.vodName, it.author) })
    }

    suspend fun chapter(sourceId: String, bookId: String, token: String, nextChapterToken: String = ""): PlayerData {
        // Alice included: chapters load through the source content rule (site API)
        // with the persisted login header, rendered in the in-app reader. The site
        // WebView is only for logging in / syncing the token, never for reading.
        val data = TvBoxJson.player(call(sourceId, "content", token, bookId = bookId, nextChapterToken = nextChapterToken))
        return ReadingMediaTypes.validateChapter(data)
    }
}
