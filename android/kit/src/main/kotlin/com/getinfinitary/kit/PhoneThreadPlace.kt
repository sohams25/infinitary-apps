package com.getinfinitary.kit

import kotlinx.serialization.json.JsonElement

/**
 * A card back's thread keeps the captain's place, as the Mac's does (docs/card-threads.md, "Keeping your place"; INF-3124):
 * it opens at its foot and follows new messages and the working line only while the captain rests there. New messages
 * taller than the thread open at their first line, the captain's own reply always goes to the foot, and once they scroll
 * up nothing else moves it. While they read above, the jump down floats over the foot and counts what came.
 * The iPhone's `PhoneThreadScroller` holds the same rules in its view; this holds them apart from any view.
 */
class PhoneThreadPlace {
    /** Where the thread should go. */
    sealed interface Move {
        data object None : Move
        data object Foot : Move
        /** To the top of the message at this place in the thread. */
        data class Message(val index: Int) : Move
    }

    /** The scroller's geometry in pixels: how far its foot is below the view, and where the view's top stands. */
    data class Reading(val below: Float, val top: Float)

    var follows = true; private set
    var unreadCount = 0; private set
    private var unreadFrom: Int? = null
    private var opening: Int? = null
    private var atFoot = true
    private var resting = true
    private var last: Reading? = null

    /** What the foot's slack is: about one line from the foot still counts as at it, the Mac's. */
    private companion object { const val FOOT_SLACK_DP = 24f }

    /** Messages that came: the captain's own takes the thread to its foot; read above, they are counted; at the foot the first of them goes to the top. */
    fun arrived(old: Int, messages: List<JsonElement>): Move {
        val count = messages.size
        if (count <= old || old < 0) return Move.None
        return when {
            messages.subList(old, count).any { it["who"].text == "captain" } -> { follows = true; opening = null; clearUnread(); Move.Foot }
            !follows -> { unreadFrom = unreadFrom ?: old; unreadCount += count - old; Move.None }
            else -> { opening = old; Move.Message(old) }
        }
    }

    /** The scroller's geometry changed: the captain moved it, or its content or room did. */
    fun read(reading: Reading, density: Float): Move {
        val before = last
        last = reading
        atFoot = reading.below <= FOOT_SLACK_DP * density
        when {
            atFoot -> { follows = true; opening = null; clearUnread() }
            opening != null && before != null && kotlin.math.abs(reading.top - before.top) > 0.5f -> { follows = false; opening = null }
            follows && resting -> return keepFoot()
        }
        return Move.None
    }

    /** No finger or fling is on the thread; once one comes to rest, the thread follows only if it stands at its foot. */
    fun resting(now: Boolean) {
        resting = now
        if (now) follows = atFoot
    }

    /** The jump down: to the first message that came while reading above, or the foot. */
    fun jump(): Move {
        val from = unreadFrom
        clearUnread()
        return if (from != null) Move.Message(from) else Move.Foot
    }

    private fun keepFoot(): Move = opening?.let { Move.Message(it) } ?: Move.Foot

    private fun clearUnread() { unreadFrom = null; unreadCount = 0 }
}
