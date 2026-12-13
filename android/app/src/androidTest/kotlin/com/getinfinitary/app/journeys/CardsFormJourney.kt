package com.getinfinitary.app.journeys

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.getinfinitary.testhome.TestHome
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A card's form on the phone (the iPhone's `testCardForm`): the body's boundary, its stall and Retry, a required pick, the
 * answers leaving together and the answered card kept as a past card. Data: the home's `cards-fixture` choice card, whose
 * body holds the harbour question, a note, a marker button and the buttons that stall it. The `cards-form` part of the
 * Android check (scripts/android-test-plan.ts).
 */
@RunWith(AndroidJUnit4::class)
class CardsFormJourney : CardJourney() {
    /**
     * Completion: the body draws inside its boundary and a button that tries to leave the card or reach the computer's
     * loopback sends nothing; a stalled body says so and Retry draws it again; a choice before the required pick is refused
     * in words; the pick and the marker leave in the one answer the computer keeps, and the answered card shows as a past
     * card whose choices no longer answer. It fails when the body leaks, a stall has no way back, a refused choice sends or
     * the answer loses a pick.
     */
    @Test fun testCardForm() {
        val fixture = JSONObject(TestHome.post("cards-fixture"))
        val choice = fixture.getString("choice")
        showCard(choice)
        waitInView(BOUNDARY, "the body's boundary")
        waitInView("Day chart", "the card's chart")
        assertEquals("The body reached nothing it should not", 0, JSONObject(TestHome.get("card-state")).getInt("leaks"))
        scrollToBody("Try to leave the card")
        tapBody("Try to leave the card")
        // The page navigated its own frame away, which the app refuses by answering the address with nothing, so nothing
        // reaches the computer; the frame is left empty and the card offers Retry, as for a stalled body.
        waitFor("the body's Retry after it tried to leave", STALL_MS) { exists(hasTestTag("retry-card")) }
        assertEquals("A body that tried to leave reached nothing", 0, JSONObject(TestHome.get("card-state")).getInt("leaks"))
        compose.onNodeWithTag("retry-card").performClick()
        scrollToBody(BOUNDARY)

        // A stalled body says so and Retry draws it again.
        scrollToBody("Stall the card")
        tapBody("Stall the card")
        waitFor("the body's Retry", STALL_MS) { exists(hasTestTag("retry-card")) }
        compose.onNodeWithTag("retry-card").performClick()
        scrollToBody(BOUNDARY)

        // The footer's choice is refused while the required pick is missing, and sends nothing.
        compose.onNodeWithTag("card-action-choose").performScrollTo().performClick()
        waitFor("the refusal of an unanswered question") { noticeSays("Answer each required question first.") }
        assertNull("A refused choice sent nothing", JSONObject(TestHome.get("card-state")).optJSONObject("choice"))

        // The pick and the marker leave in the one answer.
        scrollToBody("North Basin")
        tapBody("North Basin")
        scrollToBody("Move the marker")
        tapBody("Move the marker")
        waitInView("Marker inside the harbour", "the marker moved")
        compose.onNodeWithTag("card-action-choose").performScrollTo().performClick()
        waitFor("the answered card to leave Home") { !exists(hasTestTag("card-title") and hasText(choice)) }
        val past = JSONObject(TestHome.get("card-state")).getJSONObject("choice")
        val answers = past.getJSONArray("answers")
        val harbour = List(answers.length()) { answers.getJSONObject(it) }.first { it.getString("name") == "harbour" }
        assertEquals("The pick left in the answer", "north", harbour.getJSONArray("values").getString(0))
        assertEquals("The footer's choice ended the card", "choose", past.getJSONObject("ending").getString("actionId"))

        // Opened from its notice, the answered card shows as a past card whose choices no longer answer.
        TestHome.post("show-past")
        waitFor("the past card") { exists(hasTestTag("past-ending")) }
        assertTrue("A past card's choice is disabled", exists(hasTestTag("card-action-choose") and isNotEnabled()))
    }

    private companion object {
        const val BOUNDARY = "effect refused · network refused · parent refused · native refused"
        const val STALL_MS = 60_000L
    }
}
