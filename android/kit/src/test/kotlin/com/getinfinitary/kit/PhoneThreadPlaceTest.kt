package com.getinfinitary.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * INF-3124, the captain: "interacting with a thread on a card: currently, it auto scroll down to the latest message
 * update at the bottom. That disrupts my flow", built as direction B: the thread follows only while the captain rests at
 * its foot, counts what came while they read above, and their own reply always goes to the foot.
 */
class PhoneThreadPlaceTest {
    private val density = 2.625f
    private fun line(who: String) = json(mapOf("who" to who, "text" to "$who line"))
    private val fourteen = listOf(line("firstmate"), line("captain")) + List(12) { line("firstmate") }

    /** The captain scrolls up from the foot and lets go there, as a finger does. */
    private fun PhoneThreadPlace.readAbove() {
        resting(false)
        read(PhoneThreadPlace.Reading(below = 900f, top = 300f), density)
        resting(true)
    }

    @Test fun newLinesAtTheFootOpenAtTheFirstOfThem() {
        val place = PhoneThreadPlace()
        place.read(PhoneThreadPlace.Reading(below = 0f, top = 1200f), density)
        assertEquals(PhoneThreadPlace.Move.Message(14), place.arrived(14, fourteen + line("firstmate") + line("firstmate")))
    }

    @Test fun newLinesWhileReadingAboveMoveNothingAndAreCountedForTheJump() {
        val place = PhoneThreadPlace()
        place.readAbove()
        assertFalse(place.follows)
        assertEquals(PhoneThreadPlace.Move.None, place.arrived(14, fourteen + line("firstmate") + line("firstmate")))
        assertEquals(2, place.unreadCount)
        // A size change while the captain reads above, such as the keyboard, keeps their place.
        assertEquals(PhoneThreadPlace.Move.None, place.read(PhoneThreadPlace.Reading(below = 700f, top = 300f), density))
        assertEquals(PhoneThreadPlace.Move.Message(14), place.jump())
        assertEquals(0, place.unreadCount)
    }

    @Test fun theCaptainsOwnReplyAlwaysGoesToTheFoot() {
        val place = PhoneThreadPlace()
        place.readAbove()
        place.arrived(14, fourteen + line("firstmate"))
        assertEquals(PhoneThreadPlace.Move.Foot, place.arrived(15, fourteen + line("firstmate") + line("captain")))
        assertTrue(place.follows)
        assertEquals(0, place.unreadCount)
    }

    @Test fun aFollowingThreadHoldsItsFootThroughAChangeOfSize() {
        val place = PhoneThreadPlace()
        place.read(PhoneThreadPlace.Reading(below = 0f, top = 1200f), density)
        // The message box under the card grows and shortens the thread from below.
        assertEquals(PhoneThreadPlace.Move.Foot, place.read(PhoneThreadPlace.Reading(below = 160f, top = 1200f), density))
    }
}
