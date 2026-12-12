package com.getinfinitary.app.journeys

import android.view.KeyEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The captain on the iPhone: "why the phone renders the other cards edges short? that's a bug". While Home's row is still,
 * the plain edges beside the shown card stand at its height (docs/android.md, "Home"), after a chevron turns the page, a
 * swipe, the paging keys and a pick from the count's menu, and the row goes round past the last card. Data: the sample's
 * three cards. Completion: after each move exactly one card shows, its neighbours' edges are as tall as it is, and the card
 * a move names is the one shown. The `cards-edges` part of the Android check (scripts/android-test-plan.ts), the iPhone's
 * `testCardRowEdges`.
 */
@RunWith(AndroidJUnit4::class)
class CardRowEdgesJourney : SampleHomeJourney() {
    @Test
    fun testCardRowEdges() {
        openSample()
        verifyEdges(photo, "the sample opened")

        compose.onNodeWithTag("next-card").performClick()
        verifyEdges(friday, "the next chevron")
        compose.onNodeWithTag("next-card").performClick()
        verifyEdges(swap, "the next chevron")
        // A chevron goes round past the last card, as the Mac's arrows do.
        compose.onNodeWithTag("next-card").performClick()
        verifyEdges(photo, "the next chevron past the last card")
        compose.onNodeWithTag("previous-card").performClick()
        verifyEdges(swap, "the previous chevron before the first card")

        // A swipe left brings the next card, which goes round to the first.
        compose.onNodeWithTag("card-row").performTouchInput {
            swipe(Offset(width * 0.8f, height * 0.5f), Offset(width * 0.1f, height * 0.5f), durationMillis = 300)
        }
        verifyEdges(photo, "a swipe left")

        // Ctrl+Shift+] and Meta+Shift+[ turn one page each.
        key(KeyEvent.KEYCODE_RIGHT_BRACKET, KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON)
        verifyEdges(friday, "Ctrl+Shift+]")
        key(KeyEvent.KEYCODE_LEFT_BRACKET, KeyEvent.META_META_ON or KeyEvent.META_SHIFT_ON)
        verifyEdges(photo, "Meta+Shift+[")

        // A pick from the count's menu shows the card with no slide.
        compose.onNodeWithTag("card-count").performClick()
        compose.onNodeWithTag("card-menu-sample-swap").performClick()
        verifyEdges(swap, "a pick from the menu")
    }

    /** The row has come to rest on `shown`, which is the only card drawn, and the edges beside it stand as tall as it does, within a pixel. */
    private fun verifyEdges(shown: String, after: String) {
        waitFor("the row to rest on $shown after $after") {
            exists(hasTestTag(shown)) && listOf(photo, friday, swap).filter { it != shown }.none { exists(hasTestTag(it)) }
        }
        compose.waitForIdle()
        val frame = compose.onNodeWithTag("card-shown-frame").fetchSemanticsNode().size.height
        val edges = compose.onAllNodes(hasTestTag("card-edge")).fetchSemanticsNodes()
        assertEquals("After $after the row shows an edge each side of $shown", 2, edges.size)
        for (edge in edges) assertEquals("After $after an edge beside $shown is ${edge.size.height} px tall; the card is $frame", frame, edge.size.height)
        assertEquals("After $after one title shows", 1, compose.onAllNodes(hasTestTag("card-title")).fetchSemanticsNodes().size)
    }
}
