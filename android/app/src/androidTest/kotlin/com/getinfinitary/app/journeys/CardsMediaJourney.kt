package com.getinfinitary.app.journeys

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.getinfinitary.testhome.TestHome
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

/**
 * A card's pictures, diagram, proof log, recording, sound clip and body choice (the iPhone's `testCardMediaAndBody`; INF-2125
 * direction C). Data: the home's `cards-fixture` conversation card, whose body holds a picture, a diagram, a recording, a
 * sound clip and a log, each named by its words. The `cards-media` part of the Android check
 * (scripts/android-test-plan.ts).
 */
@RunWith(AndroidJUnit4::class)
class CardsMediaJourney : CardJourney() {
    /**
     * Completion: a tap on the picture opens its viewer and Done closes it; a tap on the diagram opens a viewer too; the log
     * button opens the proof log in its own sheet, drawn in blocks, which Done closes; the recording's button plays it to
     * its end; the sound clip plays only on its press, in the strip under the body, and Pause holds it; a choice made in the
     * body ends the card as the body's own choice. It fails when a viewer does not open or close, the log does not draw, a
     * clip plays before its press or does not pause, or the body's choice is credited to someone else.
     */
    @Test fun testCardMediaAndBody() {
        val fixture = JSONObject(TestHome.post("cards-fixture"))
        val chart = fixture.getString("conversation")
        showCard(chart)
        waitInView("The survey is ready for your reply.", "the card's first words")

        scrollToBody("Blue harbour survey")
        tapBody("Blue harbour survey")
        waitFor("the picture viewer") { exists(hasTestTag("card-picture-viewer")) }
        closeViewer("the picture viewer")

        scrollToBody("Harbour approach in three legs")
        tapBody("Harbour approach in three legs")
        waitFor("the diagram viewer") { exists(hasTestTag("card-picture-viewer")) }
        closeViewer("the diagram viewer")

        val log = fixture.getString("log")
        scrollToBody(log)
        tapBody(log)
        waitFor("the proof log's text") { exists(hasTestTag("card-log-text")) }
        waitFor("the log's first block") { exists(hasTestTag("card-log-block")) }
        compose.onNodeWithTag("viewer-done").performClick()
        waitFor("Done to close the log") { !exists(hasTestTag("card-log")) }

        assertTrue("Nothing plays before the press", !exists(hasTestTag("card-sound")))
        val listen = Pattern.compile("Listen, .*")
        scrollToBody("Listen, 20 seconds")
        assertTrue("The button says the clip's length", shown(listen) != null)
        shown(listen)!!.click()
        waitFor("the sound strip") { exists(hasTestTag("card-sound")) }
        waitFor("the clip to play") { exists(hasTestTag("card-sound-toggle") and hasContentDescription("Pause")) }
        compose.onNodeWithTag("card-sound-toggle").performScrollTo().performClick()
        waitFor("Pause to hold the clip") { exists(hasTestTag("card-sound-toggle") and hasContentDescription("Play")) }

        scrollToBody("Play the demo, 1 second")
        tapBody("Play the demo, 1 second")
        waitFor("the recording's sheet") { exists(hasTestTag("card-recording-sheet")) }
        waitFor("the recording to finish", RECORDING_MS) { exists(hasTestTag("recording-finished")) }
        compose.onNodeWithTag("viewer-done").performClick()
        waitFor("Done to close the recording") { !exists(hasTestTag("card-recording-sheet")) }

        scrollToBody("Choose from the body")
        tapBody("Choose from the body")
        waitFor("the card to leave Home") { !exists(hasTestTag("card-title") and hasText(chart)) }
        val ending = JSONObject(TestHome.get("card-state")).getJSONObject("conversation").getJSONObject("ending")
        assertEquals("The body's choice ended the card", "body", ending.getString("actionId"))
        assertEquals("A choice the body made is the body's, not the captain's", "frame", ending.getString("by"))
    }

    private fun closeViewer(what: String) {
        compose.onNodeWithTag("viewer-done").performClick()
        waitFor("Done to close $what") { !exists(hasTestTag("card-picture-viewer")) }
    }

    private fun hasContentDescription(words: String) =
        androidx.compose.ui.test.hasContentDescription(words)

    private companion object {
        const val RECORDING_MS = 40_000L
    }
}
