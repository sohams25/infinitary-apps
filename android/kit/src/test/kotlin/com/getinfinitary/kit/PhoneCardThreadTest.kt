package com.getinfinitary.kit

import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * INF-1919: a card's back shows its thread, the face's latest line counts the author's replies new since the back last
 * showed, and the thread folds a captain's settings onto one line as the Mac's thread does.
 */
class PhoneCardThreadTest {
    @Before fun words() = EnglishWords.use()

    private fun card(vararg fields: Pair<String, Any?>) = PhoneCard.read(json(mapOf(
        "id" to "c1", "title" to "Plan", "author" to "crewmate", "body" to "<p>x</p>", "actions" to emptyList<Any>(), "taskId" to "t1",
    ) + fields))

    private fun message(who: String, at: Int) = json(mapOf("who" to who, "text" to "line $at", "at" to at))

    @Test fun onlyTheAuthorsRepliesAfterTheReadCountAreNew() {
        val thread = listOf(message("crewmate", 1), message("captain", 2), message("crewmate", 3), message("captain", 4), message("firstmate", 5))
        assertEquals(1, PhoneCardThread.unread(thread, readCount = 3))
        assertEquals(0, PhoneCardThread.unread(thread, readCount = null))
    }

    @Test fun aLineTheAuthorEndedTheCardWithSitsWhereItEndedAmongTheMessages() {
        val ended = card("ended" to mapOf("line" to "Closed by the crew", "at" to 25))
        val thread = json(mapOf("messages" to listOf(message("crewmate", 10), message("captain", 30))))
        val shown = PhoneCardThread.messages(ended, thread)
        assertEquals(listOf("line 10", "Closed by the crew", "line 30"), shown.map { it["text"].text })
        assertEquals("host", shown[1]["who"].text)
    }

    @Test fun aPickedAnswerReadsWithItsLabelAndTheWordsWrittenIn() {
        val rows = PhoneCardThread.settingsRows(listOf(
            json(mapOf("name" to "Scope", "values" to listOf("small"), "labels" to listOf("Just this part"), "written" to "and tests")),
            json(mapOf("name" to "Rest", "values" to emptyList<String>())),
        ))
        assertEquals(listOf("Scope" to "Just this part, “and tests”", "Rest" to PhoneMessages.`phoneCardNoAnswer`()), rows)
    }

    @Test fun aStagedSettingOpensIntoOneRowPerLeafKeyedByItsPath() {
        val staged = """{"model":{"name":"opus","limit":5},"on":true}"""
        val rows = PhoneCardThread.settingsRows(listOf(json(mapOf("name" to "Settings", "json" to true, "values" to listOf(staged)))))
        assertEquals(listOf("model.limit" to "5", "model.name" to "opus", "on" to "true"), rows)
    }

    @Test fun aCrewmatesCardTakesRepliesOnlyWhileItsTaskIsKnown() {
        assertEquals(true, card().takesReplies)
        assertEquals(false, PhoneCard.read(json(mapOf("id" to "c2", "title" to "T", "author" to "crewmate", "body" to "", "actions" to emptyList<Any>()))).takesReplies)
        assertEquals(true, card().working(firstmateBusy = false, taskActivity = "running"))
        assertEquals(false, card().working(firstmateBusy = true, taskActivity = "idle"))
    }
}
