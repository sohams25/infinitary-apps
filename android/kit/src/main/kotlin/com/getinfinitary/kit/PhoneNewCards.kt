package com.getinfinitary.kit

/**
 * "N new" on Home (the iPhone's, INF-4541 and INF-7399): it shows each new card besides the shown one once, in the stack's
 * order, and goes away once it has shown them all, whether or not their sightings reached the computer, rather than going
 * round again. Before it goes it comes back once to each card it passed before that card's body drew while shown at rest.
 * A card update that arrives later is new to it again, since a card is counted by its update.
 */
class PhoneNewCards {
    /** The card updates a press left or showed that were still new, which later presses pass over. */
    private var shown = emptyList<String>()
    /** The card updates that drew while shown at rest, whether or not their sighting reached the computer. */
    private val read = mutableSetOf<String>()
    /** The card updates a press came back to after showing every new card once, which it does not come back to again. */
    private val returned = mutableSetOf<String>()

    /** The new cards besides `shown`, in stack order. */
    fun fresh(stack: List<PhoneCard>, shown: PhoneCard?): List<PhoneCard> = stack.filter { it.id != shown?.id && !it.currentUpdateSeen }

    /** The new cards a press has not yet left or shown; once it has shown them all, the ones it passed before they drew. */
    fun unshown(stack: List<PhoneCard>, shown: PhoneCard?): List<PhoneCard> {
        val fresh = fresh(stack, shown)
        val first = fresh.filter { key(it) !in this.shown }
        if (first.isNotEmpty()) return first
        return fresh.filter { key(it) !in read && key(it) !in returned }
    }

    /** The card's body drew while it was shown at rest. */
    fun drew(card: PhoneCard) { read += key(card) }

    /** What a press shows: the first card `unshown` names, now counted as shown; null when none is left. */
    fun press(stack: List<PhoneCard>, shown: PhoneCard?): PhoneCard? {
        val next = unshown(stack, shown).firstOrNull() ?: return null
        val still = stack.filter { !it.currentUpdateSeen }.map(::key).toSet()
        val passed = this.shown.filter { it in still }.toMutableList()
        if (key(next) in passed) returned += key(next)
        for (card in listOfNotNull(shown, next)) if (key(card) !in passed) passed += key(card)
        this.shown = passed
        read.retainAll(still)
        returned.retainAll(still)
        return next
    }

    private fun key(card: PhoneCard) = card.id + "\u001F" + (card.currentUpdateId ?: card.offerId ?: "")
}
