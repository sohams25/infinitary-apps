package com.getinfinitary.kit

import kotlin.math.abs

/**
 * One touch's recognizer: it reads the rest and the travel from the touch's own samples (`PhoneTouchTrail`), so a swipe
 * heard late still moves the row as far as the finger went. It begins once the finger passes the deciding dp sideways and
 * without a rest, and gives the touch up otherwise: it leaves a scroll, a text selection or a body's own control alone.
 * Two fingers never swipe, and a touch that lands on a body's own sideways control (`claimed`) is the body's.
 */
class PhoneSwipeRecognizer(landing: PhoneTouchTrail.Sample, claimed: Boolean) {
    enum class State { Possible, Swiping, Failed }

    private val trail = PhoneTouchTrail(landing, PhoneCardRowMotion.DECIDE)
    var state = if (claimed) State.Failed else State.Possible
        private set

    /** How far the finger has gone sideways past the deciding dp, which is how far the row follows it. */
    val drag: Double get() = trail.dragX

    /** Takes the samples one event carried, oldest first, with the number of fingers down, and returns the state after. */
    fun follow(samples: List<PhoneTouchTrail.Sample>, fingers: Int): State {
        if (state == State.Failed) return state
        if (state == State.Possible && fingers > 1) { state = State.Failed; return state }
        trail.follow(samples)
        if (state == State.Swiping || trail.passed == null) return state
        val sideways = abs(trail.travelX) >= PhoneCardRowMotion.SIDEWAYS * abs(trail.travelY) && trail.travelX != 0.0
        state = if (trail.rested < PhoneCardRowMotion.REST && sideways) State.Swiping else State.Failed
        return state
    }
}
