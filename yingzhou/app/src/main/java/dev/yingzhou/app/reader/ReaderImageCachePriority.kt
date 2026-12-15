package dev.yingzhou.app.reader

import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

/** Four total operations, at most one speculative operation; visible waiters always go first. */
internal class ImageRequestGate {
    private val lock = Any()
    private val waiting = LinkedHashMap<Any, () -> Boolean>()
    private var running = 0
    private var speculative = 0
    fun changed() = Unit // A promotion is observed by the bounded scheduler on its next tick.
    suspend fun <T> run(foreground: () -> Boolean, block: suspend () -> T): T {
        val ticket = Any()
        var acquired = false
        var background = false
        synchronized(lock) { waiting[ticket] = foreground }
        try {
            // Give newly-composed visible pages a chance to enter ahead of neighbor work.
            if (!foreground()) delay(100)
            while (!acquired) {
                coroutineContext.ensureActive()
                synchronized(lock) {
                    val visible = foreground()
                    if (running < 4 && (visible || (speculative == 0 && waiting.values.none { it() }))) {
                        background = !visible
                        running++
                        if (background) speculative++
                        waiting.remove(ticket)
                        acquired = true
                    }
                }
                if (!acquired) delay(10)
            }
            coroutineContext.ensureActive()
            return block()
        } finally {
            synchronized(lock) {
                waiting.remove(ticket)
                if (acquired) { running--; if (background) speculative-- }
            }
        }
    }
}
