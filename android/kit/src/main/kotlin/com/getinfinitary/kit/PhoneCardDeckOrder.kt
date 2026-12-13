package com.getinfinitary.kit

/**
 * INF-11143: Swipe to decide's one deck order (the iPhone's `PhoneCardDeckOrder`). The cards drawn under the shown card are
 * the ones after it in stack order, going round, less the hidden ones (a choice held for Undo, a card whose send has not yet
 * left the stack); the card that comes up when the shown card leaves the deck, by a throw, a menu pick, a tapped button,
 * putting it aside or closing on the computer, is the card drawn under it. Unread cards wait for "N new", as the count and
 * chevrons go. The row, with Swipe to decide off, keeps the Mac's rule (`PhoneCardDeparture`).
 */
object PhoneCardDeckOrder {
    /** The cards after `shown` in `ids`, going round, that are not hidden, nearest first, at most `depth` of them; a shown card missing from `ids` draws nothing under it. */
    fun underneath(shown: String, ids: List<String>, hidden: Set<String> = emptySet(), depth: Int = 2): List<String> =
        round(shown, ids).filter { it !in hidden }.take(depth)

    /**
     * The card that comes up when `left` leaves the deck. `drawn` is the card drawn under it while a finger or a throw held
     * the deck, which comes up while it is still on the deck; otherwise the next card after `left` in `previous`, the stack
     * as it stood with `left` shown, that is still in `ids` and not hidden; null when no card is left to show.
     */
    fun comesUp(left: String?, drawn: String? = null, previous: List<String>, ids: List<String>, hidden: Set<String>): String? {
        val showable = ids.filter { it !in hidden }
        if (drawn != null && drawn in showable) return drawn
        if (left != null) round(left, previous).firstOrNull { it in showable }?.let { return it }
        return showable.firstOrNull()
    }

    /** The shown card after the stack changed: `selected` while it is still on the deck, which nothing re-picks, else the card that comes up after it, `drawn` first. */
    fun keeps(selected: String?, drawn: String? = null, previous: List<String>, ids: List<String>, hidden: Set<String>): String? {
        if (selected != null && selected in ids && selected !in hidden) return selected
        return comesUp(selected, drawn, previous, ids, hidden)
    }

    private fun round(after: String, ids: List<String>): List<String> {
        val at = ids.indexOf(after)
        if (at < 0) return emptyList()
        return ids.drop(at + 1) + ids.take(at)
    }
}

/**
 * INF-11143: the deck's throws and tapped fly-offs in flight. Each flight carries a token; Undo, a chevron, the count's menu,
 * turning the switch off and the shown card closing cancel it, and a flight that lands with a token that is no longer
 * current does nothing: it never holds or sends its choice.
 */
class PhoneSwipeFlights {
    var current: Long? = null
        private set
    private var next = 1L

    val flying: Boolean get() = current != null

    /** Starts a flight, replacing any other, and returns its token. */
    fun begin(): Long = next++.also { current = it }

    fun cancel() { current = null }

    /** Whether `token` is still the flight in progress. */
    fun isCurrent(token: Long): Boolean = current == token

    /** Ends the flight `token`; false for a flight that was cancelled or replaced, which must do nothing more. */
    fun land(token: Long): Boolean {
        if (current != token) return false
        current = null
        return true
    }
}

/** INF-11143: why a throw resists on a card that cannot take a press right now, for the reason pill's words. */
enum class PhoneSwipeWait {
    /** The phone cannot send changes to its computer. */
    OutOfReach,
    /** The card is sending a press already. */
    Sending,
    /** The card's body has not finished loading, so its answers cannot be read. */
    Loading;

    companion object {
        /**
         * Why a throw on `card` in `state` resists as [PhoneSwipeBlockReason.Unavailable], in the order
         * `PhoneSwipeDecision.resolve` checks: null when it waits on none of these, such as a past card, a panel's card, one
         * held by photos still being added, or a phone in reach that may only read, which cannot change by waiting. A live
         * note takes a throw before its body loads, so loading never holds one.
         */
        fun of(card: PhoneCard, state: PhoneSwipeCardState, inReach: Boolean): PhoneSwipeWait? {
            if (card.isPast || card.isPanel) return null
            if (!state.canChange) return if (inReach) null else OutOfReach
            if (state.changing) return Sending
            if (card.actions.isNotEmpty() && !state.revealed) return Loading
            return null
        }
    }
}
