package com.getinfinitary.app.journeys

import android.view.KeyEvent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyDescendant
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

/**
 * A crewmate's merge card on the phone (the iPhone's `testMergeCard`; INF-1524, "ios app's cards don't have minimize
 * button. also the merge card doesn't have the radar chart."). Data: cards a disposable test home raised and the phone
 * joined. The `cards-merge` part of the Android check (scripts/android-test-plan.ts).
 */
@RunWith(AndroidJUnit4::class)
class CardsMergeJourney : CardJourney() {
    /**
     * A crewmate's merge card (INF-1524): the head names its kind, task key, place, model, risk and revision; the body's
     * fact strip stays with the choices; the captain's own steps come before the crew's after the merge; the risk dots open
     * each dimension's words; Ctrl+Shift+M puts the card aside on the computer. Data: the home's `merge-card`. It fails
     * when a head part is missing, a step comes out of order or the card stays after the key.
     */
    @Test fun testMergeCardHead() {
        val fixture = JSONObject(TestHome.post("merge-card"))
        val title = fixture.getString("title")
        waitFor("the merge card") { exists(hasTestTag("card-title") and hasText(title)) }
        compose.onNodeWithTag("card-task-key", useUnmergedTree = true).assertTextContains(fixture.getString("key"))
        for (part in listOf("card-kind", "card-model", "card-place", "card-revised", "card-risk", "card-aside")) {
            assertTrue("The head draws $part", exists(hasTestTag(part)))
        }
        waitFor("the host's fact strip") { exists(hasTestTag("card-facts")) }
        waitFor("the captain's steps") { exists(hasText(fixture.getString("requiredLead"))) }
        val required = compose.onNode(hasText(fixture.getString("requiredLead")), useUnmergedTree = true).performScrollTo().fetchSemanticsNode().positionInRoot.y
        val crew = compose.onNode(hasText(fixture.getString("crewLead")), useUnmergedTree = true).performScrollTo().fetchSemanticsNode().positionInRoot.y
        assertTrue("The captain's steps come before the crew's", required < crew)

        compose.onNodeWithTag("card-risk", useUnmergedTree = true).performScrollTo().performClick()
        waitFor("the risk sheet") { exists(hasTestTag("risk-blast")) }
        compose.onNode(hasTestTag("risk-blast") and hasAnyDescendant(hasText(fixture.getString("blast"), substring = true)), useUnmergedTree = true).assertExists()
        key(KeyEvent.KEYCODE_ESCAPE)
        waitFor("the risk sheet to close") { !exists(hasTestTag("risk-blast")) }

        key(KeyEvent.KEYCODE_M, KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON)
        waitFor("the card to be put aside") { !exists(hasTestTag("card-title") and hasText(title)) }
        val state = JSONObject(TestHome.get("card-state"))
        assertEquals("Put aside minimizes the card on the computer", true, state.getJSONObject("mergeCard").optBoolean("minimized"))
    }
}
