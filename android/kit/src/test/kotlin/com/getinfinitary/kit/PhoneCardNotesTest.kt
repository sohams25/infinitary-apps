package com.getinfinitary.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * INF-3296's phone piece: the queue keeps one note per part or range of words, as the Mac's `sameNote` does, and a reply
 * that carries notes reads in its thread, while it sends, as the computer's plain lines read.
 */
class PhoneCardNotesTest {
    @Before fun words() = EnglishWords.use()

    private fun note(key: String, start: Int, comment: String, span: Pair<Int, Int>? = null) = json(buildMap {
        put("kind", "paragraph"); put("key", key); put("start", start); put("excerpt", "The plan"); put("comment", comment)
        span?.let { put("span", mapOf("start" to it.first, "end" to it.second)) }
    })

    @Test fun aNoteOnTheSamePartTakesTheEarlierOnesPlaceInTheQueue() {
        val first = note("p1", 10, "first"); val other = note("p2", 40, "other")
        val queue = PhoneCardNotes.queuing(other, listOf(first))
        assertEquals(listOf(first, other), queue)
        val edited = note("p1", 10, "edited")
        assertEquals(listOf(edited, other), PhoneCardNotes.queuing(edited, queue))
    }

    @Test fun wordsInTheSamePartAreAnotherNoteOnlyWhenTheirRangeDiffers() {
        assertFalse(PhoneCardNotes.same(note("p1", 10, "a", 0 to 4), note("p1", 10, "b", 5 to 9)))
        assertTrue(PhoneCardNotes.same(note("p1", 10, "a", 0 to 4), note("p1", 10, "b", 0 to 4)))
    }

    @Test fun aSendingReplyReadsAsTheComputersPlainLinesRead() {
        val noted = PhoneCardNotes.sendingText("looks right", listOf(note("p1", 10, "tighten this"), note("p2", 40, "")))
        val lines = noted.split("\n")
        assertEquals("looks right", lines[0])
        assertEquals("tighten this", lines[2])
        assertEquals(PhoneMessages.`cardNoteEmpty`(), lines[4])
        assertEquals("looks right", PhoneCardNotes.sendingText("looks right", emptyList()))
    }
}
