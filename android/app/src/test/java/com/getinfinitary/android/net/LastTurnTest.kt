package com.getinfinitary.android.net

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The goal's "with the last turn": the message box reads `inf:conversation:last-turn` (docs/contract.json). The first
 * answer is the one the repository's phone test home gave after this app sent words and a photo to it.
 */
@RunWith(RobolectricTestRunner::class)
class LastTurnTest {
    @Test
    fun readsTheCaptainsWordsAndTheReply() {
        val turn = LastTurn.of(JSONObject("""{"askId":"d6f7a10a","sentAt":1796633893020,"you":"Which harbour has the calmer tide this morning?","reply":{"text":"The crew has it under way.","eligibility":"completed"},"previous":null}"""))!!
        assertEquals(Round("Which harbour has the calmer tide this morning?", pictures = false, reply = "The crew has it under way.", problem = false, takenBack = false), turn.newest)
        assertNull(turn.previous)
    }

    @Test
    fun aRoundStillWaitingHasNoReplyAndThePreviousRoundStays() {
        val turn = LastTurn.of(JSONObject("""{"you":"","files":[{"name":"Photo.jpg","bytes":20704}],"reply":null,"previous":{"you":"Start the footer fix","reply":{"text":"Started it.","problem":false}}}"""))!!
        assertNull(turn.newest.reply)
        assertEquals(true, turn.newest.pictures)
        assertEquals("Started it.", turn.previous?.reply)
    }

    @Test
    fun aConversationWithNoMessageHasNoLastTurn() {
        assertNull(LastTurn.of(null))
        assertNull(LastTurn.of(JSONObject("{}")))
    }
}
