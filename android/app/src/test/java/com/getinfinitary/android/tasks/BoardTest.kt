package com.getinfinitary.android.tasks

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * A card put aside on the computer is reached from the phone's Tasks, placed by the Mac's own rule (`presentTask` and
 * `presentBoard`, src/shared/taskWaiting.ts), and a task's row shows its latest available card in the Mac's `openTask`
 * order (src/renderer/src/plugins/point/openTask.ts). These are the iPhone's PhoneBoardTests.swift cases for
 * `presenting`, `groups`, `tasklessMinimized`, `minimized` and `opening`, with the same rows and cards.
 */
@RunWith(RobolectricTestRunner::class)
class BoardTest {
    private fun task(id: String, key: String, title: String, status: String, activity: String? = null): JSONObject = JSONObject()
        .put("id", id).put("key", key).put("projectId", "proj-harbour").put("parentId", JSONObject.NULL).put("kind", "work").put("title", title)
        .put("status", status).put("createdAt", 1_793_000_000_000).put("startPolicy", "when-ready").put("blockedBy", JSONArray())
        .put("waitingCardId", JSONObject.NULL).apply { if (activity != null) put("activity", activity) }

    private fun board(vararg tasks: JSONObject) = Board.of(JSONObject().put("seq", 41).put("tasks", JSONArray(tasks.toList()))
        .put("projects", JSONArray().put(JSONObject().put("id", "proj-harbour").put("name", "Harbour"))))

    private fun card(id: String, title: String, task: String?, minimized: Boolean) = BoardCard.of(JSONObject()
        .put("id", id).put("title", title).put("author", if (task == null) "firstmate" else "crewmate").put("body", "<p>$title.</p>")
        .put("actions", JSONArray()).apply { if (task != null) put("taskId", task); if (minimized) put("minimized", true) })

    // PhoneBoardTests.aCardPutAsideListsItsTaskUnderWaitingOnYou.
    @Test
    fun aCardPutAsideListsItsTaskUnderWaitingOnYou() {
        val raw = board(
            task("t-chart", "INF-12", "Chart the northern entrance", "active", "idle"),
            task("t-buoys", "INF-13", "Count the buoys", "open"),
        )
        val cards = listOf(card("c-chart", "The chart is ready", "t-chart", minimized = true))
        val shown = raw.presenting(cards)
        assertEquals(NowGroup.Working, raw.groups["t-chart"])
        assertEquals(NowGroup.Waiting, shown.groups["t-chart"])
        assertEquals(NowGroup.Queued, shown.groups["t-buoys"])
        assertTrue(shown.tasklessMinimized(cards).isEmpty())
        assertEquals(listOf("c-chart"), Board.minimized(shown.tasks.first(), cards).map { it.id })
    }

    // PhoneBoardTests.aWorkingAuthorKeepsItsTaskUnderWorking: while the author still works, putting its card aside does
    // not give the captain the turn, and its row still brings the card back.
    @Test
    fun aWorkingAuthorKeepsItsTaskUnderWorking() {
        val raw = board(task("t-chart", "INF-12", "Chart the northern entrance", "active", "running"))
        val cards = listOf(card("c-chart", "The chart is ready", "t-chart", minimized = true))
        val shown = raw.presenting(cards)
        assertEquals(NowGroup.Working, shown.groups["t-chart"])
        assertEquals(listOf("c-chart"), Board.minimized(shown.tasks.first(), cards).map { it.id })
    }

    // PhoneBoardTests.aCardWithNoTaskGetsItsOwnRowAndAShownCardNone.
    @Test
    fun aCardWithNoTaskGetsItsOwnRowAndAShownCardNone() {
        val raw = board()
        val cards = listOf(
            card("c-note", "Your phone is reading your Mac", null, minimized = true),
            card("c-open", "Keep the harbour note", null, minimized = false),
        )
        assertEquals(listOf("Your phone is reading your Mac"), raw.presenting(cards).tasklessMinimized(cards).map { it.title })
    }

    private fun row(id: String, kind: String = "work", status: String, waiting: String? = null, step: String? = null): BoardTask {
        val row = task(id, "INF-21", "Explain the harbour launch window", status, "idle").put("kind", kind)
        if (waiting != null) row.put("waitingCardId", waiting)
        if (step != null) row.put("requiredAction", JSONObject().put("state", step))
        return board(row).tasks.first()
    }

    private fun shown(id: String, task: String, at: Long, actions: Boolean = false, by: String = "crewmate", extra: JSONObject = JSONObject()): BoardCard {
        val value = JSONObject().put("id", id).put("title", id).put("author", by).put("taskId", task)
            .put("body", "<p>The harbour launch window opens at the morning tide.</p>").put("status", "ready").put("createdAt", at)
            .put("actions", if (actions) JSONArray().put(JSONObject().put("id", "merge").put("label", "Merge").put("default", true)) else JSONArray())
        if (by == "firstmate") { value.put("meta", "firstmate"); value.remove("taskId") }
        for (key in extra.keys()) value.put(key, extra.get(key))
        return BoardCard.of(value)
    }

