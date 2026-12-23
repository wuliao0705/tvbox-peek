package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.ui.YzBottomSheet

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.data.ContentKind
import dev.yingzhou.app.data.PlayGroup
import dev.yingzhou.app.data.PlayUrlParser
import dev.yingzhou.app.data.PlayerData
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.player.PlaybackSource
import dev.yingzhou.app.reader.ChangeSourceRules
import dev.yingzhou.app.reader.ReaderChapterCache
import dev.yingzhou.app.reader.ReaderProtocol
import dev.yingzhou.app.reader.ReaderUiPreferences
import dev.yingzhou.app.reader.ReadingSourceClassifier
import dev.yingzhou.app.reader.ReadingSourcePreferences
import dev.yingzhou.app.reader.bookshelf.ReadingShelfStore
import dev.yingzhou.app.reader.bookshelf.ShelfBook
import dev.yingzhou.app.reader.legado.LegadoStore
import dev.yingzhou.app.ui.player.RecommendationResolver
import dev.yingzhou.app.ui.player.SearchSource
import dev.yingzhou.app.ui.player.SourceSearchCatalog
import dev.yingzhou.app.ui.player.SourceSearchResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// 作者：无聊
// 换源执行 UI（学 Archive 换源思路、独立重写）：搜同书其他源 → 按
// ChangeSourceRules 计划迁移进度/分组/置顶/缓存 → 最后才删旧书；
// 任一步失败旧书都保留，新建的新书回滚删除（原本独立在架的新书不删）。

internal data class ChangeSourceOption(
    val sourceName: String,
    val result: SourceSearchResult,
    val match: ChangeSourceRules.BookMatch,
)

/** 换源前的旧书上下文：详情页与阅读器共用（试读时 saved=null，仍迁移当前章位）。 */
internal data class ChangeSourceOld(
    val result: SourceSearchResult,
    val sourceName: String,
    val saved: ShelfBook?,
    val groups: List<PlayGroup>,
    val groupIndex: Int,
    val chapterIndex: Int,
    val chapterName: String,
    val lastReadAt: Long,
)

internal data class ChangeSourceOutcome(
    val result: SourceSearchResult,
    val sourceName: String,
    val groupIndex: Int,
    val chapterIndex: Int,
    /** 阅读器内换源时已解析好目标章的 PlaybackItem；详情页换源为 null。 */
    val item: PlaybackItem?,
    val plan: ChangeSourceRules.MigrationPlan,
    val cacheRemapped: Int,
    val oldRemoved: Boolean,
)

internal class ChangeSourceException(message: String) : Exception(message)

/** 可换源的源清单：启用中的阅读源（Legado+小说类 Python/订阅源），排除当前源。 */
internal suspend fun changeSourceCatalog(context: Context, current: SourceSearchResult): List<SearchSource> {
    val settings = ReadingSourcePreferences.get(context).state.value
    val legado = LegadoStore.catalog()
    val legadoIds = legado.mapTo(hashSetOf()) { it.id }
    val others = SourceSearchCatalog.capture(current.origin).filter { source ->
        source.id !in legadoIds && when (source.snapshot.kind) {
            "PYTHON" -> ReadingSourceClassifier.local(source.name, source.snapshot.pythonPath) ==
                ReadingSourceClassifier.Group.NOVEL
            "CMS", "T4", "JAR" -> ReadingSourceClassifier.classify(
                source.name, source.snapshot.site?.api.orEmpty()) == ReadingSourceClassifier.Group.NOVEL
            else -> false
        }
    }
    return settings.enabledSources(legado + others)
        .filter { it.searchable && it.id != current.origin.sourceId && it.id.isNotBlank() }
        .distinctBy { it.id }
}

/** 换源搜索结果：候选 + 失败/超时源数（22轮26，不冒充没搜到同名书）。 */
internal data class ChangeSourceSearchResult(
    val options: List<ChangeSourceOption>,
    val failedSources: Int,
    val totalSources: Int,
)

/**
 * 在其他源搜同书：有界并发、单源超时、只留同名（同作者优先）候选。
 * [onProgress] 渐进回调 (已搜源数, 总源数, 当前候选)；取消即停且不回调用旧结果。
 */
