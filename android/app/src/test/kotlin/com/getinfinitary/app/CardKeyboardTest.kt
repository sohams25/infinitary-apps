package com.getinfinitary.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The iPhone's rules for a card under the keyboard (docs/ios.md, "Cards"), as `CardKeyboard` words them in pixels. The
 * captain's reports: INF-6269's quarter for the choices, INF-3468's "have a little margin between the focused textbox
 * and the bottom edge of the card", INF-2568's reply that must stay in view.
 */
class CardKeyboardTest {
    private val margin = 48

    @Test
    fun theChoicesStayAtTheFootOnlyWhileTheBarAndTheyTakeAQuarterOfTheRoom() {
        assertTrue(CardKeyboard.pins(room = 2000, bar = 150, foot = 350))
        assertFalse(CardKeyboard.pins(room = 2000, bar = 150, foot = 351))
    }

    @Test
    fun aBoxAlreadyInViewIsLeftWhereItIs() {
        assertEquals(100, CardKeyboard.restingScroll(scroll = 100, viewport = 600, content = 1600, box = Span(300, 380), margin = margin))
    }

    @Test
    fun aBoxAboveTheRoomComesBackToItsTop() {
        assertEquals(200, CardKeyboard.restingScroll(scroll = 500, viewport = 600, content = 1600, box = Span(200, 280), margin = margin))
    }

    @Test
    fun aBoxAtTheContentsEndRestsWithTheMarginThanksToTheExtraRoomTheContentRuns() {
        val rests = CardKeyboard.restingScroll(scroll = 0, viewport = 600, content = 1000 + margin, box = Span(920, 1000), margin = margin)
        assertEquals(1000 + margin - 600, rests)
    }

    @Test
    fun aBoxTallerThanTheRoomFillsItWithItsFootWhereTheCaretTypes() {
        assertEquals(700 - 400, CardKeyboard.restingScroll(scroll = 0, viewport = 400, content = 1600, box = Span(100, 700), margin = margin))
    }

    @Test
    fun aCardRisesAsFarAsShowsItsFootButNeverPastTheFieldsTop() {
        assertEquals(0, CardKeyboard.lift(overflow = 0, field = Span(10, 90), room = 400, margin = margin))
        assertEquals(10, CardKeyboard.lift(overflow = 120, field = Span(10, 90), room = 400, margin = margin))
        assertEquals(120, CardKeyboard.lift(overflow = 120, field = Span(380, 460), room = 400, margin = margin))
    }

    @Test
    fun aCardRisesEnoughForTheFieldsFootAndItsMarginToStayInTheRoom() {
        assertEquals(148, CardKeyboard.lift(overflow = 150, field = Span(20, 500), room = 400, margin = margin))
    }
}
