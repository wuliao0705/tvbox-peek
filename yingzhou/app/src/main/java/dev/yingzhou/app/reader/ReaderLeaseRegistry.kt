package dev.yingzhou.app.reader

import dev.yingzhou.app.player.PlaybackSource
import kotlinx.coroutines.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

/** An old chapter's source stays alive until all of its in-flight reads have left their finally blocks. */
object ReaderLeaseRegistry {
    private data class Lease(var readers: Int = 0, var retired: Boolean = false)
    private val leases = LinkedHashMap<String, Lease>()
    private val retiredKeys = LinkedHashSet<String>()
    @Synchronized fun accept(key: String) {
        if (key.isBlank()) return
        check(key !in retiredKeys) { "章节源实例已经释放，请重新打开章节" }
        leases.getOrPut(key) { Lease() }
    }
    fun retire(key: String) {
        if (key.isBlank()) return
        val release = synchronized(this) {
            if (key in retiredKeys) return@synchronized false
            val lease = leases.getOrPut(key) { Lease() }
            lease.retired = true
            retiredKeys.add(key)
            while (retiredKeys.size > 2048) retiredKeys.remove(retiredKeys.first())
            if (lease.readers == 0) { leases.remove(key); true } else false
        }
        if (release) PlaybackSource.release(key)
    }
    private fun acquire(key: String): AutoCloseable {
        if (key.isBlank()) return AutoCloseable {}
        synchronized(this) {
            if (key in retiredKeys || leases[key]?.retired == true) throw CancellationException("旧章节请求已取消")
            leases.getOrPut(key) { Lease() }.readers++
        }
        val closed = AtomicBoolean(false)
        return AutoCloseable {
            if (closed.compareAndSet(false, true)) {
                val release = synchronized(this) {
                    val lease = leases[key] ?: return@synchronized false
                    lease.readers--
                    if (lease.retired && lease.readers == 0) { leases.remove(key); true } else false
                }
                if (release) PlaybackSource.release(key)
            }
        }
    }
    suspend fun <T> request(key: String, block: suspend () -> T): T {
        val use = acquire(key)
        return try { block() } finally { use.close() }
    }
}

/** The page owns a single accepted chapter; reading requests independently pin its source. */
class ReaderLeaseOwner {
    private var key = ""
    fun accept(next: String) {
        if (next == key) return
        ReaderLeaseRegistry.accept(next)
        val old = key
        key = next
        ReaderLeaseRegistry.retire(old)
    }
    fun close() { val old = key; key = ""; ReaderLeaseRegistry.retire(old) }
}
