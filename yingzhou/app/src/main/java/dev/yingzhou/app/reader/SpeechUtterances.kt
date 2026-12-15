package dev.yingzhou.app.reader

/** All calls are confined to the reader's main thread. Old engine callbacks carry no authority. */
internal class SpeechUtterances {
    data class Ticket(val id: String, val start: Int, val end: Int)
    private var generation = 0L
    private var sequence = 0L
    private var active: Ticket? = null

    fun invalidate() { generation++; sequence = 0L; active = null }
    fun issue(start: Int, end: Int): Ticket {
        require(start >= 0 && end > start)
        return Ticket("$generation:${++sequence}", start, end).also { active = it }
    }
    fun match(id: String?): Ticket? = active?.takeIf { id != null && it.id == id }
    fun complete(id: String?): Ticket? = match(id)?.also { active = null }
    fun range(id: String?, relativeStart: Int): Int? = match(id)?.let {
        it.start + relativeStart.coerceIn(0, it.end - it.start)
    }
}
