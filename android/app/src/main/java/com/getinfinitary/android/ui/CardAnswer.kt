package com.getinfinitary.android.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.getinfinitary.android.R
import com.getinfinitary.android.net.Carry
import com.getinfinitary.android.net.PhoneCardRequest
import com.getinfinitary.android.net.PhoneError
import com.getinfinitary.android.net.PhonePhoto
import com.getinfinitary.android.net.addHeld
import com.getinfinitary.android.net.carryOf
import com.getinfinitary.android.net.heldValue
import com.getinfinitary.android.net.holds
import com.getinfinitary.android.net.objects
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

/** A card's one change at a time, which its footer and its body's own choices share (the iPhone's `beginChange`). */
interface CardChangeLock {
    /** Takes the card's one change, or false while another press is still out. */
    fun begin(): Boolean
    fun end()
}

/** What a press reads from the card's body before it sends: its answers now and the submission the computer checks. */
interface CardBody {
    suspend fun collect(): JSONObject
    fun submission(fresh: JSONObject?): JSONObject
}

/**
 * Answering one card (docs/android-app.md, "Answering a card"): what waits in its field - the reply's words, pictures and
 * queued notes - and the three ways it goes to the computer: a choice, a live note's one button, and a reply. Each press
 * takes the card's one change, reads the body fresh, sends once and leaves the field as the iPhone's `PhoneCardPane` does.
 */
class CardAnswer(
    private val cardId: String,
    /** The card's body as drawn now: a card whose choices change is drawn afresh while its field stays. */
    private val body: () -> CardBody,
    private val send: suspend (PhoneCardRequest, JSONArray) -> Any?,
) : CardChangeLock {
    var reply by mutableStateOf("")
    var photos by mutableStateOf<List<PhonePhoto>>(emptyList())
    var notes by mutableStateOf<List<JSONObject>>(emptyList())
    /** Point at is on: the next pick in the body opens a note. */
    var pointAt by mutableStateOf(false)
    /** A press is out, from the footer or the body. */
    var busy by mutableStateOf(false)
        private set
    /** Why the last press did not go through; null once another starts. */
    var problem by mutableStateOf<Throwable?>(null)
        private set

    override fun begin(): Boolean = if (busy) false else { busy = true; true }
    override fun end() { busy = false }

    /** What a press does with the pictures and notes in the field, against a computer that does or does not take them. */
    fun carry(homeTakes: Boolean): Carry = carryOf(photos.size, notes.size, homeTakes)

    /**
     * A choice from the card's footer. A default choice waits until every question is answered; the reply's words go as
     * the Anything else answer, and the pictures and notes go with it when the computer takes them.
     */
    suspend fun choose(action: JSONObject, homeTakes: Boolean): Boolean {
        val holds = carry(homeTakes).holds
        return press(PhoneCardRequest.Act, keepsCarried = holds) { reading ->
            if (action.optBoolean("default") && reading.opt("answered") != reading.opt("of")) throw PhoneError(R.string.phoneCardsAnswerRequiredFirst)
            val (pictures, queued) = held(holds)
            JSONArray().put(cardId).put(action.optString("id")).put("chrome")
                .put(heldValue(answersWith(reading, reply), pictures, queued)).put(body().submission(reading))
        }
    }

    /** A live note's one button, Got it or Done: the computer decides whether it reads the note or closes its task. */
    suspend fun pressNote(homeTakes: Boolean): Boolean {
        val holds = carry(homeTakes).holds
        val words = reply
        return press(PhoneCardRequest.NoteDone, keepsCarried = holds) { reading ->
            val args = JSONArray().put(cardId).put(body().submission(reading))
            val (pictures, queued) = held(holds)
            if (words.isNotBlank() || pictures.isNotEmpty() || queued.isNotEmpty()) {
                val written = if (words.isBlank()) JSONArray() else JSONArray().put(JSONObject().put("name", ANYTHING_ELSE).put("values", JSONArray())
                    .put("changed", true).put("written", words))
                args.put(heldValue(written, pictures, queued))
            }
            args
        }
    }

    /** A reply: its words, pictures and every queued note go together; a refusal leaves them all in the field. */
    suspend fun sendReply(): Boolean {
        val text = reply
        val pictures = photos.map { it.wire() }
        val queued = notes
        return press(PhoneCardRequest.Reply, keepsCarried = false) { reading ->
            JSONArray().put(cardId)
                .put(addHeld(JSONObject().put("text", text).put("answers", reading.optJSONArray("answers") ?: JSONArray()), pictures, queued))
                .put(body().submission(reading))
        }.also { sent -> if (sent) pointAt = false }
    }

    private fun held(holds: Boolean): Pair<List<JSONObject>, List<JSONObject>> =
        if (holds) emptyList<JSONObject>() to emptyList() else photos.map { it.wire() } to notes

    /** One press: the card's one change, the body read fresh, one send; true when the computer took it. */
    private suspend fun press(request: PhoneCardRequest, keepsCarried: Boolean, args: (reading: JSONObject) -> JSONArray): Boolean {
        if (!begin()) return false
        problem = null
        return try {
            send(request, args(body().collect()))
            reply = ""
            if (!keepsCarried) { photos = emptyList(); notes = emptyList() }
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            problem = error
            false
        } finally {
            end()
        }
    }
}

/** The answer a card's reply field gives as a choice's own words (`ANYTHING_ELSE_ANSWER`, src/shared/cards.ts). */
private const val ANYTHING_ELSE = "anything_else"

/** What a choice carries: the card's answers, with the reply field's words as its Anything else answer when it holds any. */
fun answersWith(reading: JSONObject, reply: String): JSONArray {
    val answers = JSONArray(reading.optJSONArray("answers")?.objects()?.filter { it.optString("name") != ANYTHING_ELSE } ?: emptyList<JSONObject>())
    if (reply.isNotBlank()) answers.put(JSONObject().put("name", ANYTHING_ELSE).put("values", JSONArray()).put("changed", true).put("written", reply))
    return answers
}