    // PhoneBoardTests.aRowShowsItsNewestCardOnTheStackWhenNoDecisionWaits (INF-3588): a task's row shows its latest
    // available card, and opens the task only when no card is up.
    @Test
    fun aRowShowsItsNewestCardOnTheStackWhenNoDecisionWaits() {
        val task = row("t-harbour", status = "active")
        val cards = listOf(
            shown("c-plan", "t-harbour", 1_793_000_001_000),
            shown("c-answer", "t-harbour", 1_793_000_002_000),
            shown("c-ended", "t-harbour", 1_793_000_003_000, extra = JSONObject().put("ended", JSONObject().put("at", 1_793_000_003_500).put("line", "Merged"))),
            shown("c-writing", "t-harbour", 1_793_000_004_000, extra = JSONObject().put("status", "streaming")),
            shown("c-answering", "t-harbour", 1_793_000_005_000, extra = JSONObject().put("awaiting", "answer")),
            shown("c-other", "t-mast", 1_793_000_006_000),
        )
        assertEquals(RowOpening.Card("c-answer"), Board.opening(task, cards, canChange = true))
        // A card the captain replied under stays on the stack while its author answers, and shows as the newest.
        val replied = shown("c-replied", "t-harbour", 1_793_000_007_000, extra = JSONObject().put("awaiting", "answer").put("sentBackAt", 1_793_000_007_500))
        assertEquals(RowOpening.Card("c-replied"), Board.opening(task, cards + replied, canChange = true))
        assertEquals(RowOpening.Record, Board.opening(task, cards.drop(2), canChange = true))
    }

    // PhoneBoardTests.aRowShowsTheDecisionItWaitsOnBeforeANewerCard.
    @Test
    fun aRowShowsTheDecisionItWaitsOnBeforeANewerCard() {
        val task = row("t-harbour", status = "open", waiting = "c-merge", step = "ready")
        val cards = listOf(shown("c-merge", "t-harbour", 1_793_000_001_000, actions = true), shown("c-answer", "t-harbour", 1_793_000_002_000))
        assertEquals(RowOpening.Card("c-merge"), Board.opening(task, cards, canChange = true))
        assertEquals(RowOpening.Card("c-merge"), Board.opening(task, cards, canChange = false))
    }

    // PhoneBoardTests.aRowShowsTheCardsItBringsBackAndOutOfReachOpensTheRecord.
    @Test
    fun aRowShowsTheCardsItBringsBackAndOutOfReachOpensTheRecord() {
        val task = row("t-harbour", status = "open", waiting = "c-merge")
        val cards = listOf(
            shown("c-merge", "t-harbour", 1_793_000_001_000, actions = true, extra = JSONObject().put("minimized", true)),
            shown("c-answer", "t-harbour", 1_793_000_002_000, extra = JSONObject().put("minimized", true)),
        )
        val back = Board.minimized(task, cards).map { it.id }.toSet()
        assertEquals(setOf("c-merge", "c-answer"), back)
        assertEquals(RowOpening.Card("c-merge"), Board.opening(task, cards, back, canChange = true))
        // Out of reach, the phone brings nothing back, so nothing of the task is on the stack to show.
        assertEquals(RowOpening.Record, Board.opening(task, cards, canChange = false))
    }

    // PhoneBoardTests.aStepPutOffShowsItsCardAgainOnlyWhenThePhoneCanChange.
    @Test
    fun aStepPutOffShowsItsCardAgainOnlyWhenThePhoneCanChange() {
        val task = row("t-harbour", status = "open", step = "deferred")
        val cards = listOf(shown("c-answer", "t-harbour", 1_793_000_002_000))
        assertEquals(RowOpening.ShowCard, Board.opening(task, cards, canChange = true))
        assertEquals(RowOpening.Card("c-answer"), Board.opening(task, cards, canChange = false))
        assertEquals(RowOpening.Record, Board.opening(row("t-harbour", status = "open", step = "blocked"), emptyList(), canChange = true))
    }

    // PhoneBoardTests.aFirstMateQuestionOpensItsRecord: a first mate question's card names no task, so its row opens the
    // record, where Dismiss is.
    @Test
    fun aFirstMateQuestionOpensItsRecord() {
        val task = row("t-question", kind = "decision", status = "open", waiting = "harbour-review-day")
        val cards = listOf(shown("harbour-review-day", "t-question", 1_793_000_001_000, actions = true, by = "firstmate"))
        assertEquals(RowOpening.Record, Board.opening(task, cards, canChange = true))
    }
}
