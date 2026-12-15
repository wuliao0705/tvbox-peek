package dev.yingzhou.app.importing

import java.util.concurrent.atomic.AtomicLong

/** A later delivery cannot reset cancellation observed by an older read or commit. */
internal class PythonImportCancellation {
    private val generation = AtomicLong(0)
    fun checkpoint(): () -> Boolean {
        val observed = generation.get()
        return { generation.get() != observed }
    }
    fun cancelAll() { generation.incrementAndGet() }
}
