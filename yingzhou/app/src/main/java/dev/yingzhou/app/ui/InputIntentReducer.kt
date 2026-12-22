package dev.yingzhou.app.ui

/**
 * 多端输入归一纯逻辑：遥控/键盘/触屏归一成语义动作。
 * 思路参考 heavenke/AuroraTV-Public（TV/盒子/手机/车机多端输入），
 * 只借鉴口径，不复制代码。不处理焦点（归 TvFocusRestorePolicy）、不碰 UI。
 */
object InputIntentReducer {

    enum class Device { REMOTE, KEYBOARD, TOUCH }
    enum class Layer { DIALOG, PLAYER, PAGE }
    enum class Key { UP, DOWN, LEFT, RIGHT, CONFIRM, BACK, MENU, PLAY_PAUSE, DELETE, UNKNOWN }
    enum class Phase { DOWN, UP, REPEAT }
    enum class Intent {
        MOVE_UP, MOVE_DOWN, MOVE_LEFT, MOVE_RIGHT, CONFIRM, BACK, CLOSE_DIALOG,
        OPEN_MENU, TOGGLE_PLAY, DELETE, NONE,
    }

    data class Event(
        val device: Device,
        val key: Key,
        val phase: Phase = Phase.DOWN,
        val layer: Layer = Layer.PAGE,
        val atMs: Long = 0L,
    )

    const val ECHO_WINDOW_MS = 80L

    /**
     * 规则：未知键/抬起返回 NONE；弹层优先（BACK 先关弹层不退出页面）；
     * 确认/删除等一次性动作不吃按键重复；方向键允许重复；
     * 不同设备的短时同动作回声去重，同设备快速连按不吞。
     */
    fun reduce(event: Event, previous: Event? = null, previousIntent: Intent = Intent.NONE): Intent {
        if (event.key == Key.UNKNOWN || event.phase == Phase.UP) return Intent.NONE
        if (event.phase == Phase.REPEAT &&
            event.key in setOf(Key.CONFIRM, Key.DELETE, Key.BACK, Key.MENU, Key.PLAY_PAUSE)
        ) return Intent.NONE
        val intent = when (event.key) {
            Key.UP -> Intent.MOVE_UP
            Key.DOWN -> Intent.MOVE_DOWN
            Key.LEFT -> Intent.MOVE_LEFT
            Key.RIGHT -> Intent.MOVE_RIGHT
            Key.CONFIRM -> Intent.CONFIRM
            Key.BACK -> if (event.layer == Layer.DIALOG) Intent.CLOSE_DIALOG else Intent.BACK
            Key.MENU -> Intent.OPEN_MENU
            Key.PLAY_PAUSE -> if (event.layer == Layer.PLAYER) Intent.TOGGLE_PLAY else Intent.CONFIRM
            Key.DELETE -> if (event.layer == Layer.DIALOG) Intent.NONE else Intent.DELETE
            Key.UNKNOWN -> Intent.NONE
        }
        if (intent == Intent.NONE) return intent
        if (previous != null && previous.device != event.device &&
            previousIntent == intent &&
            event.atMs - previous.atMs in 0..ECHO_WINDOW_MS
        ) return Intent.NONE
        return intent
    }
}
