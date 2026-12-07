package com.getinfinitary.android.tasks

import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The phone's task record follows the Mac's. Replays PhoneTaskRecord.generated.json, the desktop record's own reading of
 * one task in each state it draws (`recordBarOf`, `recordPillToneOf`, the status reason and `recordStartOf`, `taskTabsOf`,
 * `recordAttentionOf`, `recordClosedLineOf`, the fold under the goal, Drop task's question and `crewStateOf`) recorded by
 * scripts/generate-phone-scene.ts, with the assertions of the iPhone's PhoneRecordRulesTests.swift.
 */
@RunWith(RobolectricTestRunner::class)
class TaskRecordRulesTest {
    private val words = ApplicationProvider.getApplicationContext<android.content.Context>().words
    private val recorded = fixture("PhoneTaskRecord.generated.json")
    private val cases = recorded.getJSONArray("cases").objectList()

    // PhoneRecordRulesTests.theRecordReadsAsTheMacsRecord.
    @Test
    fun theRecordReadsAsTheMacsRecord() {
        val now = recorded.getDouble("now")
        assertTrue(cases.size > 30)
        val replay = Replay()
        for (reading in cases) {
            val name = reading.getString("name")
            val task = BoardTask.of(reading.getJSONObject("row"))
            val bar = TaskRecordRules.bar(words, task)
            val wantBar = reading.obj("bar")
            replay.expect("$name: the bar's end", wantBar?.text("end"), bar?.end?.op)
            replay.expect("$name: the bar's next step", wantBar?.text("next"), bar?.next?.id)
            replay.expect("$name: whether the next step waits", wantBar?.flag("blocked"), bar?.blocked)
            replay.expect("$name: the pill's tone", reading.text("pillTone"), TaskRecordRules.pillTone(words, task))
            val status = TaskRecordRules.status(words, task, now)
            val wantStatus = reading.getJSONObject("status")
            replay.expect("$name: the pill", wantStatus.text("mark") to wantStatus.text("word"), status.mark to status.word)
            replay.expect("$name: the reason beside the pill", wantStatus.text("reason"), status.reason)
            replay.expect("$name: why the start could not begin, in the bar", reading.text("notice"), TaskRecordRules.startNotice(words, task))
            val tabs = TaskRecordRules.tabs(task)
            val wantTabs = reading.getJSONArray("tabs").objectList()
            replay.expect("$name: the tabs", wantTabs.map { it.text("kind") }, tabs.map { it.id })
            replay.expect("$name: the tabs' words", wantTabs.map { it.text("label") }, tabs.map { it.label(words) })
            for ((tab, want) in tabs.zip(wantTabs)) {
                val count = want.num("count")?.toInt() ?: continue
                if (tab is TaskRecordRules.Tab.Cards) replay.expect("$name: the Cards tab's count", count, tab.count)
            }
            replay.expect("$name: the crewmate's state", reading.text("crew"), TaskRecordRules.crewState(task, reading.obj("live")?.num("since")).id)
            val attention = TaskRecordRules.attention(words, task, now)
            val wantAttention = reading.obj("attention")
            replay.expect("$name: what needs attention", wantAttention?.text("title"), attention?.title)
            replay.expect("$name: its guidance", wantAttention?.text("guidance"), attention?.guidance)
            replay.expect("$name: where it sits and its tone", wantAttention?.let { it.flag("urgent") to it.flag("danger") }, attention?.let { it.urgent to it.danger })
            replay.expect("$name: how it closed", reading.text("closed"), TaskRecordRules.closedLine(words, task)?.words(words, now))
            replay.expect("$name: the fold under the goal", reading.text("fold"), TaskRecordRules.wordsFoldName(words, task))
            replay.expect("$name: the captain's later messages", reading.getJSONArray("asks").textList(), TaskRecordRules.asks(task).map { it.id })
            val end = bar?.end
            val drop = reading.obj("drop")
            if (end != null && end != TaskRecordRules.End.DismissQuestion) {
                val refusal = TaskRecordRules.dropRefusal(words, task, end)
                replay.expect("$name: why it cannot be dropped", drop?.text("refusal"), refusal)
                replay.expect("$name: Drop task's question", drop?.text("question"), if (refusal == null) TaskRecordRules.dropQuestion(words, task, end) else null)
            } else {
                replay.expect("$name: no Drop task", null, drop)
            }
        }
        replay.done()
    }

    // PhoneRecordRulesTests.aCardsBrowserStripReadsTheRecordAgainAsTheCaptainTakesItsPage (INF-4578 piece 2): a request card
    // stays up while the captain holds its page on the computer, so its strip reads who is driving again when the computer
    // notes the take, though the crewmate's turn has not moved.
    @Test
    fun aCardsBrowserStripReadsTheRecordAgainAsTheCaptainTakesItsPage() {
        val row = cases.first { it.getString("name") == "its browser in your hands" }.getJSONObject("row")
        fun task(patch: JSONObject): BoardTask {
            val merged = JSONObject(row.toString())
            for (key in patch.keys()) merged.put(key, patch.get(key))
            return BoardTask.of(merged)
        }
        val updated = row.getDouble("updatedAt")
        // Before the take: the crewmate idle, paused for the captain; the computer's note moves only `updatedAt`.
        val paused = task(JSONObject().put("browser", JSONObject().put("state", "open").put("site", "localhost:5173").put("control", "waiting")))
        val taken = task(JSONObject().put("updatedAt", updated + 60_000))
        assertEquals("the take leaves the crewmate's turn as it was", paused.activity, taken.activity)
        assertNotEquals("the take reads the strip again", TaskRecordRules.browserLineRead(paused), TaskRecordRules.browserLineRead(taken))
        // The crewmate answering a reply typed beside the page moves its turn, which reads it again too.
        val answering = task(JSONObject().put("updatedAt", updated + 60_000).put("activity", "running"))
        assertNotEquals(TaskRecordRules.browserLineRead(taken), TaskRecordRules.browserLineRead(answering))
        assertEquals(TaskRecordRules.browserLineRead(taken), TaskRecordRules.browserLineRead(task(JSONObject().put("updatedAt", updated + 60_000))))
    }

    // The iPhone's PhoneRecord.projectFact (the Mac's `projectFact`), which the record's Project row first read as the
    // project's name alone: the repository joins the name only when the project has several, and stands alone when the
    // board names no project.
    @Test
    fun theProjectFactNamesTheRepositoryOnlyWhereItTellsThemApart() {
        fun task(repo: String?) = BoardTask.of(JSONObject().put("id", "t-1").put("key", "INF-31").put("projectId", "proj-harbour")
            .put("kind", "work").put("title", "Chart the sandbar").put("status", "open").put("createdAt", 1_793_000_000_000)
            .apply { if (repo != null) put("repo", JSONObject().put("name", repo)) })
        fun project(vararg repos: String) = Board.of(JSONObject().put("tasks", JSONArray()).put("projects", JSONArray().put(JSONObject()
            .put("id", "proj-harbour").put("name", "Harbour").put("repos", JSONArray(repos.map { JSONObject().put("name", it) })))))
            .projects.single()
        assertEquals("Harbour · site", TaskRecordRules.projectFact(words, task("site"), project("app", "site")))
        assertEquals("Harbour", TaskRecordRules.projectFact(words, task("app"), project("app")))
        assertEquals("Harbour", TaskRecordRules.projectFact(words, task(null), project("app", "site")))
        assertEquals("site", TaskRecordRules.projectFact(words, task("site"), null))
    }
}
