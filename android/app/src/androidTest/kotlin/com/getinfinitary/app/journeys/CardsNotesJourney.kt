package com.getinfinitary.app.journeys

import android.view.KeyEvent
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.onAllNodesWithTag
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
 * The cards-notes part (docs/android.md, "The parity ledger"; the iPhone's `testCardNotes`). INF-3296, the captain:
 * "something closer to lavish-axi where a small popover shows when i annotate something. i can then either queue it
 * as-is, or add a comment along with it. then i can queue multiple things before a final send", and "after the "point
 * at" annotation selects an element, we should deactivate annotation". Data: the test home's `note-card`, a first mate
 * card whose body holds two paragraphs and a list, behind a card shown ahead of it. Completion: the row moves to the notes
 * card; Point at, then a press on the first paragraph, opens the note editor naming it, which queues one note with a
 * comment, and Point at is off once it picked; words long-pressed in the second paragraph open it again from the
 * selection's Annotate, and it queues as-is; the field counts two notes not sent; Ctrl+Enter in a third note's editor,
 * on the list's first item, queues it and sends with the reply field empty, giving the computer one captain line holding
 * the paragraph note with its comment, the text note with its words and the list item's note; and a press on a sent note
 * turns the card to its face with nothing reported stale.
 */
@RunWith(AndroidJUnit4::class)
class CardsNotesJourney : CardFieldJourney() {
    @Test
    fun testCardNotes() {
        val fixture = JSONObject(TestHome.post("note-card"))
        val title = fixture.getString("title")
        val part = fixture.getString("part")
        val words = fixture.getString("words")
        waitFor("the card shown first") { exists(hasTestTag("card-title") and hasText(fixture.getString("lead"))) }
        compose.onNodeWithTag("next-card").performClick()
        waitFor("the notes card") { exists(hasTestTag("card-title") and hasText(title)) }

        pointAt(part)
        assertTrue("The editor names another part", exists(hasTestTag("note-excerpt") and hasText("The release window", substring = true)))
        val said = "Say which check this waits for."
        compose.onNodeWithTag("note-comment").performTextInput(said)
        queueNote()
        waitFor("one note counted") { exists(hasTestTag("queued-notes-count") and hasText("1 note not sent")) }
        assertFalse("Point at stayed on after its pick", exists(hasTestTag("point-at") and isSelected()))

        annotate(words)
        queueNote()
        waitFor("two notes counted") { exists(hasTestTag("queued-notes-count") and hasText("2 notes not sent")) }
        assertEquals(2, compose.onAllNodesWithTag("queued-note", useUnmergedTree = true).fetchSemanticsNodes().size)

        // Ctrl+Enter in a third note's editor queues it and sends all three with the reply field empty, and on the card's
        // back the sent line names each note, as the computer's own line holds them.
        pointAt(LIST_ITEM)
        compose.onNodeWithTag("note-comment").performClick()
        key(KeyEvent.KEYCODE_ENTER, KeyEvent.META_CTRL_ON)
        waitFor("the three notes in the thread") { compose.onAllNodesWithTag("thread-note", useUnmergedTree = true).fetchSemanticsNodes().size == 3 }
        assertFalse("The sent notes still show as not sent", exists(hasTestTag("queued-notes-count")))
        val lines = JSONObject(TestHome.get("note-thread")).getJSONArray("messages")
        val captain = (lines.length() - 1 downTo 0).map(lines::getJSONObject).first { it.optString("who") == "captain" }
        val notes = captain.getJSONArray("notes").let { all -> (0 until all.length()).map(all::getJSONObject) }
        assertEquals("The reply did not carry the three notes: $notes", 3, notes.size)
        val whole = notes.single { it.optString("comment") == said }
        assertTrue("The commented note holds a range of words", !whole.has("span") || whole.isNull("span"))
        assertTrue("No note names the list item: $notes", notes.any { it.optString("excerpt").startsWith(LIST_ITEM.removeSuffix(".")) })
        val ranged = notes.single { it.has("span") && !it.isNull("span") }
        assertEquals(said, whole.getString("comment"))
        assertEquals("paragraph", whole.getString("kind"))
        assertEquals("", ranged.optString("comment"))
        val excerpt = ranged.getString("excerpt")
        assertTrue("The text note's words \"$excerpt\" are not in the paragraph", excerpt.isNotEmpty() && words.contains(excerpt))

        compose.onAllNodesWithTag("thread-note", useUnmergedTree = true)[0].performClick()
        waitFor("the card's face") { !exists(hasTestTag("thread-count")) }
        assertFalse("A sent note was reported stale", exists(hasTestTag("thread-note-status")))
        waitInView(part, "a press on its sent note")
    }

    private companion object {
        /** The note card's first list item, `note-card`'s body in tests/helpers/phoneHome.ts. */
        const val LIST_ITEM = "The notes for the release are ready."
    }
}
