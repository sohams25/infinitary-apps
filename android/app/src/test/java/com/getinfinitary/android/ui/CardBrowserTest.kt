package com.getinfinitary.android.ui

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.getinfinitary.android.R
import com.getinfinitary.android.net.SampleHome
import com.getinfinitary.android.net.Session
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File

/**
 * Home wires a card body's draft, task keys and browser strip as the iPhone does (the goal of this change, measured against
 * `PhoneBrowserStrip` in ios/Infinitary/InfinitaryApp/PhoneCardParts.swift and `messageContext.draft` and `openTask` in
 * MessageComposer.swift and PhoneTasks.swift). The task rows are the desktop's recorded readings the iPhone's tests replay.
 */
@RunWith(RobolectricTestRunner::class)
class CardBrowserTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** The recorded board row whose browser the captain holds, as the computer sent it (`PhoneTaskRecord.generated.json`). */
    private fun heldRow(): JSONObject {
        // Gradle runs the app's tests from android/app; the iPhone's recorded readings are at the repository's root.
        val recorded = JSONObject(File("../../ios/Infinitary/InfinitaryKit/Tests/InfinitaryKitTests/Fixtures/PhoneTaskRecord.generated.json").readText())
        val cases = recorded.getJSONArray("cases")
        return (0 until cases.length()).map { cases.getJSONObject(it) }.first { it.getString("name") == "its browser in your hands" }.getJSONObject("row")
    }

    /** The task's record as `inf:tasks:detail` sends it: the row, its browser naming the run and place it was opened in. */
    private fun detail(browser: (JSONObject) -> Unit = {}): JSONObject {
        val row = heldRow()
        row.getJSONObject("browser").put("session", "b-6c1d").put("generation", 2).also(browser)
        return row
    }

    /** The card's attachment as the computer wrote it at emit, for the browser the task had open then. */
    private fun attachment(row: JSONObject = heldRow()) = JSONObject()
        .put("kind", "browser").put("label", "View booking").put("taskId", row.getString("id")).put("session", "b-6c1d").put("generation", 2)

    @Test
    fun aCardsBrowserStripNamesThePagesSiteAndWhoHoldsIt() {
        assertEquals(BrowserLine("localhost:5173", R.string.taskBrowserDriverCaptain), browserLineOf(attachment(), detail()))
        assertEquals(BrowserLine("localhost:5173", R.string.taskBrowserDriverWaiting), browserLineOf(attachment(), detail { it.put("control", "waiting") }))
    }

    @Test
    fun aBrowserThatRestartedOrWasReplacedIsNoLongerTheCards() {
        val stale = BrowserLine(null, R.string.taskBrowserStaleAttachment)
        assertEquals("restarted", stale, browserLineOf(attachment(), detail { it.put("session", "b-90aa") }))
        assertEquals("replaced", stale, browserLineOf(attachment(), detail { it.put("generation", 3) }))
        assertEquals("no browser now", stale, browserLineOf(attachment(), detail().apply { remove("browser") }))
    }

    @Test
    fun withNobodyHoldingIt_theCrewmateDrivesWhileItsTurnRuns() {
        fun line(change: (JSONObject) -> Unit) = browserLineOf(attachment(), detail { it.remove("control") }.also(change))?.words
        assertEquals(R.string.taskBrowserDriverCrewmate, line { it.put("workPosture", JSONObject().put("state", "active").put("reason", "turn")) })
        assertEquals(R.string.taskBrowserDriverNobody, line { it.put("workPosture", JSONObject().put("state", "active").put("reason", "card")) })
        // A computer from before the work posture says the turn by the task's activity.
        assertEquals(R.string.taskBrowserDriverCrewmate, line { it.remove("workPosture"); it.put("activity", "running") })
        assertEquals(R.string.taskBrowserDriverNobody, line { it.remove("workPosture"); it.put("activity", "idle") })
    }

    @Test
    fun aStoppedBrowserSaysWhyItStopped() {
        fun stopped(change: (JSONObject) -> Unit) = browserLineOf(attachment(), detail {
            it.put("state", "stopped").put("stopped", "idle").remove("control")
            change(it)
        })
        assertEquals(BrowserLine("localhost:5173", R.string.taskBrowserStoppedIdle), stopped {})
        assertEquals(BrowserLine("localhost:5173", R.string.taskBrowserStoppedQuit), stopped { it.put("quit", true) })
    }

    @Test
    fun aPageFromTheProjectKeepsItsButtonAndSaysNothing() {
        val page = JSONObject().put("kind", "page").put("label", "Try it").put("taskId", heldRow().getString("id")).put("path", "index.html")
        assertNull(browserLineOf(page, detail()))
    }

    /** The iPhone's `aCardsBrowserStripReadsTheRecordAgainAsTheCaptainTakesItsPage`: the take moves only `updatedAt`. */
    @Test
    fun theStripReadsTheRecordAgainAsTheCaptainTakesItsPage() {
        val row = heldRow()
        val paused = JSONObject(row.toString()).put("browser", JSONObject().put("state", "open").put("site", "localhost:5173").put("control", "waiting"))
        val taken = JSONObject(row.toString()).put("updatedAt", row.getDouble("updatedAt") + 60_000)
        assertEquals("the take leaves the crewmate's turn as it was", paused.getString("activity"), taken.getString("activity"))
        assertNotEquals("the take reads the strip again", browserLineRead(paused), browserLineRead(taken))
        val answering = JSONObject(taken.toString()).put("activity", "running")
        assertNotEquals(browserLineRead(taken), browserLineRead(answering))
        assertEquals(browserLineRead(taken), browserLineRead(JSONObject(row.toString()).put("updatedAt", row.getDouble("updatedAt") + 60_000)))
    }

    @Test
    fun aCardsDraftStartsTheMessageBoxBeforeWhatIsTyped() {
        assertEquals("Plan the spring beds", draftInto("", "Plan the spring beds"))
        assertEquals("Plan the spring beds with the new compost", draftInto("with the new compost", "Plan the spring beds"))
    }

    @Test
    fun aPressedTaskKeyOpensTheTaskItNamesOnTheBoard() {
        val session = Session(context, SampleHome.mac(context), SampleHome(context)) {}
        session.start(); shadowOf(Looper.getMainLooper()).idle()
        assertEquals("sample-3", taskIdOfKey(session.tasks, "GDN-3"))
        assertNull(taskIdOfKey(session.tasks, "GDN-9"))
    }
}
