package com.getinfinitary.app.journeys

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import com.getinfinitary.testhome.TestHome
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.regex.Pattern

/**
 * The cards-drafts part (docs/android.md, "The parity ledger"; the iPhone's `testCardDrafts`). INF-5445 piece 2: the
 * phone reads and writes the same card drafts as every other screen, and the captain: "make sure the words are not
 * literally resending on every keystroke". Data: the test home's `draft-card`, a decision with two required questions,
 * whose `draft-elsewhere` changes the card's draft as a window on a Mac would. Completion: a pick on the phone reaches the
 * computer's draft; words typed key by key reach it in at most two changes; a note queued on the phone reaches it;
 * another screen's words show in the card's field and its comment on the note; a pick made out of reach reaches the draft
 * once the computer is back, beside the other screen's pick; and the captain's choice takes the draft away.
 */
@RunWith(AndroidJUnit4::class)
class CardsDraftsJourney : CardFieldJourney() {
    @Test
    fun testCardDrafts() {
        val fixture = JSONObject(TestHome.post("draft-card"))
        waitFor("the card") { exists(hasTestTag("card-title") and hasText(fixture.getString("title"))) }

        words("Tuesday").click()
        val picked = waitForDraft(JSONObject().put("answers", JSONObject().put("day", JSONArray().put("tuesday"))))
        val before = picked.getJSONObject("draft").getInt("revision")

        // Words typed key by key go once the captain pauses, never one change a key.
        val typed = "Book the launch for Tuesday"
        val reply = compose.onNodeWithTag("card-reply").performScrollTo()
        reply.performClick()
        for (key in typed) reply.performTextInput(key.toString())
        val typedIn = waitForDraft(JSONObject().put("words", typed))
        val changes = typedIn.getJSONArray("changes").let { all -> (0 until all.length()).map(all::getJSONObject) }.filter { it.has("words") }
        val after = typedIn.getJSONObject("draft").getInt("revision")
        assertTrue("${typed.length} keys sent ${changes.size} changes: $changes", changes.size in 1..2)
        assertEquals("Each change the phone sent moved the draft's revision once", changes.size, after - before)

        // Point at steps aside while the reply holds the keyboard with words in it, so the keyboard goes down first.
        if (!exists(hasTestTag("point-at"))) device.pressBack()
        waitFor("Point at back beside the field") { exists(hasTestTag("point-at")) }
        pointAt(fixture.getString("part"))
        queueNote()
        val noted = waitForDraft(JSONObject().put("notes", JSONArray().put("")))
        val note = noted.getJSONObject("draft").getJSONArray("notes").getJSONObject(0)

        // Another screen's words, pick and comment.
        val elsewhere = "Thursday suits the pilot better"
        val comment = "Ask the harbour office first"
        val launch = JSONObject().put("name", "boat").put("values", JSONArray().put("launch"))
            .put("labels", JSONArray().put("The survey launch")).put("changed", true)
        TestHome.post("draft-elsewhere", JSONObject().put("answers", JSONArray().put(launch)).put("words", elsewhere)
            .put("notes", JSONArray().put(note.put("comment", comment))).toString())
        waitFor("another screen's words in the card's field") { exists(hasTestTag("card-reply") and hasText(elsewhere)) }
        waitFor("another screen's comment on the note") { exists(hasText(comment)) }

        // A pick made out of reach waits for the computer, and goes beside the other screen's pick once it is back.
        TestHome.post("offline")
        waitFor("the phone to see the computer out of reach") { exists(hasTestTag("reach-line")) }
        words("Thursday").click()
        waitChecked("Thursday", "a pick made out of reach")
        val away = JSONObject(TestHome.get("draft-state")).getJSONObject("draft").getJSONArray("answers")
        val day = (0 until away.length()).map(away::getJSONObject).single { it.getString("name") == "day" }.getJSONArray("values")
        assertEquals("The computer heard a pick made out of its reach", "tuesday", day.getString(0))
        TestHome.post("online")
        waitForDraft(JSONObject().put("answers", JSONObject().put("day", JSONArray().put("thursday")).put("boat", JSONArray().put("launch"))))

        compose.onNodeWithTag("card-action-book").performScrollTo().performClick()
        waitFor("the card to leave") { !exists(hasTestTag("card-title") and hasText(fixture.getString("title"))) }
        waitForDraft(JSONObject().put("gone", true))
    }

    /**
     * Waits until the body shows the choice named `words` picked. The accessibility tree puts the checked state on the radio
     * button, which carries the label as its text, or on the label's own node or its parent, so each is read. A failed wait
     * leaves the tree and a picture beside the journey's other files, since only they say which node held the state.
     */
    private fun waitChecked(words: String, what: String) {
        val shown = Pattern.compile("\\s*${Pattern.quote(words)}\\s*")
        try {
            waitFor("$words picked after $what") {
                (device.findObjects(By.text(shown)) + device.findObjects(By.desc(shown))).any { node ->
                    node.isChecked || node.parent?.isChecked == true || node.children.any { it.isChecked }
                }
            }
        } catch (error: AssertionError) {
            val dir = instrumentation.targetContext.getExternalFilesDir(null)!!
            device.dumpWindowHierarchy(File(dir, "not-picked.xml"))
            device.takeScreenshot(File(dir, "not-picked.png"))
            throw error
        }
    }

    /** Waits until the computer's draft holds `want`, which the test home reads from its core's own events. */
    private fun waitForDraft(want: JSONObject): JSONObject = JSONObject(TestHome.post("draft-wait", want.toString()))
}
