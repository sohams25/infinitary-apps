package com.getinfinitary.android.ui

import androidx.test.core.app.ApplicationProvider
import com.getinfinitary.android.R
import com.getinfinitary.android.net.PhoneCardRequest
import com.getinfinitary.android.net.PhoneError
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Answering a card (docs/android-app.md, "Answering a card"): a choice, a live note's button and a reply each take the card's
 * one change, read the body fresh and send once, and a refusal leaves the field as it was. The three share one press, so
 * the card's one change at a time holds for every one of them.
 */
@RunWith(RobolectricTestRunner::class)
class CardAnswerTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val sent = mutableListOf<Pair<PhoneCardRequest, String>>()
    private var refusal: Throwable? = null

    /** The body as the card runtime reads it: one question, answered, and the submission the computer checks. */
    private val body = object : CardBody {
        var reading = JSONObject("""{"answers":[{"name":"window","values":["friday"],"changed":true}],"answered":1,"of":1}""")
        override suspend fun collect(): JSONObject = reading
        override fun submission(fresh: JSONObject?): JSONObject = JSONObject().put("offerId", "offer-12").put("fresh", fresh != null)
    }

    private fun answer() = CardAnswer("card-friday", { body }) { request, args ->
        refusal?.let { throw it }
        sent += request to args.toString()
        JSONObject()
    }

    private val note = JSONObject("""{"key":"p-2","start":4,"span":12,"excerpt":"Friday at 10","comment":"Make it 11"}""")
    private val keep = JSONObject("""{"id":"keep","label":"Keep Friday","default":true}""")

    @Test
    fun aChoiceSendsTheAnswersWithTheWordsAsAnythingElse() = runBlocking {
        val answer = answer().apply { reply = "Only if the room is free" }
        assertTrue(answer.choose(keep, homeTakes = true))
        val (request, args) = sent.single()
        assertEquals(PhoneCardRequest.Act, request)
        val value = JSONArray(args)
        assertEquals("card-friday", value.getString(0))
        assertEquals("keep", value.getString(1))
        assertEquals("chrome", value.getString(2))
        val answers = value.getJSONObject(3).getJSONArray("answers")
        assertEquals("window", answers.getJSONObject(0).getString("name"))
        assertEquals("Only if the room is free", answers.getJSONObject(1).getString("written"))
        assertEquals("", answer.reply)
    }

    @Test
    fun aPressWhileAnotherIsOutSendsNothing() = runBlocking {
        val answer = answer()
        assertTrue(answer.begin())
        assertFalse(answer.choose(keep, homeTakes = true))
        assertFalse(answer.sendReply())
        assertTrue(sent.isEmpty())
        answer.end()
        assertTrue(answer.sendReply())
        assertEquals(listOf(PhoneCardRequest.Reply), sent.map { it.first })
    }

    @Test
    fun aDefaultChoiceWaitsUntilEveryQuestionIsAnswered() = runBlocking {
        body.reading = JSONObject("""{"answers":[],"answered":0,"of":1}""")
        val answer = answer()
        assertFalse(answer.choose(keep, homeTakes = true))
        assertEquals(R.string.phoneCardsAnswerRequiredFirst, (answer.problem as PhoneError).words)
        assertTrue(sent.isEmpty())
        assertFalse(answer.busy)
    }

    @Test
    fun aRefusedReplyLeavesTheFieldAndTheNextPressClearsTheProblem() = runBlocking {
        val answer = answer().apply { reply = "Make it 11"; notes = listOf(note); pointAt = true }
        refusal = PhoneError(R.string.phoneJoinUnconfirmed)
        assertFalse(answer.sendReply())
        assertEquals("Make it 11", answer.reply)
        assertEquals(listOf(note), answer.notes)
        assertTrue(answer.pointAt)
        assertEquals(context.getString(R.string.phoneJoinUnconfirmed), context.getString((answer.problem as PhoneError).words))
        refusal = null
        assertTrue(answer.sendReply())
        assertNull(answer.problem)
        assertEquals("", answer.reply)
        assertTrue(answer.notes.isEmpty())
        assertFalse(answer.pointAt)
        assertEquals("Make it 11", JSONArray(sent.single().second).getJSONObject(1).getJSONArray("notes").getJSONObject(0).getString("comment"))
    }

    @Test
    fun aChoiceAnOlderComputerCannotCarryKeepsTheNotesForAReply() = runBlocking {
        val answer = answer().apply { notes = listOf(note) }
        // The buttons wait while notes are held for an older computer; a note's own button is pressed the same way.
        assertTrue(answer.pressNote(homeTakes = false))
        assertEquals(listOf(note), answer.notes)
        assertEquals("""["card-friday",{"offerId":"offer-12","fresh":true}]""", sent.single().second)
    }
}
