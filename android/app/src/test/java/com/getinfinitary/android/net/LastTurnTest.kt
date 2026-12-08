package com.getinfinitary.android.net

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The message box's last turn, read from `inf:conversation:last-turn` (docs/contract.json). The first answer is the
 * one the repository's phone test home gave after this app sent it words; the others follow the contract's shape for
 * a picture alone and for a text file sent from the desktop.
 */
@RunWith(RobolectricTestRunner::class)
class LastTurnTest {
    @Test
    fun readsTheCaptainsWordsAndTheReply() {
        val turn = LastTurn.of(JSONObject("""{"askId":"d6f7a10a","sentAt":1796633893020,"you":"Which harbour has the calmer tide this morning?","reply":{"text":"The crew has it under way.","eligibility":"completed"},"previous":null}"""))!!
        assertEquals(Round("Which harbour has the calmer tide this morning?", reply = "The crew has it under way.", problem = false), turn.newest)
        assertNull(turn.previous)
    }

    @Test
    fun aPictureAloneHasNoLineAndThePreviousRoundStays() {
        val turn = LastTurn.of(JSONObject("""{"you":"","reply":null,"previous":{"you":"Start the footer fix","reply":{"text":"Started it.","problem":false}}}"""))!!
        assertEquals(Round(null, reply = null, problem = false), turn.newest)
        assertEquals("Started it.", turn.previous?.reply)
    }

    // `you` carries the preview line the desktop writes for a file; the strip shows what was typed instead.
    @Test
    fun aFileSentFromTheDesktopShowsTheTypedWordsElseItsName() {
        val withWords = LastTurn.of(JSONObject("""{"you":"Read this\n[attached file: notes.txt, 2 KB]","files":[{"name":"notes.txt","bytes":2048}],"words":"Read this","reply":null}"""))!!
        assertEquals("Read this", withWords.newest.you)
        val fileOnly = LastTurn.of(JSONObject("""{"you":"[attached file: notes.txt, 2 KB]","files":[{"name":"notes.txt","bytes":2048}],"words":"","reply":null}"""))!!
        assertEquals("notes.txt", fileOnly.newest.you)
    }

    @Test
    fun aConversationWithNoMessageHasNoLastTurn() {
        assertNull(LastTurn.of(null))
        assertNull(LastTurn.of(JSONObject("{}")))
    }
}
