package dev.yingzhou.app.ui.drama

import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.ui.player.RecommendationResolver
import kotlinx.coroutines.*

internal data class DramaFeedBatch(val cards: List<Vod>, val page: Int = 0, val more: Boolean = false)

/** Each instance owns a resolver, including its opaque Python cursor and browse slot. */
internal interface DramaFeedSource {
    suspend fun initial(): DramaFeedBatch
    suspend fun next(): DramaFeedBatch
    suspend fun close()
}

internal class ResolverDramaFeedSource(private val resolver: RecommendationResolver) : DramaFeedSource {
    override suspend fun initial(): DramaFeedBatch {
        val cards = resolver.load(force = true)
        return DramaFeedBatch(cards, resolver.pageState.page, resolver.pageState.hasMore)
    }
    override suspend fun next(): DramaFeedBatch = resolver.loadMore().let {
        DramaFeedBatch(it.items, it.page, it.hasMore)
    }
    override suspend fun close() = resolver.close()
}

internal fun appendDramaFeed(previous: DramaList, batch: DramaFeedBatch,
    shuffle: (List<Vod>) -> List<Vod> = { it.shuffled() }): DramaList {
    val known = previous.cards.mapTo(hashSetOf()) { it.vodId }
    val fresh = DramaRules.cards(batch.cards).filter { known.add(it.vodId) }
    // Never reshuffle a visible prefix, even when a resolver returns its cumulative cache.
    return previous.copy(cards = previous.cards + shuffle(fresh), page = batch.page,
        more = batch.more, busy = false, error = "")
}

/** Independent from theater categories, filters, searches and their request generations. */
internal class DramaFeedQueue(private val scope: CoroutineScope, private val source: DramaFeedSource,
    private val publish: (DramaList) -> Unit,
    private val shuffle: (List<Vod>) -> List<Vod> = { it.shuffled() }) {
    var state = DramaList(); private set
    private var initialized = false
    private var generation = 0L
    private var request: Job? = null
    private var closed = false

    fun retry() { if (!closed && !state.busy) load(!initialized) }
    fun more() { if (!closed && !state.busy && state.more) load(false) }
    private fun emit(value: DramaList) { state = value; publish(value) }
    private fun load(initial: Boolean) {
        val token = ++generation
        emit(state.copy(busy = true, error = ""))
        request = scope.launch {
            try {
                val base = state
                val result = if (initial) {
                    val first = source.initial()
                    ensureActive()
                    if (token != generation) return@launch
                    initialized = true
                    // Retain a valid home queue if the first category fails, but combine both
                    // real responses before the initial visible shuffle on the successful path.
                    state = appendDramaFeed(base, first, shuffle).copy(busy = true)
                    if (first.more) {
                        val category = source.next()
                        appendDramaFeed(base, category.copy(cards = first.cards + category.cards), shuffle)
                    } else state.copy(busy = false)
                } else appendDramaFeed(base, source.next(), shuffle)
                ensureActive()
                if (token == generation) emit(result)
            } catch (e: Exception) {
                // A local timeout is retryable; parent cancellation must never publish stale data.
                if (e is CancellationException && e !is TimeoutCancellationException) throw e
                currentCoroutineContext().ensureActive()
                if (token == generation) emit(state.copy(busy = false, error =
                    if (e is TimeoutCancellationException) "推荐加载超时，点此重试" else "推荐加载失败，点此重试"))
            }
        }
    }
    fun close(cleanup: CoroutineScope) {
        if (closed) return
        closed = true; generation++; request?.cancel(); request = null
        cleanup.launch { source.close() }
    }
}
