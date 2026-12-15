package dev.yingzhou.app.player

/** Exactly one temporary speed override. Release, cancellation and disposal share cleanup. */
class HoldSpeedSession(private val readSpeed: () -> Float, private val writeSpeed: (Float) -> Unit) {
    var active: Boolean = false
        private set
    var originalSpeed: Float = 1f
        private set
    fun begin(speed: Float): Float {
        require(speed.isFinite() && speed in .25f..8f)
        if (active) return originalSpeed
        originalSpeed = readSpeed()
        writeSpeed(speed)
        active = true
        return originalSpeed
    }
    fun end() {
        if (!active) return
        active = false
        writeSpeed(originalSpeed)
    }
}
