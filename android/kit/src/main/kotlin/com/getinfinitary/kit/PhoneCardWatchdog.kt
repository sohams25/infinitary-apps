package com.getinfinitary.kit

/**
 * Whether a shown card's body stopped answering (the iPhone's `CardWatchdog`, INF-804 and INF-1338). The host looks every
 * two seconds and pings; three looks in a row that heard nothing since the one before are a stall. A card that is not
 * on screen, loaded and in front is never counted, since a hidden page is paused rather than stuck.
 */
class PhoneCardWatchdog {
    sealed interface Look {
        data object Wait : Look
        data class Ping(val seq: Int) : Look
        data object Stalled : Look
    }

    private var sent = 0
    private var heard = 0
    private var answered = 0
    private var missed = 0
    private var born = false
    private var running = false

    fun look(shown: Boolean): Look {
        if (!shown) { missed = 0; return Look.Wait }
        // A page that has run nothing yet is the engine still starting it, as a page still loading is; only once it has
        // run the card's mount or answered a ping can a silence be the card's own.
        if (running) {
            // A stall is a card that answered nothing since the last look; a slow answer is still an answer.
            missed = if (heard >= sent || heard > answered) 0 else missed + 1
            answered = heard
            if (missed >= MISSES) return Look.Stalled
        }
        sent += 1
        return Look.Ping(sent)
    }

    /** The page ran the card's mount, which tells the host before it builds the body, so a body that loops as it loads is still counted. */
    fun pageMounted() { running = true }

    /** Until the body's frame can answer, the card's page answers each ping for it, so a body still loading is never counted. */
    fun pageAnswered(seq: Int) { running = true; if (!born) heard = maxOf(heard, seq) }

    /** The body's bridge is listening: its first word answers every ping before it, and from here only its own pongs count. */
    fun bodyReady() { running = true; born = true; heard = sent }

    fun bodyAnswered(seq: Int) { heard = maxOf(heard, seq) }

    companion object {
        /** Looks in a row with no answer that make a stall. */
        const val MISSES = 3
        const val LOOK_MS = 2_000L
    }
}
