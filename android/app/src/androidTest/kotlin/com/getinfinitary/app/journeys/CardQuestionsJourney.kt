package com.getinfinitary.app.journeys

import android.view.KeyEvent
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiObject2
import com.getinfinitary.testhome.TestHome
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

/**
 * The answers stepper and the default count on a card (docs/keyboard.md, "Moving between a card's questions"; the
 * iPhone's `testCardQuestionSteps`, the captain's ask for "a quick way for people to jump between decisions"). Data: cards a
 * disposable test home raised and the phone joined. The `card-questions` part of the Android check
 * (scripts/android-test-plan.ts).
 */
@RunWith(AndroidJUnit4::class)
class CardQuestionsJourney : CardJourney() {
    /**
     * The question stepper (docs/keyboard.md, "Moving between a card's questions"). Data: the home's `question-card`, three
     * required questions each after a section of reading, so the last starts below the card's room. Completion: the footer
     * counts 3 to answer between a previous and a next arrow; the previous arrow from no question goes round to the last
     * question and brings it into view, the next arrow from there goes round to the first; once the first is answered a
     * press on the count brings the second; Ctrl+J goes on to the third, whose number key picks it, and Ctrl+Shift+J twice
     * goes back to the first. A card with a required question keeps its default choice muted. It fails when a step leaves
     * its question out of view or a key leaves its question behind.
     */
    @Test fun testCardQuestionSteps() {
        val fixture = JSONObject(TestHome.post("question-card"))
        val questions = fixture.getJSONArray("questions").let { list -> List(list.length()) { list.getString(it) } }
        waitFor("the card's count") { exists(hasTestTag("card-answers")) }
        waitFor("the count of three questions") { counts("3 to answer") }
        assertTrue(exists(hasTestTag("card-question-previous")) && exists(hasTestTag("card-question-next")))
        assertFalse("The last question already showed, so no step could prove it moved", inView(questions[2]))
        compose.onNodeWithTag("card-question-previous").performScrollTo().performClick()
        waitInView(questions[2], "the previous arrow from no question")
        compose.onNodeWithTag("card-question-next").performScrollTo().performClick()
        waitInView(questions[0], "the next arrow from the last question")
        // The option's label reads with its Recommended mark; the reading above it also starts with Tuesday.
        tapInView(TUESDAY, "the first question's recommended option")
        waitFor("one question answered") { counts("2 to answer") }
        compose.onNodeWithTag("card-answers").performScrollTo().performClick()
        waitInView(questions[1], "the count after the first question was answered")
        key(KeyEvent.KEYCODE_J, KeyEvent.META_CTRL_ON)
        waitInView(questions[2], "Ctrl+J from the second question")
        key(KeyEvent.KEYCODE_1)
        waitFor("the third question picked by its number key") { counts("1 to answer") }
        key(KeyEvent.KEYCODE_J, KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON)
        key(KeyEvent.KEYCODE_J, KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON)
        waitInView(questions[0], "Ctrl+Shift+J twice from the third question")

        // A required question waits: the default choice is drawn muted and a press says why instead of sending.
        compose.onNodeWithTag("card-action-book").performScrollTo().performClick()
        waitFor("the reason the press did not send") { exists(hasTestTag("change-notice") and hasText("Answer each required question first.")) }
        assertTrue("The card stays on its question", counts("1 to answer"))
    }

    /**
     * INF-4425's default marking: one required question and a select the captain may skip with Friday marked. Completion:
     * the count reads 1 to answer · 1 default, as on the Mac. The select's own Default: Friday line is the shared card
     * runtime's, which the body's accessibility tree does not name on Android, so the count is what this phone adds.
     */
    @Test fun testCardDefaultCount() {
        TestHome.post("default-card")
        waitFor("the count with a default") { counts("1 to answer · 1 default") }
    }

    private fun counts(words: String) = exists(hasTestTag("card-answers") and hasText(words, substring = true))

    /** Waits on Compose's clock for a body node with these words to show, then taps it. */
    private fun tapInView(words: Pattern, what: String) {
        var shown: UiObject2? = null
        waitFor("$what to show") {
            shown = device.findObjects(By.text(words)).firstOrNull { node ->
                val bounds = node.visibleBounds
                !bounds.isEmpty && bounds.top >= 0 && bounds.bottom <= device.displayHeight
            }
            shown != null
        }
        shown!!.click()
    }

    private companion object {
        val TUESDAY: Pattern = Pattern.compile("Tuesday( Recommended)?")
    }
}
