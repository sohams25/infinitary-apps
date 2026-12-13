package com.getinfinitary.app.journeys

import android.view.KeyEvent
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * INF-7399, from a report of an iPhone whose "N new" went round its new cards without end. Data: the sample's three cards,
 * which the sample never marks seen, as a computer that refuses every sighting. Completion: "N new" shows beside the
 * pager and the chevrons carry a dot toward the unread cards; each press shows a card it has not shown, in the stack's
 * order, and once it has shown them all it goes away rather than going round again; Ctrl+Alt+Shift+] does the same as
 * a press. The `cards-new` part of the Android check (scripts/android-test-plan.ts), the iPhone's `testNewCardsWalk`,
 * which also joins a test home that takes sightings; `PhoneNewCardsTest` holds that half of the rule.
 */
@RunWith(AndroidJUnit4::class)
class CardsNewJourney : SampleHomeJourney() {
    @Test
    fun testNewCardsWalk() {
        openSample()
        waitFor("N new beside the pager") { exists(hasTestTag("card-new")) }
        compose.onNodeWithTag("card-new").assertTextEquals("2 NEW")
        waitForBody(photoCard)
        assertTrue("The next chevron carries a dot toward the unread cards", exists(hasTestTag("next-card-dot")))
        assertFalse("Nothing unread lies before the first card", exists(hasTestTag("previous-card-dot")))

        // A press shows the first new card in the stack's order, once the shown card's body has drawn.
        compose.onNodeWithTag("card-new").performClick()
        waitFor("the friday card shown by N new") { shows(fridayCard) && !shows(photoCard) }
        waitForBody(fridayCard)
        // The Mac's chord for the next new card does what a press does.
        waitFor("N new still offering the third card") { exists(hasTestTag("card-new")) }
        key(KeyEvent.KEYCODE_RIGHT_BRACKET, KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON or KeyEvent.META_ALT_ON)
        waitFor("the swap card shown by the chord") { shows(swapCard) && !shows(fridayCard) }
        // Every new card has been shown once: N new goes away rather than going round again.
        waitFor("N new to go away") { !exists(hasTestTag("card-new")) }
        assertFalse("The row did not go round again", shows(photoCard))
    }

    /** A press that leaves a card before its body drew comes back to it once more (`PhoneNewCards`), so each press waits for the draw. */
    private fun waitForBody(card: String) =
        waitFor("$card's body to draw") { exists(hasTestTag("card-body") and hasAnyAncestor(hasTestTag(card))) }
}
