package dev.yingzhou.app.player

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Each binding has its own identity. A retired connection can never publish into a new page. */
class PlaybackConnection(context: Context) {
    private val app = context.applicationContext
    private val _service = MutableStateFlow<PlaybackService?>(null)
    val service = _service.asStateFlow()
    private var current: Binding? = null
    private inner class Binding : ServiceConnection {
        var active = true
        var registered = false
        var stopOnLate = false
        var connected: PlaybackService? = null
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val candidate = (binder as? PlaybackService.LocalBinder)?.service ?: return
            if (!active || current !== this) {
                if (stopOnLate) requestStop(candidate)
                return
            }
            connected = candidate
            synchronized(live) { deferred.remove(candidate) }
            _service.value = candidate
            drainDeferred()
        }
        override fun onServiceDisconnected(name: ComponentName) {
            if (active && current === this) { connected = null; _service.value = null }
        }
        override fun onBindingDied(name: ComponentName) { if (active && current === this) close() }
        override fun onNullBinding(name: ComponentName) { if (active && current === this) close() }
    }
    fun bind() {
        if (current?.active == true) return
        val binding = Binding()
        current = binding
        synchronized(live) { live.add(binding) }
        try {
            val registered = app.bindService(Intent(app, PlaybackService::class.java)
                .setAction(PlaybackService.ACTION_BIND_LOCAL), binding, Context.BIND_AUTO_CREATE)
            binding.registered = registered
            if (!registered) retire(binding, false)
        } catch (failure: Exception) {
            retire(binding, false)
            throw failure
        }
    }
    /** Explicit page exit stops its session; a newly bound successor is never stopped by an old callback. */
    fun stopAndClose() {
        val playback = _service.value
        val binding = current
        if (binding != null) retire(binding, true) else _service.value = null
        if (playback != null) requestStop(playback)
        drainDeferred()
    }
    fun close() {
        current?.let { retire(it, false) } ?: run { _service.value = null }
    }
    private fun retire(binding: Binding, stop: Boolean) {
        if (!binding.active) return
        binding.stopOnLate = binding.stopOnLate || stop
        binding.active = false
        synchronized(live) { live.remove(binding) }
        if (current === binding) {
            _service.value?.let { if (!it.isStopped) it.saveProgress() }
            current = null
            _service.value = null
        }
        if (binding.registered) {
            binding.registered = false
            runCatching { app.unbindService(binding) }
        }
        drainDeferred()
    }
    private fun requestStop(candidate: PlaybackService) {
        val stop = synchronized(live) {
            val connectedOwner = live.any { it.active && it.connected === candidate }
            val waitingOwner = live.any { it.active && it.connected == null }
            when {
                connectedOwner -> { deferred.remove(candidate); false }
                waitingOwner -> { deferred.add(candidate); false }
                else -> { deferred.remove(candidate); true }
            }
        }
        if (stop && !candidate.isStopped) candidate.stopPlayback()
    }
    private fun drainDeferred() {
        val stop = synchronized(live) {
            val out = ArrayList<PlaybackService>()
            deferred.toList().forEach { candidate ->
                if (live.any { it.active && it.connected === candidate }) deferred.remove(candidate)
                else if (live.none { it.active && it.connected == null }) {
                    deferred.remove(candidate); out.add(candidate)
                }
            }
            out
        }
        stop.forEach { if (!it.isStopped) it.stopPlayback() }
    }
    companion object {
        private val live = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Binding, Boolean>())
        private val deferred = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<PlaybackService, Boolean>())
    }
}
