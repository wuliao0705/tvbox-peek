package dev.yingzhou.app.ui.drama

/** One foreground transition may resume exactly the session that we paused. */
internal class DramaResume {
    private var owner: Any? = null
    private var episode: Any? = null
    private var revision = 0L

    fun record(service: Any?, item: Any?, playing: Boolean, controls: Long) {
        owner = service.takeIf { playing && item != null }
        episode = item.takeIf { owner != null }
        revision = controls
    }

    fun consume(service: Any?, item: Any?, controls: Long, canResume: Boolean): Boolean {
        val allow = canResume && service != null && owner === service && episode === item && revision == controls
        owner = null
        episode = null
        return allow
    }
}
