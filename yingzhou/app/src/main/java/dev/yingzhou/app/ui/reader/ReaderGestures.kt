package dev.yingzhou.app.ui.reader

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs

/** Observes edge swipes without taking ordinary drags away from the pager or image zoom. */
internal fun Modifier.readerEdgeSwipe(key: Any, atStart: () -> Boolean, atEnd: () -> Boolean,
    previous: () -> Unit, next: () -> Unit): Modifier = pointerInput(key) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val beganAtStart = atStart()
        val beganAtEnd = atEnd()
        var x = down.position.x
        var y = down.position.y
        var multi = false
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.count { it.pressed } > 1) multi = true
            event.changes.firstOrNull { it.id == down.id }?.let { x = it.position.x; y = it.position.y }
        } while (event.changes.any { it.pressed })
        val dx = x - down.position.x
        val dy = y - down.position.y
        if (!multi && abs(dx) > viewConfiguration.touchSlop * 4 && abs(dx) > abs(dy) * 1.5f) {
            if (dx > 0 && beganAtStart) previous()
            else if (dx < 0 && beganAtEnd) next()
        }
    }
}

/** Observe taps after children: buttons, drag recognition and nested scrolling retain precedence. */
internal fun Modifier.inkTaps(key: Any, onZone: (Int) -> Unit): Modifier = pointerInput(key) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var tap = !down.isConsumed
        do {
            val event = awaitPointerEvent()
            val change = event.changes.singleOrNull()
            if (change == null || change.id != down.id || change.isConsumed ||
                (change.position - down.position).getDistance() > viewConfiguration.touchSlop) tap = false
        } while (event.changes.any { it.pressed })
        if (tap && size.width > 0 && size.height > 0) {
            onZone(dev.yingzhou.app.reader.InkReaderRules.zone(down.position.x / size.width, down.position.y / size.height))
        }
    }
}
