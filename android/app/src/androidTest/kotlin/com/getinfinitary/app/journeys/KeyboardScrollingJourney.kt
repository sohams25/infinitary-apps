package com.getinfinitary.app.journeys

import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The `keyboard-scrolling` part, the iPhone's `testKeyboardOverScrollingCard`. INF-2568, the same report and the
 * captain's added ask: "scrolling a card should dismiss the keyboard if keyboard is up"; and on Android, a reply the
 * card's body pushed out of the card. Data: the merge card, whose facts and required actions run past the card.
 * Completion: the reply sits whole inside the card at rest and after the body scrolls; a reply growing to three lines
 * stays inside the card above the keyboard; a flick of the card with the keyboard up, from the reply or from the message
 * box, closes the keyboard, and the scroller following the caret does not.
 * Platform and resources as `KeyboardPinnedJourney`.
 */
@RunWith(AndroidJUnit4::class)
class KeyboardScrollingJourney : KeyboardJourney() {
    @Test
    fun testKeyboardOverScrollingCard() {
        val card = face(showOnly("merge-card"))
        assertReplyWhole("at rest", card)

        focus("card-reply")
        assertTyping("reply, merge card", card, place("card-reply"), inFoot = true)
        node("card-reply").performTextInput("one\ntwo\nthree")
        compose.waitForIdle()
        assertTyping("reply, merge card, three lines", card, place("card-reply"), inFoot = true)
        assertTrue("Typing in the reply put the keyboard away", keyboardUp())

        flick("reply focused, flick the card up")
        assertReplyWhole("after the body scrolled", card)

        focus("message-input")
        flick("message box focused, flick the card up")
    }

    /** A short flick up from the card's lower part, as a person scrolls to read on; the keyboard goes down at its start. */
    private fun flick(situation: String) {
        keyboard(up = false, situation) { node("card-scroll").performTouchInput { swipeUp(startY = bottom * 0.7f, endY = bottom * 0.2f, durationMillis = 150) } }
    }
}
