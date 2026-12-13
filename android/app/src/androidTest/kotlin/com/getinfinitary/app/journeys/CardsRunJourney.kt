package com.getinfinitary.app.journeys

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.getinfinitary.testhome.TestHome
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

/**
 * One card per automation run (docs/automation.md, "A run's card"; the iPhone's `testRunCard`): a rule's runs show one
 * card whose rows are the questions its tasks ask, and the phone draws it and sends its picks as the Mac does. Data: the
 * home's `run-card`, one rule's run card on the test home's real core with three rows, each asking whether to close an issue
 * as a duplicate, keep it open or ask its reporter, the crew's pick Close it; `run-card-leave` closes the first row's task
 * and `run-card-revise` revises the last row's own card. The `cards-run` part of the Android check
 * (scripts/android-test-plan.ts).
 */
@RunWith(AndroidJUnit4::class)
class CardsRunJourney : CardJourney() {
    /**
     * Completion: the phone draws every row's question; after each step the computer's draft holds exactly each row's own
     * pick; the second row's pick stays on it once the first row left; the last row's pick clears once its own card changed;
     * and Send my picks answers each remaining row with its pick, which its task keeps and its crewmate is told. It fails
     * when the phone loses a row, sends a pick on another row, keeps a pick made on words that changed or is refused.
     */
    @Test fun testRunCard() {
        val fixture = JSONObject(TestHome.post("run-card"))
        val title = fixture.getString("title")
        val questions = fixture.getJSONArray("questions").let { list -> List(list.length()) { list.getString(it) } }
        val keep = fixture.getString("keep")
        val ask = fixture.getString("ask")
        val revised = fixture.getString("revised")
        assertEquals(3, questions.size)
        waitFor("the run card") { exists(hasTestTag("card-title")) }
        for (question in questions) waitInView(question, "the row asking \"$question\"")
        TestHome.post("run-card-picks-501.crew_502.crew_503.crew")

        // Keep the second issue open and ask the third's reporter; the first row keeps the crew's pick.
        pick(keep, questions[1])
        pick(ask, questions[2])
        TestHome.post("run-card-picks-501.crew_502.keep_503.ask")

        TestHome.post("run-card-leave")
        waitFor("the first row to leave") { !inView(questions[0]) }
        TestHome.post("run-card-picks-502.keep_503.ask")

        TestHome.post("run-card-revise")
        waitInView(revised, "the last row's new words")
        TestHome.post("run-card-picks-502.keep_503.crew")

        waitFor("Send my picks to enable") { exists(hasTestTag("card-action-send") and isEnabled()) }
        compose.onNodeWithTag("card-action-send").performScrollTo().performClick()
        waitFor("Send my picks to answer the run card") { !exists(hasTestTag("card-title") and androidx.compose.ui.test.hasText(title)) }
        val rows = rowsBy(JSONObject(TestHome.post("run-card-sent")).getJSONArray("rows"))
        assertEquals("The row whose task closed was not answered", null, rows[501]?.optString("chosen")?.takeIf { it.isNotEmpty() })
        assertEquals("The second row kept its pick", "keep", rows[502]?.getString("chosen"))
        assertEquals("The second row's crewmate was told Keep it open alone", listOf("keep"), strings(rows[502]!!.getJSONArray("input")))
        assertEquals("The last row sent the crew's pick, not one made before its card changed", "close", rows[503]?.getString("chosen"))
        assertEquals("The last row's crewmate was told the crew's pick alone", listOf("close"), strings(rows[503]!!.getJSONArray("input")))
    }

    /** Taps the choice labelled `label` that follows `question` in the card, scrolling until both show. */
    private fun pick(label: String, question: String) {
        scrollToBody(question)
        val choice = Pattern.compile(Pattern.quote(label))
        val asking = Pattern.compile(Pattern.quote(question))
        repeat(MAX_SCROLLS) {
            val top = shown(asking)?.visibleBounds?.top
            val found = top?.let { above -> shownAll(choice).firstOrNull { it.visibleBounds.top > above } }
            if (found != null) { found.click(); compose.waitForIdle(); return }
            scrollCardDown()
        }
        throw AssertionError("No choice \"$label\" under \"$question\" came into view")
    }

    private fun rowsBy(list: JSONArray): Map<Int, JSONObject> = List(list.length()) { list.getJSONObject(it) }.associateBy { it.getInt("issue") }

    private fun strings(list: JSONArray): List<String> = List(list.length()) { list.getString(it) }
}
