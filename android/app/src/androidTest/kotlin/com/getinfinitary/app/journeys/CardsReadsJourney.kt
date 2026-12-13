package com.getinfinitary.app.journeys

import androidx.compose.ui.test.hasTestTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.getinfinitary.testhome.TestHome
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A card reading the computer's record while it is open (the iPhone's `testCardLiveReads`; INF-5531, the captain: "plan
 * how we allow the same access for cards. we should not invent a new interface, but through the same interface first
 * mate, settings and custom panels already all use", and "Only while the card is open. Past cards keep what the author
 * wrote, but a closed card stops updating."). Data: the home's `live-card`, a crewmate's card declaring the board and the
 * record's tasks view whose script draws the record's task count, the board, a read and a view it did not declare. The
 * `cards-reads` part of the Android check (scripts/android-test-plan.ts).
 */
@RunWith(AndroidJUnit4::class)
class CardsReadsJourney : CardJourney() {
    /**
     * Completion: the card draws the record's count and a live board, refuses the read and the view it did not declare, and
     * redraws when a task is added; ended by its crewmate, it hears why its count stopped and keeps the count it drew while
     * the record grows; put away and brought back as a past card it shows its author's words with no live value. It fails
     * when a read answers undeclared, the count does not follow the record, an ended card keeps counting or a past card
     * reads.
     */
    @Test fun testCardLiveReads() {
        val fixture = JSONObject(TestHome.post("live-card"))
        val first = fixture.getInt("count")
        waitFor("the live card") { exists(hasTestTag("card-title")) }
        for (line in listOf("count: $first", "board: live", "undeclared: read_not_declared", "view: sql_view_not_declared", "stopped: open")) {
            waitInView(line, "the card's line \"$line\"")
        }

        // A task added on the computer redraws the count without the card opened again.
        val added = JSONObject(TestHome.post("live-card-add-task")).getInt("count")
        assertEquals("The home added one task", first + 1, added)
        waitInView("count: $added", "the count to follow the record")

        // Ended by its crewmate while shown, the card hears why and keeps what it drew.
        TestHome.post("live-card-end")
        waitInView("stopped: read_not_declared", "the card to hear why its count stopped")
        val later = JSONObject(TestHome.post("live-card-add-task")).getInt("count")
        assertEquals("The home added one more task", added + 1, later)
        compose.waitForIdle()
        assertFalse("An ended card stops updating", inView("count: $later"))
        assert(inView("count: $added")) { "The ended card keeps the count it drew" }

        // Put away and brought back as a past card, it reads nothing live.
        TestHome.post("live-card-past")
        waitFor("the past card") { exists(hasTestTag("past-ending")) }
        waitInView("stopped: read_not_declared", "the past card's read to be refused")
        waitInView("count: waiting", "the past card's words as written")
        assertFalse("A past card reads nothing live", inView("count: $later"))
    }
}
