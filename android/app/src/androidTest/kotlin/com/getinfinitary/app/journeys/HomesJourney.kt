package com.getinfinitary.app.journeys

import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The homes part (docs/android.md, "Several computers"; the iPhone's `testSeveralComputers`). Intent: the phone keeps two
 * computers it joined, shows one at a time, switches with one tap and never by itself, and Leave forgets only the
 * computer its confirmation named. Data: the test home and a second real home in a process of its own
 * (tests/helpers/phoneSecondHome.ts), each with its own key, port and link. Completion: Add another computer joins the
 * second, which shows with its own card; the Your computer page marks the first Answers now, Not answering from here
 * while its home is offline and Answers now again, with no switch; a tap shows the first; leaving the first shows the
 * second, still kept and in reach; leaving the second ends on the first screen; and each home lists no device after.
 */
@RunWith(AndroidJUnit4::class)
class HomesJourney : JoinedJourney() {
    @Test
    fun testSeveralComputers() {
        picture("join-screen")
        joinByLink(JourneyHome.link())
        openComputer(FIRST_HOME)
        val second = JourneyHome.call("second-home")
        val secondControl = JourneyHome.reachable(second.getString("control"))
        assertEquals(SECOND_HOME, second.getString("name"))
        tap("add-computer")
        joinByLink(JourneyHome.link(secondControl))

        // The second computer shows its own card: a card raised there arrives here, and is not the first's.
        JourneyHome.call("review-finding", secondControl)
        waitFor("the second computer's card") { exists(hasTestTag("card-title") and hasText(REVIEW_CARD)) }

        // The first stays kept and is looked at, never switched to, as its home goes away and comes back.
        openComputer(SECOND_HOME)
        val first = hasTestTag("kept-computer") and hasAnyDescendant(hasText(FIRST_HOME))
        waitFor("the first computer marked Answers now") { exists(first and hasAnyDescendant(hasText("Answers now"))) }
        picture("computer-page-two-kept")
        JourneyHome.call("offline")
        try {
            computerPageAgain(SECOND_HOME)
            waitFor("the first computer marked Not answering from here") { exists(first and hasAnyDescendant(hasText("Not answering from here"))) }
            picture("computer-page-not-answering")
        } finally {
            // The home answers no phone until it is online again, and every journey after this one in the run shares it.
            JourneyHome.call("online")
        }
        computerPageAgain(SECOND_HOME)
        waitFor("the first computer marked Answers now again") { exists(first and hasAnyDescendant(hasText("Answers now"))) }

        // A tap shows the first computer, whose own card shows and the second's does not.
        compose.onNode(first, useUnmergedTree = true).performClick()
        waitFor("the first computer's card") { exists(hasTestTag("card-title") and hasText(FIRST_CARD)) }
        assertFalse("The second computer's card is not the first's", exists(hasTestTag("card-title") and hasText(REVIEW_CARD)))

        // Leave forgets only the computer it named: the second shows next, still kept and in reach.
        openComputer(FIRST_HOME)
        tap("computer-leave")
        tap("computer-leave-confirm")
        waitFor("the second computer after leaving the first") { exists(hasTestTag("card-title") and hasText(REVIEW_CARD)) }
        openComputer(SECOND_HOME)
        assertFalse("The first computer is no longer kept", exists(first))
        waitFor("the second computer in reach") { exists(hasTestTag("computer-leave") and hasAnyDescendant(hasText("Leave"))) }
        tap("computer-leave")
        tap("computer-leave-confirm")
        waitFor("the first screen after leaving the last computer") { exists(hasTestTag("join-paste")) }

        assertEquals("The first home forgot this phone", 0, JourneyHome.call("state", method = "GET").getJSONArray("devices").length())
        assertEquals("The second home forgot this phone", 0, JourneyHome.call("state", secondControl, method = "GET").getJSONArray("devices").length())
    }

    private companion object {
        /** The card the home's `review-finding` control raises (tests/helpers/phoneHome.ts). */
        const val REVIEW_CARD = "Review the phone connection finding"
    }
}
