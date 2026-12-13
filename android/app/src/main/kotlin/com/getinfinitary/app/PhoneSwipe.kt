package com.getinfinitary.app

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import com.getinfinitary.kit.PhoneSwipeRecognizer
import com.getinfinitary.kit.PhoneTouchTrail
import androidx.compose.runtime.getValue

/**
 * A one-finger sideways swipe anywhere on the node (the iPhone's `PhoneCardSwipe`): the card row's, and the one a card
 * thrown to decide builds on. `PhoneSwipeRecognizer` decides it from the touch's own samples; this reads them off the
 * pointer events, in dp, and takes the swipe's touches from the node's children once it begins, so a card's scroller or
 * body never also reacts to a sideways drag. A touch that lands where `claimed` says, in the node's own pixels, stays its
 * children's; `allowed` is asked as a finger lands.
 *
 * `moved` and `ended` carry how far the finger went sideways past the deciding dp, in dp. `ended` also carries the
 * finger's speed in dp a second, null when the swipe was cancelled.
 */
@Composable
internal fun Modifier.phoneSwipe(
    allowed: () -> Boolean,
    claimed: (Offset) -> Boolean,
    began: () -> Unit,
    moved: (Double) -> Unit,
    ended: (Double, Double?) -> Unit,
): Modifier {
    val allowedNow by rememberUpdatedState(allowed)
    val claimedNow by rememberUpdatedState(claimed)
    val beganNow by rememberUpdatedState(began)
    val movedNow by rememberUpdatedState(moved)
    val endedNow by rememberUpdatedState(ended)
    return pointerInput(Unit) {
        val unit = density.toDouble()
        awaitEachGesture {
            // The pass before the children's, so a child that would take the touch has not yet.
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!allowedNow()) return@awaitEachGesture
            fun sample(at: Offset, millis: Long) = PhoneTouchTrail.Sample(at.x / unit, at.y / unit, millis / 1000.0)
            val recognizer = PhoneSwipeRecognizer(sample(down.position, down.uptimeMillis), claimedNow(down.position))
            val velocity = VelocityTracker().apply { addPointerInputChange(down) }
            var swiping = false
            try {
                while (recognizer.state != PhoneSwipeRecognizer.State.Failed) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    val fingers = event.changes.count { it.pressed }
                    velocity.addPointerInputChange(change)
                    if (swiping && fingers > 1) break
                    val samples = change.historical.map { sample(it.position, it.uptimeMillis) } + sample(change.position, change.uptimeMillis)
                    // Read before the swipe consumes the lift: `changedToUp` is false for a consumed change.
                    val lifted = !change.pressed
                    if (recognizer.follow(samples, fingers) != PhoneSwipeRecognizer.State.Swiping) {
                        // A tap or a scroll ends here, so the next touch starts a gesture of its own.
                        if (lifted) break else continue
                    }
                    if (!swiping) { swiping = true; beganNow() }
                    movedNow(recognizer.drag)
                    event.changes.forEach { it.consume() }
                    if (lifted) {
                        swiping = false
                        endedNow(recognizer.drag, velocity.calculateVelocity().x / unit)
                        return@awaitEachGesture
                    }
                }
            } finally {
                // A second finger, the system or the node leaving takes the touch away: the swipe ends cancelled.
                if (swiping) endedNow(recognizer.drag, null)
            }
        }
    }
}
