package com.getinfinitary.app.journeys

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.getinfinitary.testhome.TestHome
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The cards-carried part (docs/android.md, "The parity ledger"; the iPhone's `testCardChoiceCarries`). INF-5608, the
 * captain: "right now, in a card thread, attachments and queued annotations cannot be sent along with an action button
 * click ... can we allow sending these queued stuff along with an action button click?", and INF-5487: a choice on the
 * phone dropped the photos and notes in its field. Data: the test home's `carried-card`, a first mate card with a
 * paragraph and two choices, a note queued on that paragraph with a comment, and a photo from the picker. Completion: the
 * footer names what goes with the choice in the Mac's words; one press on a choice takes the card away; the first mate's
 * turn reads the choice with the note's comment and the photo's attached line and carries the photo as an image; the
 * card's record keeps the note and the photo; and a computer whose welcome leaves `choice-attachments` out holds every
 * choice while a photo waits, with the Mac's words. The past card that shows what went is the cards-past part's.
 */
@RunWith(AndroidJUnit4::class)
class CardsCarriedJourney : CardFieldJourney() {
    @Test
    fun testCardChoiceCarries() {
        val fixture = JSONObject(TestHome.post("carried-card"))
        val title = fixture.getString("title")
        waitFor("the card") { exists(hasTestTag("card-title") and hasText(title)) }

        pointAt(fixture.getString("part"))
        val said = "Check the buoy against the survey first."
        compose.onNodeWithTag("note-comment").performTextInput(said)
        queueNote()
        addPhoto()
        waitFor("the line naming what goes with the choice") { exists(hasTestTag("carried-line") and hasText(fixture.getString("line"))) }
        assertFalse("The choices wait on a computer that takes what the field holds", exists(hasTestTag("carried-hold")))

        compose.onNodeWithTag("card-action-hold").performScrollTo().performClick()
        waitFor("the card to leave") { !exists(hasTestTag("card-title") and hasText(title)) }
        val heard = JSONObject(TestHome.post("carried-heard"))
        assertEquals("hold", heard.getString("chosen"))
        val turn = heard.optString("turn")
        assertTrue("The turn does not read the note's comment: $turn", turn.contains(said))
        assertTrue("The turn does not name the photo: $turn", turn.contains("[attached: 1 picture"))
        assertTrue("The photo did not ride the turn as an image", heard.getBoolean("turnImage"))
        val carried = heard.getJSONObject("carried")
        val notes = carried.getJSONArray("notes")
        assertEquals(1, notes.length())
        assertEquals(said, notes.getJSONObject(0).getString("comment"))
        assertEquals(1, carried.getJSONArray("pictures").length())

        // A computer without the change: a photo in the field holds the choices, with the Mac's words, so nothing is lost.
        TestHome.post("carried-older-home")
        val older = JSONObject(TestHome.post("carried-card", """{"id":"phone-carried-older"}"""))
        waitFor("the card on the older computer") { exists(hasTestTag("card-title") and hasText(title)) && !exists(hasTestTag("reach-line")) }
        addPhoto()
        waitFor("the line saying why the choices wait") { exists(hasTestTag("carried-hold") and hasText(older.getString("held"))) }
        assertFalse(exists(hasTestTag("carried-line")))
        compose.onNodeWithTag("card-action-hold").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("card-action-print").assertIsNotEnabled()
    }
}
