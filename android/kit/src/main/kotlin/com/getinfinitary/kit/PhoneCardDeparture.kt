package com.getinfinitary.kit

/**
 * The card that comes up when the shown card leaves the stack, by the Mac's own rule (`departureIndex` with
 * `neighboursOf`, src/renderer/src/app/stack.ts, as the iPhone's `PhoneCardDeparture` replays it): the first unread card
 * in stack order, else the card nearest after where the shown card was, else the nearest before it, else the first card.
 * `PhoneCardDepartureTest` replays the Mac's own choices, which scripts/generate-phone-scene.ts records.
 */
object PhoneCardDeparture {
    /** `previous` is the stack as it stood with `left` shown and `ids` the stack now; null when no card is left. */
    fun comesUp(left: String?, previous: List<String>, ids: List<String>, unread: (String) -> Boolean): String? {
        ids.firstOrNull(unread)?.let { return it }
        val at = left?.let(previous::indexOf)?.takeIf { it >= 0 }
        if (at != null) {
            val neighbours = previous.drop(at + 1) + previous.take(at).reversed()
            neighbours.firstOrNull { it in ids }?.let { return it }
        }
        return ids.firstOrNull()
    }
}
