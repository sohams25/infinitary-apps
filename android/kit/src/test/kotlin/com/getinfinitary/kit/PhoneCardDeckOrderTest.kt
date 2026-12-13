package com.getinfinitary.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * INF-11143, the captain: "when i start dragging a card, the next card reveals, but after i actually release the first
 * card, it's not the previously revealed card that shows up underneath" and "i click on the diagram, instead of opening the
 * diagram it would jump to another card". The plan's answer: the card that comes up after a throw is the card drawn
 * underneath, in stack order, and nothing moves the deck while a throw holds it. The iPhone's `PhoneCardDeckOrderTests`.
 */
class PhoneCardDeckOrderTest {
    private fun version(id: String) = PhoneSwipeCardVersion(cardId = id, offerId = "offer-$id", body = "<p>$id</p>")

    /**
     * A bounded check: after a throw the card that comes up is the card the deck drew underneath while the finger held it,
     * never a card held for Undo or leaving, and it stays shown when the earlier choice's send leaves the stack, when the
     * 4-second hold ends and when the thrown card leaves. Every stack of 1 to 7 cards, every shown card, and an earlier throw
     * still held on any other card or none, run through the deck order and the hold the app calls, in the app's order: drag,
     * let go, commit (which sends the earlier choice), its send landing, the hold ending.
     */
    @Test fun theCardThatComesUpIsTheCardDrawnUnderneath() {
        var states = 0
        for (count in 1..7) {
            val ids = (1..count).map { "card-$it" }
            for (shown in ids) for (earlier in listOf<String?>(null) + ids.filter { it != shown }) {
                states += 1
                val name = "$ids shown $shown earlier ${earlier ?: "none"}"
                val hold = PhoneSwipeHold<String>()
                if (earlier != null) hold.hold(version(earlier), "Send", earlier)

                // While the finger drags, the deck draws the card underneath.
                val drawn = PhoneCardDeckOrder.underneath(shown, ids, hold.hidden).firstOrNull()

                // The throw lands: the thrown choice is held and the earlier one goes to be sent.
                val (token, effect) = hold.hold(version(shown), "Send", shown)
                val cameUp = PhoneCardDeckOrder.comesUp(shown, drawn, ids, ids, hold.hidden)
                assertEquals("$name: drew ${drawn ?: "nothing"}, came up ${cameUp ?: "nothing"}", drawn, cameUp)
                if (cameUp != null) {
                    assertFalse("$name: $cameUp is held or leaving", cameUp in hold.hidden)
                    assertTrue("$name: $cameUp is a thrown card", cameUp != earlier && cameUp != shown)
                }

                // The earlier choice's send leaves the stack.
                var stack = ids
                if (effect is PhoneSwipeHold.Effect.Send) {
                    assertEquals("$name: sent ${effect.entry.payload}", earlier, effect.entry.payload)
                    stack = stack.filter { it != effect.entry.version.cardId }
                    hold.stackChanged(stack.map(::version))
                }
                var selected = PhoneCardDeckOrder.keeps(cameUp, null, ids, stack, hold.hidden)
                assertEquals("$name: the earlier send moved the deck to ${selected ?: "nothing"}", cameUp, selected)

                // The 4-second hold ends and the thrown choice is sent; then the stack drops it.
                val ended = hold.timerFired(token)
                assertEquals("$name: the hold sent $ended", PhoneSwipeHold.Effect.Send(PhoneSwipeHold.Entry(token, version(shown), "Send", shown)), ended)
                val before = stack
                selected = PhoneCardDeckOrder.keeps(selected, null, before, stack, hold.hidden)
                assertEquals("$name: the hold's end moved the deck to ${selected ?: "nothing"}", cameUp, selected)
                assertTrue("$name: the sent card shows again underneath",
                    PhoneCardDeckOrder.underneath(selected.orEmpty(), stack, hold.hidden).all { it != shown })
                stack = stack.filter { it != shown }
                hold.stackChanged(stack.map(::version))
                selected = PhoneCardDeckOrder.keeps(selected, null, before, stack, hold.hidden)
                assertEquals("$name: the thrown card leaving moved the deck to ${selected ?: "nothing"}", cameUp, selected)
                assertTrue("$name: ${hold.hidden} stay hidden after the stack dropped them", hold.hidden.isEmpty())
            }
        }
        // Each count n gives n shown cards times n choices of earlier card (n - 1 others or none).
        assertEquals((1..7).sumOf { it * it }, states)
    }

    /** The deck draws the cards after the shown one in stack order, going round, so the last card's next is the first. */
    @Test fun theLastCardDrawsTheFirstUnderIt() {
        val ids = listOf("card-1", "card-2", "card-3", "card-4")
        assertEquals(listOf("card-1", "card-2"), PhoneCardDeckOrder.underneath("card-4", ids))
        assertEquals(listOf("card-4", "card-1"), PhoneCardDeckOrder.underneath("card-2", ids, setOf("card-3")))
        assertTrue(PhoneCardDeckOrder.underneath("card-9", ids).isEmpty())
    }