internal suspend fun searchChangeSources(
    context: Context,
    current: SourceSearchResult,
    bookName: String,
    author: String,
    onProgress: (Int, Int, List<ChangeSourceOption>) -> Unit,
): ChangeSourceSearchResult = coroutineScope {
    val sources = changeSourceCatalog(context, current)
    val found = mutableListOf<ChangeSourceOption>()
    var done = 0
    var failed = 0
    val gate = Semaphore(4)
    fun publish() = onProgress(done, sources.size,
        ChangeSourceRules.sortCandidates(found.toList()) { it.match })
    publish()
    sources.map { source -> async {
        gate.withPermit {
            var sourceFailed = false
            val hits = try {
                val snapshot = if (source.snapshot.kind == "PYTHON" &&
                    source.snapshot.pythonPath.isBlank() && source.snapshot.site != null) {
                    source.snapshot.copy(pythonPath = withTimeoutOrNull(15_000) {
                        dev.yingzhou.app.AppGraph.content.subscriptions
                            .pythonPath(requireNotNull(source.snapshot.site))
                    }.orEmpty())
                } else source.snapshot
                if (snapshot.kind == "PYTHON" && snapshot.pythonPath.isBlank()) {
                    sourceFailed = true; emptyList()
                } else {
                    val resolver = RecommendationResolver(snapshot)
                    try {
                        val page = withTimeoutOrNull(25_000) { resolver.search(bookName, 1) }
                        if (page == null) sourceFailed = true
                        page?.list.orEmpty()
                            .filter { it.vodId.isNotBlank() }
                            .mapNotNull { vod ->
                                val match = ChangeSourceRules.matchBook(
                                    bookName, author, vod.vodName, vod.author)
                                if (match == ChangeSourceRules.BookMatch.REJECT) null
                                else ChangeSourceOption(source.name,
                                    SourceSearchResult(vod, snapshot), match)
                            }
                    } finally { runCatching { resolver.close() } }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { sourceFailed = true; emptyList() }
            currentCoroutineContext().ensureActive()
            synchronized(found) {
                hits.forEach { hit ->
                    if (found.none { it.result.key == hit.result.key }) found += hit
                }
                if (sourceFailed) failed++
                done++
            }
            publish()
        }
    } }.awaitAll()
    ChangeSourceSearchResult(
        ChangeSourceRules.sortCandidates(found.toList()) { it.match },
        failedSources = failed, totalSources = sources.size)
}

/**
 * 执行换源。失败抛 [ChangeSourceException]（安全文案），且保证：
 * 详情/目录/目标章解析在写书架之前完成；旧书最后才删；
 * 中途失败回滚本次新建的新书，原书与进度原样保留。
 */
internal suspend fun executeChangeSource(
    context: Context,
    shelf: ReadingShelfStore,
    old: ChangeSourceOld,
    option: ChangeSourceOption,
    resolveChapter: Boolean,
): ChangeSourceOutcome {
    val bookName = old.result.vod.vodName
    // 1) 先拿新源详情与目录，拿不到就什么都不动。
    val detail = try {
        val resolver = RecommendationResolver(option.result.origin)
        try { withTimeoutOrNull(45_000) { resolver.detail(option.result.vod.vodId) } }
        finally { runCatching { resolver.close() } }
    } catch (e: CancellationException) { throw e }
    catch (_: Exception) { null }
        ?: throw ChangeSourceException("新源详情加载失败，原书已保留，可换一个源重试")
    val newVod = detail.withListing(option.result.vod)
    val newGroups = PlayUrlParser.parse(newVod.vodPlayFrom, newVod.vodPlayUrl)
    // 选章节最全的一条线路作新目录（聚合源多线时不拿残线迁移）。
    val newGroupIndex = newGroups.indices
        .filter { g -> newGroups[g].episodes.any { it.url.isNotBlank() } }
        .maxByOrNull { g -> newGroups[g].episodes.count { it.url.isNotBlank() } }
        ?: throw ChangeSourceException("新源没有可用章节，原书已保留，可换一个源重试")
    val newEpisodes = newGroups[newGroupIndex].episodes
    val format = readingFormat(newVod, newGroups)
    if (format.label == "视频" || format.label == "音频")
        throw ChangeSourceException("新源同名条目是${format.label}，不是可读书籍，原书已保留")
    val oldEpisodes = old.groups.getOrNull(old.groupIndex)?.episodes.orEmpty()
    val oldBook = ChangeSourceRules.OldBook(
        name = bookName, author = old.result.vod.author,
        group = old.saved?.group ?: "默认", pinned = old.saved?.pinned ?: false,
        chapterIndex = old.chapterIndex, chapterName = old.chapterName,
        lastReadAt = old.lastReadAt,
    )
    val plan = ChangeSourceRules.plan(
        oldBook,
        ChangeSourceRules.Candidate(newVod.vodName, newVod.author,
            newEpisodes.map { it.name }, newEpisodes.map { it.url }),
        shelf.state.value.groups,
        oldEpisodes.map { it.name }, oldEpisodes.map { it.url },
    ) ?: throw ChangeSourceException("新源条目与原书不是同一本（书名/作者对不上），原书已保留")
    val chapterIndex = if (plan.progressIndex >= 0) plan.progressIndex else 0
    val episode = newEpisodes.getOrNull(chapterIndex)
        ?: throw ChangeSourceException("新源目录异常，原书已保留")
    val newResult = SourceSearchResult(newVod, option.result.origin)
    fun newItem(data: PlayerData, index: Int = chapterIndex, token: String = episode.url,
                name: String = episode.name) = PlaybackItem(
        newVod.vodName, name, data, option.result.origin.sourceId, newVod.vodId,
        newGroupIndex, index, token, 0L, newVod, newGroups,
        option.result.origin.extend, "", option.result.origin.pythonPath,
        option.result.origin.site, option.result.origin.kind)
    // 2) 阅读器内换源：先解析目标章正文，解析不了不迁移（留在原章可继续读）。
    var resolvedItem: PlaybackItem? = null
    if (resolveChapter) {
        val key = if (option.result.origin.pythonPath.isNotBlank() ||
            option.result.origin.kind == "JAR") PlaybackSource.newKey(option.result.origin.kind) else ""
        val data = try {
            withTimeoutOrNull(60_000) {
                PlaybackSource.resolve(option.result.origin.sourceId, option.result.origin.extend,
                    newGroups[newGroupIndex].name, episode.url, key,
                    option.result.origin.pythonPath, option.result.origin.site,
                    option.result.origin.kind, newVod.vodId)
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
            ?: throw ChangeSourceException("新源目标章解析失败，原书已保留，可稍后重试或换一个源")
        val item = newItem(data).copy(sourceKey = key)
        if (ReaderProtocol.kind(item) == ContentKind.VIDEO)
            throw ChangeSourceException("新源目标章不是可读正文，原书已保留")
        resolvedItem = item
    }
    // 3) 试读（不在架）：不写书架，只切目标，进度章位随计划走。
    val saved = old.saved ?: return ChangeSourceOutcome(
        newResult, option.sourceName, newGroupIndex, chapterIndex,
        resolvedItem, plan, cacheRemapped = 0, oldRemoved = false)
    // 4) 在架：按计划顺序落盘，旧书最后删；中途失败回滚新建的新书。
    val steps = ChangeSourceRules.executionSteps(onShelf = true, plan)
    val preexisting = shelf.find(option.result.origin.sourceId, newVod.vodId)
        ?.takeIf { it.key != saved.key }
    var addedKey: String? = null
    var removeOldDone = false
    var cacheRemapped = 0
    try {
        for (step in steps) when (step) {
            ChangeSourceRules.MigrationStep.ADD_NEW -> {
                if (plan.createGroup && plan.group !in shelf.state.value.groups)
                    runCatching { shelf.createGroup(plan.group) }
                addedKey = shelf.add(newResult, option.sourceName).key
            }
            ChangeSourceRules.MigrationStep.APPLY_GROUP_PIN -> {
                val key = addedKey ?: continue
                val now = shelf.state.value.books.firstOrNull { it.key == key }
                if (now != null && now.group != plan.group) shelf.move(setOf(key), plan.group)
                if (now != null && now.pinned != plan.pinned) shelf.setPinned(setOf(key), plan.pinned)
            }
            ChangeSourceRules.MigrationStep.RECORD_PROGRESS -> {
                shelf.recordReading(newItem(PlayerData(url = "novel://", contentType = "novel")),
                    option.sourceName)
                // 章内偏移跟随迁移（新章无记录时才写，不覆盖新源已有位置）。
                val ui = ReaderUiPreferences(context)
                val oldItem = PlaybackItem(bookName, old.chapterName, PlayerData(),
                    old.result.origin.sourceId, old.result.vod.vodId, old.groupIndex,
                    old.chapterIndex, oldEpisodes.getOrNull(old.chapterIndex)?.url.orEmpty(),
                    0L, old.result.vod, old.groups, old.result.origin.extend, "",
                    old.result.origin.pythonPath, old.result.origin.site, old.result.origin.kind)
                val target = resolvedItem ?: newItem(PlayerData())
                if (ui.textOffset(target) == null) ui.textOffset(oldItem)?.let {
                    ui.saveTextOffset(target, it)
                }
            }
            ChangeSourceRules.MigrationStep.REMAP_CACHE -> {
                cacheRemapped = withContext(Dispatchers.IO) {
                    val cache = ReaderChapterCache(context)
                    var moved = 0
                    plan.cacheRemaps.forEach { remap ->
                        val from = PlaybackItem(bookName, "", PlayerData(),
                            old.result.origin.sourceId, old.result.vod.vodId, old.groupIndex,
                            0, remap.oldToken, 0L, old.result.vod, old.groups,
                            old.result.origin.extend, "", old.result.origin.pythonPath,
                            old.result.origin.site, old.result.origin.kind)
                        val doc = cache.read(from) ?: return@forEach
                        val to = newItem(PlayerData(), remap.chapterIndex, remap.newToken,
                            newEpisodes.getOrNull(remap.chapterIndex)?.name.orEmpty())
                        if (!cache.has(to)) { cache.write(to, doc); if (cache.has(to)) moved++ }
                    }
                    moved
                }
            }
            ChangeSourceRules.MigrationStep.REMOVE_OLD -> {
                shelf.remove(setOf(saved.key))
                removeOldDone = true
            }
        }
    } catch (e: CancellationException) {
        if (ChangeSourceRules.shouldRollbackNew(preexisting != null, removeOldDone))
            addedKey?.let { key -> runCatching { shelf.remove(setOf(key)) } }
        throw e
    } catch (e: Exception) {
        if (removeOldDone) throw ChangeSourceException(
            "换源已完成但收尾异常，请回书架确认新书在架")
        if (ChangeSourceRules.shouldRollbackNew(preexisting != null, removeOldDone))
            addedKey?.let { key -> runCatching { shelf.remove(setOf(key)) } }
        throw ChangeSourceException("换源保存失败，原书与进度已保留，可重试")
    }
    return ChangeSourceOutcome(newResult, option.sourceName, newGroupIndex, chapterIndex,
        resolvedItem, plan, cacheRemapped, oldRemoved = removeOldDone)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChangeSourceSheet(
    current: SourceSearchResult,
    bookName: String,
    author: String,
    onDismiss: () -> Unit,
    /** 执行换源：成功返回 null（调用方负责切换界面），失败返回安全错误文案且原书保留。 */
    onPick: suspend (ChangeSourceOption) -> String?,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var options by remember(current.key) { mutableStateOf<List<ChangeSourceOption>>(emptyList()) }
    var done by remember(current.key) { mutableIntStateOf(0) }
    var total by remember(current.key) { mutableIntStateOf(0) }
    var searching by remember(current.key) { mutableStateOf(true) }
    var searchError by remember(current.key) { mutableStateOf("") }
    var failedSources by remember(current.key) { mutableIntStateOf(0) }
    var executing by remember { mutableStateOf<ChangeSourceOption?>(null) }
    var error by remember { mutableStateOf("") }
    var confirmNameOnly by remember { mutableStateOf<ChangeSourceOption?>(null) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var retry by remember(current.key) { mutableIntStateOf(0) }
    LaunchedEffect(current.key, retry) {
        searching = true; searchError = ""; options = emptyList(); done = 0; total = 0
        failedSources = 0
        searchJob = currentCoroutineContext()[Job]
        try {
            val result = searchChangeSources(context, current, bookName, author) { d, t, found ->
                done = d; total = t; options = found
            }
            options = result.options; failedSources = result.failedSources
            total = result.totalSources
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { searchError = "搜索其他源失败，可重试" }
        finally { searching = false }
    }
    fun pick(option: ChangeSourceOption) {
        if (executing != null) return
        executing = option; error = ""
        scope.launch {
            try {
                val failure = onPick(option)
                if (failure == null) onDismiss() else error = failure
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "换源失败，原书已保留，可重试" }
            finally { executing = null }
        }
    }
    YzBottomSheet(onDismissRequest = { if (executing == null) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxHeight(.88f).widthIn(max = 640.dp).fillMaxWidth()
            .padding(horizontal = 22.dp).navigationBarsPadding()) {
            ReaderSheetHeader("换源",
                "为「$bookName」找其他源；进度、分组、置顶与已缓存章节会迁移，失败不丢原书。",
                onClose = if (executing == null) onDismiss else null)
            Spacer(Modifier.height(10.dp))
            if (searching) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(if (total > 0) "正在搜索其他源 $done/$total…" else "正在读取书源…",
                        Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { searchJob?.cancel() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("停止") }
                }
                if (total > 0) LinearProgressIndicator(
                    progress = { done.toFloat() / total }, Modifier.fillMaxWidth().padding(top = 6.dp))
                Spacer(Modifier.height(8.dp))
            }
            if (error.isNotBlank()) {
                Text(error, color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
            }
            when {
                searchError.isNotBlank() && options.isEmpty() ->
                    ReaderEmptyState("搜索其他源失败", searchError,
                        actionLabel = "重试搜索", onAction = { retry++ })
                !searching && options.isEmpty() -> Column {
                    ReaderSectionHeader("没有可换的源", "原书与进度都保留，可重试或启用更多源")
                    Text(when {
                        total > 0 && failedSources >= total ->
                            "$total 个源全部搜索失败或超时，无法确认其他源有没有同名书，检查网络后重试。"
                        failedSources > 0 ->
                            "搜完的源里没找到同名书，另有 $failedSources 个源搜索失败或超时，可重试或启用更多源。"
                        else ->
                            "其他启用源里没搜到同名书。可以先去书源管理启用更多源，或稍后再试。"
                    }, color = if (failedSources > 0) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { retry++ }, modifier = Modifier.heightIn(min = 48.dp)) { Text("重新搜索") }
                }
                else -> Column(Modifier.weight(1f)) {
                    if (!searching && failedSources > 0) Text(
                        "另有 $failedSources 个源搜索失败或超时，结果可能不全。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error)
                    LazyColumn(Modifier.weight(1f)) {
                    items(options, key = { it.result.key }) { option ->
                        val busy = executing?.result?.key == option.result.key
                        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (busy) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = .45f))
                            .clickable(enabled = executing == null) {
                                if (option.match ==
                                    ChangeSourceRules.BookMatch.NAME_ONLY_AUTHOR_MISSING)
                                    confirmNameOnly = option else pick(option)
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (busy) Text("✓  ", style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary)
                            Column(Modifier.weight(1f)) {
                                Text(option.sourceName.ifBlank { "书源" },
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold, maxLines = 1,
                                    color = if (busy) MaterialTheme.colorScheme.onPrimary
                                        else MaterialTheme.colorScheme.onSurface,
                                    overflow = TextOverflow.Ellipsis)
                                val meta = listOf(
                                    option.result.vod.author.takeIf { it.isNotBlank() }
                                        ?.let { "作者 · $it" }.orEmpty(),
                                    option.result.vod.latest.takeIf { it.isNotBlank() }
                                        ?.let { "最新 · $it" }.orEmpty(),
                                    option.result.vod.wordCount,
                                ).filter { it.isNotBlank() }.distinct().joinToString(" · ")
                                if (meta.isNotBlank()) Text(meta,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (busy) MaterialTheme.colorScheme.onPrimary.copy(alpha = .85f)
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    if (option.match == ChangeSourceRules.BookMatch.SAME_NAME_AUTHOR)
                                        "同名同作者" else "同名 · 作者缺失，换源前需确认",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (option.match ==
                                        ChangeSourceRules.BookMatch.SAME_NAME_AUTHOR)
                                        MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.error)
                            }
                            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            else Icon(dev.yingzhou.app.ui.appGlyph("switch"), "换到此源",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(Modifier.height(2.dp))
                    }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
    confirmNameOnly?.let { option ->
        AlertDialog(onDismissRequest = { confirmNameOnly = null },
            title = { Text("确认是同一本书？") },
            text = { Text("「${option.sourceName}」的《$bookName》没有作者信息，无法自动确认与原书" +
                (if (author.isNotBlank()) "（作者 $author）" else "") +
                "是同一本。确认后将迁移进度与书架记录，失败仍保留原书。") },
            confirmButton = { TextButton(onClick = { confirmNameOnly = null; pick(option) }) {
                Text("确认换源") } },
            dismissButton = { TextButton(onClick = { confirmNameOnly = null }) { Text("取消") } })
    }
}
