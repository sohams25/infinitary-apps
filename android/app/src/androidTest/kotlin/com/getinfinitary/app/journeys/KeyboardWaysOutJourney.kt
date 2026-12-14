package com.getinfinitary.app.journeys

import com.getinfinitary.testhome.TestHome
import org.json.JSONObject
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The `keyboard-ways-out` part, the iPhone's `testKeyboardWaysOut`. INF-3106, the report: "replying to a card/thread,
 * the keyboard could not be closed", and INF-5448: while the reply holds words under the keyboard the choices draw
 * quiet and a tap on one only puts the keyboard away. Data: the first mate card with two choices and a thread, beside
 * the hero card so that the pager shows. Completion: with the keyboard up for the card's reply, each of a tap on a
 * choice, a pull down from the card's head and a tap on its head closes the keyboard, keeps the typed words and sends or
 * chooses nothing, and the pager and message box are back (INF-3468); the same pull closes it for the message box; and
 * the reply's words survive Android recreating the window. Platform and resources as `KeyboardPinnedJourney`.
 */
@RunWith(AndroidJUnit4::class)
class KeyboardWaysOutJourney : KeyboardJourney() {
    @Test
    fun testKeyboardWaysOut() {
        // The first mate card clears the stage, so the hero card comes second, and its page is composed beside the shown one.
        val title = JSONObject(TestHome.post("flip-card")).getString("title")
        TestHome.post("hero-card")
        waitFor("the first mate card") { exists(hasTestTag("card-title") and hasText(title)) }
        flip = face(title)
        val words = "Hold the four builds"

        focus("card-reply")
        node("card-reply").performTextInput(words)
        assertSteppedAside(true, "reply focused", pager = true)
        wayOut("a tap on a choice", words) { node("card-action-drain").performClick() }
        assertTrue("A choice sent while the keyboard was up: the card left", exists(hasTestTag("card-action-drain")))

        focus("card-reply")
        wayOut("a pull down from the head", words) { node("card-title").performTouchInput { swipeDown(startY = centerY, endY = centerY + 300f, durationMillis = 200) } }

        focus("card-reply")
        wayOut("a tap on the head", words) { node("card-title").performClick() }

        focus("message-input")
        node("message-input").performTextInput("Check the north buoy")
        keyboard(up = false, "a pull down for the message box") { node("card-scroll").performTouchInput { swipeDown(startY = top + 40f, endY = top + 400f, durationMillis = 200) } }
        assertEquals("The message box's words were lost", "Check the north buoy", textOf("message-input"))

        focus("card-reply")
        compose.activityRule.scenario.recreate()
        compose.waitForIdle()
        assertEquals("The reply's words did not survive the window being recreated", words, textOf("card-reply"))
    }

    override fun node(tag: String) =
        if (tag in cardParts) compose.onNode(hasTestTag(tag) and hasAnyAncestor(hasTestTag(flip)), useUnmergedTree = true) else super.node(tag)

    private lateinit var flip: String

    private val cardParts = setOf("card-reply", "card-title", "card-action-drain", "card-scroll")

    private fun wayOut(situation: String, words: String, close: () -> Unit) {
        keyboard(up = false, situation, close)
        assertEquals("$situation: the words were lost", words, textOf("card-reply"))
        assertSteppedAside(false, situation, pager = true)
    }

    private fun textOf(tag: String): String =
        node(tag).fetchSemanticsNode().config[SemanticsProperties.EditableText].text
}