    /** A card closed on the computer while shown: the next card after it in the stack as it stood comes up, going round, and a drawn card that left meanwhile gives way to that next card. */
    @Test fun aCardClosedElsewhereBringsUpTheNextInStackOrder() {
        val previous = listOf("card-1", "card-2", "card-3", "card-4")
        assertEquals("card-1", PhoneCardDeckOrder.keeps("card-4", null, previous, listOf("card-1", "card-2", "card-3"), emptySet()))
        assertEquals("card-4", PhoneCardDeckOrder.keeps("card-2", null, previous, listOf("card-1", "card-3", "card-4"), setOf("card-3")))
        assertEquals("card-4", PhoneCardDeckOrder.comesUp("card-2", "card-3", previous, listOf("card-1", "card-4"), emptySet()))
        assertNull(PhoneCardDeckOrder.keeps("card-1", null, listOf("card-1"), emptyList(), emptySet()))
    }

    /** A refused or settled send hands its card back to the stack: the deck no longer leaves it out. */
    @Test fun aSettledSendShowsItsCardAgain() {
        val hold = PhoneSwipeHold<String>()
        hold.hold(version("card-1"), "Send", "card-1")
        hold.flush()
        assertEquals(setOf("card-1"), hold.hidden)
        hold.settled("card-1")
        assertTrue(hold.hidden.isEmpty())
        hold.leave("card-2")
        assertEquals(setOf("card-2"), hold.hidden)
    }

    /**
     * A bounded check: a throw or tapped fly-off whose flight was cancelled (by Undo, a chevron, the count's menu, the
     * switch or a close) never holds or sends its choice when it lands, and each thrown choice is sent at most once. Every
     * sequence of six events, driven through the flights and the hold as the app drives them.
     */
    @Test fun aStaleFlightNeverHoldsOrSends() {
        val events = listOf("throw", "landCurrent", "landStale", "cancel", "timer", "flush", "undo", "cardClosed")
        var sequences = 0
        // Each sequence replays from a fresh deck, so no branch shares state with another.
        fun run(sequence: List<String>) {
            val flights = PhoneSwipeFlights()
            val hold = PhoneSwipeHold<String>()
            val flying = mutableMapOf<Long, String>()
            val stale = mutableMapOf<Long, String>()
            val cancelled = mutableSetOf<String>()
            val sent = mutableMapOf<String, Int>()
            var thrown = 0

            fun record(effect: PhoneSwipeHold.Effect<String>) {
                if (effect !is PhoneSwipeHold.Effect.Send) return
                val payload = effect.entry.payload
                val count = (sent[payload] ?: 0) + 1
                sent[payload] = count
                assertEquals("$sequence: $payload sent $count times", 1, count)
                assertFalse("$sequence: $payload was cancelled in flight and still sent", payload in cancelled)
            }

            for (event in sequence) when (event) {
                // A second throw waits for the flying card: the deck takes no drag while one flies.
                "throw" -> if (!flights.flying) { thrown += 1; flying[flights.begin()] = "choice-$thrown" }
                "landCurrent" -> {
                    val token = flights.current
                    val choice = token?.let { flying[it] }
                    if (token != null && choice != null && flights.land(token)) {
                        flying.remove(token)
                        record(hold.hold(version(choice), "Send", choice).second)
                    }
                }
                "landStale" -> for ((token, choice) in stale) assertFalse("$sequence: $choice's cancelled flight landed", flights.land(token))
                "cancel" -> {
                    val token = flights.current
                    val choice = token?.let { flying[it] }
                    if (token != null && choice != null) {
                        flights.cancel()
                        flying.remove(token)
                        stale[token] = choice
                        cancelled += choice
                    }
                }
                "timer" -> hold.current?.token?.let { record(hold.timerFired(it)) }
                "flush" -> record(hold.flush())
                "undo" -> hold.undo()
                "cardClosed" -> hold.stackChanged(emptyList())
            }
            sequences += 1
        }

        fun explore(prefix: List<String>) {
            if (prefix.size == 6) { run(prefix); return }
            for (event in events) explore(prefix + event)
        }
        explore(emptyList())
        assertEquals(262_144, sequences)
    }

    /** Plan item 10: a throw that resists on a card that cannot take a press says why, in the order the throw checks. */
    @Test fun aResistOnAnUnavailableCardSaysWhy() {
        fun makeCard(actions: List<Any>) = PhoneCard.read(json(mapOf(
            "id" to "card-1", "title" to "Harbour notice", "author" to "crewmate", "body" to "<p>The notice is ready.</p>", "actions" to actions,
        )))
        val card = makeCard(listOf(mapOf("id" to "send", "label" to "Send", "default" to true)))
        val note = makeCard(emptyList())
        val cannot = PhoneSwipeCardState(canChange = false, changing = true, revealed = false)
        assertEquals(PhoneSwipeWait.OutOfReach, PhoneSwipeWait.of(card, cannot, inReach = false))
        // A phone in reach that may only read cannot change by waiting, so it says nothing.
        assertNull(PhoneSwipeWait.of(card, cannot, inReach = true))
        assertEquals(PhoneSwipeWait.Sending, PhoneSwipeWait.of(card, PhoneSwipeCardState(changing = true, revealed = false), inReach = true))
        assertEquals(PhoneSwipeWait.Loading, PhoneSwipeWait.of(card, PhoneSwipeCardState(revealed = false), inReach = true))
        assertNull(PhoneSwipeWait.of(note, PhoneSwipeCardState(revealed = false, carryHolds = true), inReach = true))
        assertNull(PhoneSwipeWait.of(card, PhoneSwipeCardState(carryHolds = true), inReach = true))
    }
}
