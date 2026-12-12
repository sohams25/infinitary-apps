package com.getinfinitary.kit

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * The card row's numbers and rules (the iPhone's `PhoneCardRowMotion`, INF-3110 "Row with a lean"), in dp and seconds
 * so the rules test on the JVM and the screen only turns them into pixels.
 */
object PhoneCardRowMotion {
    /** The first dp a finger travels decide whether it swipes or scrolls, and move nothing. */
    const val DECIDE = 10.0
    /** A swipe travels at least this many times as far sideways as up or down; otherwise the card scrolls. */
    const val SIDEWAYS = 1.5
    /** A finger that rests this long before it moves is selecting text, never swiping. */
    const val REST = 0.5
    /** Letting go past this share of the card's width slides on. */
    const val SLIDE_ON = 0.35
    /** Or letting go faster than this, in dp a second, toward the next card. */
    const val FLICK = 500.0
    /** The lean at the slide-on point, in degrees, which keeps growing a little past it. */
    const val LEAN = 3.0
    private const val LEAN_REACH = 1.4
    /** The share of the row's lean every card but the one the finger took takes (INF-3460: dragged 3°, incoming 2°). */
    const val BESIDE_LEAN = 2.0 / 3.0
    /** With no card that way the row moves this share of the finger's travel, then glides back. */
    private const val ENDS_GIVE = 0.3
    /** Under Reduce Motion the card dims this much at the slide-on point. */
    private const val DIM = 0.45
    /** The chevron toward a side with no card shows this share as bright. */
    private const val HINT_AT_END = 0.35

    /** How far the row follows a finger that has dragged `drag` dp past the deciding ones. */
    fun travel(drag: Double, room: Boolean): Double = if (room) drag else drag * ENDS_GIVE

    /** How far a row moved `moved` dp is toward the slide-on point, 0 to 1. */
    fun progress(moved: Double, width: Double): Double = min(1.0, abs(moved) / (width * SLIDE_ON))

    /** The row's lean in degrees, which a drag past the slide-on point carries a little further. */
    fun lean(moved: Double, width: Double): Double = LEAN * (moved / (width * SLIDE_ON)).coerceIn(-LEAN_REACH, LEAN_REACH)

    /** Every card leans about its own foot: the one the finger took by the whole angle, every other by its share. */
    fun leaning(row: Double, card: String, grabbed: String?): Double = if (grabbed == null || grabbed == card) row else row * BESIDE_LEAN

    /** Under Reduce Motion: how far the shown card has dimmed at `progress`. */
    fun dim(progress: Double): Double = DIM * progress

    /** Under Reduce Motion: how bright the chevron at the side the finger heads to is at `progress`. */
    fun hint(progress: Double, room: Boolean): Double = if (room) progress else progress * HINT_AT_END

    /** What letting go does: slides on toward a card, or glides back. */
    sealed interface Release {
        /** `toward` is 1 for the next card, -1 for the one before. */
        data class Turn(val toward: Int) : Release
        data object GlideBack : Release
    }

    /**
     * A drag past the slide-on point, or a flick toward the card, slides to it; anything less glides back. `speed` is the
     * finger's at the lift in dp a second, none for a swipe that was cancelled; a swipe whose card left the stack meanwhile
     * (`kept` false) only glides back.
     */
    fun release(moved: Double, speed: Double?, width: Double, room: Boolean, kept: Boolean): Release {
        if (!kept || speed == null || !room || width <= 0 || moved == 0.0) return Release.GlideBack
        val far = abs(moved) >= width * SLIDE_ON
        val flick = abs(speed) >= FLICK && (speed < 0) == (moved < 0)
        return if (far || flick) Release.Turn(if (moved < 0) 1 else -1) else Release.GlideBack
    }
}

/** Home's row is a ring, as the Mac's pager goes round: past the last card comes the first, and before the first the last. */
object PhoneCardRing {
    fun index(place: Int, count: Int): Int = if (count > 0) ((place % count) + count) % count else 0

    /** A card of the row: `slot` 0 is the shown card, -1 the one before it, 1 the one after. */
    data class Slot(val slot: Int, val place: Int)

    /**
     * The row's cards around the shown one at `at`, in slot order: its neighbours going round. With two cards the other
     * sits on `side` alone, or on its own side in the stack when no move chose one; a lone card stands alone.
     */
    fun slots(at: Int, count: Int, side: Int?): List<Slot> {
        if (at !in 0 until count) return emptyList()
        return when (count) {
            1 -> listOf(Slot(0, at))
            2 -> {
                val other = 1 - at
                if ((side ?: if (at == 0) 1 else -1) < 0) listOf(Slot(-1, other), Slot(0, at)) else listOf(Slot(0, at), Slot(1, other))
            }
            else -> listOf(Slot(-1, index(at - 1, count)), Slot(0, at), Slot(1, index(at + 1, count)))
        }
    }

    /** How many cards a move heading `heading` (1 forward, -1 back) went from `from` to `to`, going round. */
    fun steps(from: Int, to: Int, count: Int, heading: Int): Int {
        if (count <= 0) return 0
        val forward = index(to - from, count)
        if (forward == 0) return 0
        return if (heading > 0) forward else forward - count
    }
}

/**
 * The row's release (INF-3460): a spring with no bounce that starts at the finger's speed and settles over `seconds`.
 * The row's lean returns upright on the same spring from rest. The start is held to the spring's own rate, the fastest
 * that never passes the target, so a hard flick carries on quickly but never overshoots.
 */
class PhoneCardRowGlide(val from: Double, val to: Double, speed: Double, private val lean: Double, seconds: Double) {
    /** The spring's rate, a turn per settle time. */
    val rate = 2 * PI / seconds
    /** The share of the way the row moves each second as the glide starts. */
    val start: Double = (to - from).let { change -> if (abs(change) > 0.5) min(rate, max(0.0, speed / change)) else 0.0 }

    /** The share of the way from `from` to `to` after `time` seconds: a critically damped spring, which reaches 1 only as time runs on. */
    fun share(time: Double): Double = 1 - (1 + (rate - start) * time) * exp(-rate * time)

    fun place(time: Double): Double = from + (to - from) * share(time)

    fun leaning(time: Double): Double = lean * (1 + rate * time) * exp(-rate * time)

    /** Within a third of a dp and a fiftieth of a degree, which no frame can show. */
    fun done(time: Double): Boolean = abs((to - from) * (1 - share(time))) < 0.3 && abs(leaning(time)) < 0.02
}
