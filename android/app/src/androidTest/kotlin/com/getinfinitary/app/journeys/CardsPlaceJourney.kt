package com.getinfinitary.app.journeys

import android.view.KeyEvent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.getinfinitary.testhome.TestHome
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The cards-place part (docs/android.md, "The parity ledger"; the iPhone's `testThreadKeepsItsPlace`). INF-3124, the
 * captain: "interacting with a thread on a card: currently, it auto scroll down to the latest message update at the
 * bottom. That disrupts my flow", with the jump down whenever they read above. INF-1919: the thread is on the card's back.
 * Data: a first mate card whose fourteen-message thread is longer than its back, then two new first mate lines.
 * Completion: the latest line turns the card to its back; the back opens at its foot with no jump down; scrolled to its
 * start it shows a plain arrow; two new lines leave the first message where it was and count "↓ 2 NEW"; the jump goes to the
 * first of them; at its foot a reply and the answer stay in view with no jump down; and a line that lands while the face
 * shows lights the latest line and never turns the card; Ctrl+\ turns the card over and back.
 */
@RunWith(AndroidJUnit4::class)
class CardsPlaceJourney : CardJourney() {
    @Test
    fun testThreadKeepsItsPlace() {
        val fixture = JSONObject(TestHome.post("place-card"))
        val title = fixture.getString("title")
        val first = fixture.getString("first")
        val count = fixture.getInt("count")
        waitFor("the card") { exists(hasTestTag("card-title") and hasText(title)) }
        waitFor("the latest line") { exists(hasTestTag("thread-cue")) }
        // The iPhone's Command-backslash is Ctrl+\ here: it turns the card to its back and again to its face. It is pressed
        // first, while the workspace holds the keyboard's focus, which a field that later leaves the screen would take with it.
        key(KeyEvent.KEYCODE_BACKSLASH, KeyEvent.META_CTRL_ON)
        waitFor("the back after Ctrl+\\") { exists(hasTestTag("thread-count")) }
        key(KeyEvent.KEYCODE_BACKSLASH, KeyEvent.META_CTRL_ON)
        waitFor("the face after Ctrl+\\ again") { exists(hasTestTag("card-title")) && !exists(hasTestTag("thread-count")) }
        compose.onNodeWithTag("thread-cue").performClick()
        waitFor("the card's back") { exists(hasTestTag("thread-count")) }
        assertFalse("The thread opened above its foot", exists(hasTestTag("thread-jump")))
        // Scrolled to its start the thread shows a plain arrow, and its first message is in reach.
        // Every message is in the tree while the thread scrolls, so the swipes go on until the first one is on screen.
        val firstShown = { runCatching { compose.onNodeWithText(first).assertIsDisplayed() }.isSuccess }
        repeat(8) { if (!firstShown()) compose.onNodeWithTag("card-thread").performTouchInput { swipeDown() } }
        waitFor("the thread's first message on screen") { firstShown() }
        waitFor("the plain jump down") { exists(hasTestTag("thread-jump") and hasText("↓")) }
        val before = compose.onNodeWithText(first).getUnclippedBoundsInRoot().top

        val more = JSONObject(TestHome.post("place-card-more"))
        val added = more.getString("added")
        waitFor("the thread's new count") { exists(hasTestTag("thread-count") and hasText("THREAD · ${count + 2}")) }
        waitFor("the jump's count") { exists(hasTestTag("thread-jump") and hasText("↓ 2 NEW")) }
        assertEquals("A new line moved the thread", before.value, compose.onNodeWithText(first).getUnclippedBoundsInRoot().top.value, 1f)

        compose.onNodeWithTag("thread-jump").performClick()
        waitFor("the first new line in view") { exists(hasText(added)) && runCatching { compose.onNodeWithText(added).assertIsDisplayed() }.isSuccess }

        // At its foot the thread follows: a reply and the answer are in view and no jump down shows.
        val answer = fixture.getString("replyAnswer")
        val words = "Exchange 1: go ahead with Thursday."
        // The back's reply field sits at its foot under the thread, always in view.
        compose.onNodeWithTag("card-reply").performTextInput(words)
        compose.onNodeWithTag("card-send").performClick()
        // The message box's last turn shows the same words under the card, so each line is read inside the thread.
        val inThread = { line: String -> hasText(line) and hasAnyAncestor(hasTestTag("card-thread")) }
        val shown = { line: String -> runCatching { compose.onNode(inThread(line)).assertIsDisplayed() }.isSuccess }
        waitFor("the reply in view") { shown(words) }
        waitFor("the answer in the thread") { exists(inThread(answer)) }
        waitFor("the answer in view") { shown(answer) }
        assertFalse("The answer was counted, not shown", exists(hasTestTag("thread-jump")))

        // Back on the face, a line that lands lights the latest line and never turns the card.
        compose.onNodeWithTag("thread-return").performClick()
        waitFor("the card's face") { exists(hasTestTag("card-title")) && !exists(hasTestTag("thread-count")) }
        TestHome.post("place-card-more")
        waitFor("the latest line to count the new lines") { exists(hasTestTag("thread-cue") and hasStateDescription("2 new")) }
        assertTrue("A line that landed turned the card", exists(hasTestTag("card-title")) && !exists(hasTestTag("thread-count")))
    }
}
